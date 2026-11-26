package tr.com.envapp.vpn;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tek tıkla saha geçişi orkestratörü: durum sorgusu → OTP dinleyici → kopar → bağlan → OTP → doğrula.
 * Aynı anda tek iş çalışır. Dinleyici çağrıları arka plan iş parçacığından yapılır (FX thread değil).
 */
public class VpnManager {

  public enum State {
    IDLE("Boşta"),
    PROBING("Durum sorgulanıyor"),
    OTP_LISTENER_STARTING("SMS dinleyici başlatılıyor"),
    DISCONNECTING("Mevcut bağlantı kesiliyor"),
    LAUNCHING("İstemci açılıyor"),
    SELECTING_TARGET("Hedef seçiliyor"),
    FILLING_CREDENTIALS("Kimlik bilgileri giriliyor"),
    WAITING_OTP("SMS kodu bekleniyor"),
    SUBMITTING_OTP("Kod gönderiliyor"),
    WAIT_UP("Bağlantı bekleniyor"),
    CONNECTED("Bağlandı"),
    DISCONNECTED("Bağlantı kesildi"),
    FAILED("Hata"),
    CANCELLED("İptal edildi");

    private final String label;

    State(String label) {
      this.label = label;
    }

    public String getLabel() {
      return label;
    }

    public boolean isTerminal() {
      return this == CONNECTED || this == DISCONNECTED || this == FAILED || this == CANCELLED || this == IDLE;
    }
  }

  public record Result(boolean success, State state, String code, String message, VpnSiteDTO site) {
  }

  public interface Listener {
    void onState(State state, String message);

    void onLog(String line);

    void onFinished(Result result);
  }

  /** OTP diyaloğu sağlayıcı (arayüz tarafı). Diyalog kapanınca kod ya da null ile tamamlanır. */
  public interface OtpPrompt {
    CompletableFuture<String> prompt(VpnSiteDTO site, CompletableFuture<String> autoCode, Duration timeout);
  }

  public static final Duration OTP_TIMEOUT = Duration.ofSeconds(120);
  private static final Duration LISTENER_TIMEOUT = Duration.ofSeconds(300);

  private final PowerShellRunner runner;
  private final VpnStatusProbe probe;
  private final VpnSiteStore store;
  private final Map<VpnClient, VpnClientDriver> drivers;
  private final OtpSource phoneLink;
  private final OtpPrompt otpPrompt;
  private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "vpn-manager");
    t.setDaemon(true);
    return t;
  });

  private final AtomicBoolean busy = new AtomicBoolean(false);
  private volatile Job currentJob;

  public VpnManager(PowerShellRunner runner, VpnStatusProbe probe, VpnSiteStore store,
      Map<VpnClient, VpnClientDriver> drivers, OtpSource phoneLink, OtpPrompt otpPrompt) {
    this.runner = runner;
    this.probe = probe;
    this.store = store;
    this.drivers = drivers == null ? new EnumMap<>(VpnClient.class) : drivers;
    this.phoneLink = phoneLink;
    this.otpPrompt = otpPrompt;
  }

  public static Map<VpnClient, VpnClientDriver> defaultDrivers() {
    Map<VpnClient, VpnClientDriver> m = new EnumMap<>(VpnClient.class);
    m.put(VpnClient.FORTI, new FortiClientDriver());
    m.put(VpnClient.GLOBALPROTECT, new GlobalProtectDriver());
    return m;
  }

  public boolean isBusy() {
    return busy.get();
  }

  /** Sahaya geçiş başlatır. Meşgulse false döner. */
  public boolean switchTo(VpnSiteDTO site, boolean dryRun, Listener listener) {
    if (!busy.compareAndSet(false, true)) {
      return false;
    }
    Job job = new Job(site, dryRun, listener);
    currentJob = job;
    executor.submit(() -> runSwitch(job));
    return true;
  }

  /** Bağlı olan ne varsa keser. Meşgulse false döner. */
  public boolean disconnectCurrent(boolean dryRun, Listener listener) {
    if (!busy.compareAndSet(false, true)) {
      return false;
    }
    Job job = new Job(null, dryRun, listener);
    currentJob = job;
    executor.submit(() -> runDisconnect(job));
    return true;
  }

  public void cancel() {
    Job j = currentJob;
    if (j != null) {
      j.cancel();
    }
  }

  public void shutdown() {
    cancel();
    if (phoneLink != null) {
      phoneLink.cancel();
    }
    runner.shutdownAll();
    executor.shutdownNow();
  }

  // ---------------------------------------------------------------------------

  private void runSwitch(Job job) {
    VpnSiteDTO site = job.site;
    try {
      job.state(State.PROBING, site.getName() + " için geçiş başlıyor");
      VpnStatusProbe.VpnStatus st = probe.probe(allCheckHosts());
      if (st.getError() != null) {
        job.log("durum sorgusu uyarısı: " + st.getError());
      }
      job.log("adaptörler: " + describe(st));

      if (!job.dryRun && isAlreadyConnected(site, st)) {
        job.finish(State.CONNECTED, null, site.getName() + " zaten bağlı");
        return;
      }
      if (job.checkCancelled()) {
        return;
      }

      // SMS dinleyicisini erken başlat (SMS erken gelirse kaçmasın)
      job.state(State.OTP_LISTENER_STARTING, null);
      if (phoneLink != null) {
        job.autoCode = phoneLink.awaitOtp(Instant.now().minusSeconds(5), LISTENER_TIMEOUT);
      }

      // Bağlı olanı kes
      if (st.anyUp()) {
        job.state(State.DISCONNECTING, null);
        for (VpnClient c : VpnClient.values()) {
          if (st.isUp(c)) {
            job.log(c.getLabel() + " bağlantısı kesiliyor");
            ProtocolLine r = driverFor(c, job.dryRun).disconnect(job.ctx);
            if (r.type() == ProtocolLine.Type.ERR) {
              job.finish(job.cancelled.get() ? State.CANCELLED : State.FAILED, r.arg(), "kesme başarısız: " + r.text());
              return;
            }
          }
        }
        if (!job.dryRun) {
          VpnStatusProbe.VpnStatus after = probe.probe(null);
          if (after.anyUp()) {
            job.log("uyarı: adaptör hâlâ Up görünüyor (" + describe(after) + "), devam ediliyor");
          }
        }
      }
      if (job.checkCancelled()) {
        return;
      }

      // Bağlan
      job.state(State.LAUNCHING, site.getClient().getLabel() + " ile " + site.getName());
      ProtocolLine r = driverFor(site.getClient(), job.dryRun).connect(site, job.ctx);
      if (r.type() == ProtocolLine.Type.ERR) {
        job.finish(job.cancelled.get() || "CANCELLED".equals(r.arg()) ? State.CANCELLED : State.FAILED, r.arg(), r.text());
        return;
      }

      // Doğrula
      if (!job.dryRun) {
        job.state(State.WAIT_UP, null);
        VpnStatusProbe.VpnStatus fin = probe.probe(site.getCheckHost() == null || site.getCheckHost().isBlank() ? null : List.of(site.getCheckHost()));
        if (!fin.isUp(site.getClient())) {
          job.finish(State.FAILED, "TIMEOUT_ADAPTER", "betik OK dedi ama " + site.getClient().getLabel() + " adaptörü Up değil");
          return;
        }
        Boolean reach = fin.reachable(site.getCheckHost());
        if (Boolean.FALSE.equals(reach)) {
          job.log("uyarı: adaptör Up ama " + site.getCheckHost() + " erişilemiyor");
        }
      }
      persistLastConnected(site, job);
      job.finish(State.CONNECTED, null, site.getName() + " bağlandı" + (job.dryRun ? " (dry-run)" : ""));
    } catch (Exception e) {
      job.finish(State.FAILED, "SCRIPT", String.valueOf(e));
    } finally {
      cleanup(job);
    }
  }

  private void runDisconnect(Job job) {
    try {
      job.state(State.PROBING, null);
      VpnStatusProbe.VpnStatus st = probe.probe(null);
      job.log("adaptörler: " + describe(st));
      if (!st.anyUp() && !job.dryRun) {
        job.finish(State.DISCONNECTED, null, "bağlı VPN yok");
        return;
      }
      job.state(State.DISCONNECTING, null);
      List<VpnClient> targets = new ArrayList<>();
      for (VpnClient c : VpnClient.values()) {
        if (st.isUp(c) || job.dryRun) {
          targets.add(c);
        }
      }
      for (VpnClient c : targets) {
        ProtocolLine r = driverFor(c, job.dryRun).disconnect(job.ctx);
        if (r.type() == ProtocolLine.Type.ERR) {
          job.finish(job.cancelled.get() ? State.CANCELLED : State.FAILED, r.arg(), r.text());
          return;
        }
        if (job.dryRun) {
          break;
        }
      }
      job.finish(State.DISCONNECTED, null, "bağlantı kesildi" + (job.dryRun ? " (dry-run)" : ""));
    } catch (Exception e) {
      job.finish(State.FAILED, "SCRIPT", String.valueOf(e));
    } finally {
      cleanup(job);
    }
  }

  private void cleanup(Job job) {
    if (phoneLink != null) {
      phoneLink.cancel();
    }
    job.killTracked();
    currentJob = null;
    busy.set(false);
  }

  private VpnClientDriver driverFor(VpnClient client, boolean dryRun) {
    if (dryRun) {
      return new DryRunDriver(client);
    }
    VpnClientDriver d = drivers.get(client);
    if (d == null) {
      throw new IllegalStateException(client.getLabel() + " için sürücü yok");
    }
    return d;
  }

  private boolean isAlreadyConnected(VpnSiteDTO site, VpnStatusProbe.VpnStatus st) {
    if (!st.isUp(site.getClient())) {
      return false;
    }
    if (site.getCheckHost() != null && !site.getCheckHost().isBlank()) {
      return Boolean.TRUE.equals(st.reachable(site.getCheckHost()));
    }
    VpnSiteStore.Data d = store.loadOrEmpty();
    return site.getName() != null && site.getName().equals(d.getLastConnectedSite());
  }

  private List<String> allCheckHosts() {
    List<String> hosts = new ArrayList<>();
    for (VpnSiteDTO s : store.loadOrEmpty().getSites()) {
      if (s.getCheckHost() != null && !s.getCheckHost().isBlank()) {
        hosts.add(s.getCheckHost().trim());
      }
    }
    return hosts;
  }

  private void persistLastConnected(VpnSiteDTO site, Job job) {
    try {
      VpnSiteStore.Data d = store.load();
      d.setLastConnectedSite(site.getName());
      store.save(d);
    } catch (IOException e) {
      job.log("son bağlanan saha kaydedilemedi: " + e.getMessage());
    }
  }

  private static String describe(VpnStatusProbe.VpnStatus st) {
    StringBuilder sb = new StringBuilder();
    for (VpnClient c : VpnClient.values()) {
      if (sb.length() > 0) {
        sb.append(", ");
      }
      sb.append(c.getLabel()).append('=').append(st.isUp(c) ? "Up" : "Down");
    }
    return sb.toString();
  }

  // ---------------------------------------------------------------------------

  private final class Job {
    final VpnSiteDTO site;
    final boolean dryRun;
    final Listener listener;
    final AtomicBoolean cancelled = new AtomicBoolean(false);
    final AtomicBoolean finished = new AtomicBoolean(false);
    final List<PowerShellRunner.ScriptProcess> tracked = Collections.synchronizedList(new ArrayList<>());
    volatile CompletableFuture<String> autoCode;
    volatile CompletableFuture<String> promptFuture;
    volatile State state = State.IDLE;
    final VpnClientDriver.DriverContext ctx = new VpnClientDriver.DriverContext() {
      @Override
      public void log(String text) {
        Job.this.log(text);
      }

      @Override
      public void step(State s) {
        state(s, null);
      }

      @Override
      public String requestOtp() {
        return Job.this.requestOtp();
      }

      @Override
      public boolean isCancelled() {
        return cancelled.get();
      }

      @Override
      public PowerShellRunner runner() {
        return runner;
      }

      @Override
      public void track(PowerShellRunner.ScriptProcess process) {
        tracked.add(process);
      }
    };

    Job(VpnSiteDTO site, boolean dryRun, Listener listener) {
      this.site = site;
      this.dryRun = dryRun;
      this.listener = listener;
    }

    void log(String text) {
      if (listener != null) {
        listener.onLog(text);
      }
    }

    void state(State s, String message) {
      if (s == state && message == null) {
        return; // betik ve orkestratör aynı adımı iki kez bildirmesin
      }
      state = s;
      if (listener != null) {
        listener.onState(s, message == null ? s.getLabel() : message);
      }
    }

    boolean checkCancelled() {
      if (cancelled.get()) {
        finish(State.CANCELLED, "CANCELLED", "iptal edildi");
        return true;
      }
      return false;
    }

    void finish(State s, String code, String message) {
      if (!finished.compareAndSet(false, true)) {
        return;
      }
      state = s;
      boolean ok = s == State.CONNECTED || s == State.DISCONNECTED;
      log((ok ? "✔ " : "✖ ") + (code == null ? "" : code + ": ") + message);
      if (listener != null) {
        listener.onFinished(new Result(ok, s, code, message, site));
      }
    }

    String requestOtp() {
      if (cancelled.get()) {
        return null;
      }
      CompletableFuture<String> auto = autoCode == null ? new CompletableFuture<>() : autoCode;
      CompletableFuture<String> f;
      if (otpPrompt != null) {
        f = otpPrompt.prompt(site, auto, OTP_TIMEOUT);
      } else {
        f = auto;
      }
      promptFuture = f;
      try {
        String code = f.get(OTP_TIMEOUT.toSeconds() + 10, TimeUnit.SECONDS);
        return OtpCodeExtractor.isValidCode(code) ? code : null;
      } catch (TimeoutException e) {
        log("OTP zaman aşımı");
        f.complete(null);
        return null;
      } catch (Exception e) {
        return null;
      }
    }

    void cancel() {
      if (!cancelled.compareAndSet(false, true)) {
        return;
      }
      log("iptal isteniyor…");
      CompletableFuture<String> pf = promptFuture;
      if (pf != null) {
        pf.complete(null);
      }
      CompletableFuture<String> ac = autoCode;
      if (ac != null) {
        ac.complete(null);
      }
      killTracked();
    }

    void killTracked() {
      List<PowerShellRunner.ScriptProcess> copy;
      synchronized (tracked) {
        copy = new ArrayList<>(tracked);
        tracked.clear();
      }
      for (PowerShellRunner.ScriptProcess p : copy) {
        p.kill();
      }
    }
  }
}
