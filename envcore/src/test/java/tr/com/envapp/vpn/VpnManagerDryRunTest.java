package tr.com.envapp.vpn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Orkestratörü dry-run sürücüsüyle, PowerShell'e dokunmadan uçtan uca çalıştırır.
 */
class VpnManagerDryRunTest {

  /** PowerShell çalıştırmayan sahte durum sorgusu. */
  static class FakeProbe extends VpnStatusProbe {
    final VpnClient up;

    FakeProbe(VpnClient up) {
      super(new PowerShellRunner("test"));
      this.up = up;
    }

    @Override
    public VpnStatus probe(List<String> checkHosts) {
      VpnStatus st = new VpnStatus();
      for (VpnClient c : VpnClient.values()) {
        st.getAdapterUp().put(c, c == up);
      }
      return st;
    }
  }

  static class CollectingListener implements VpnManager.Listener {
    final List<VpnManager.State> states = Collections.synchronizedList(new ArrayList<>());
    final List<String> logs = Collections.synchronizedList(new ArrayList<>());
    final AtomicReference<VpnManager.Result> result = new AtomicReference<>();
    final CountDownLatch done = new CountDownLatch(1);

    @Override
    public void onState(VpnManager.State state, String message) {
      states.add(state);
    }

    @Override
    public void onLog(String line) {
      logs.add(line);
    }

    @Override
    public void onFinished(VpnManager.Result r) {
      result.set(r);
      done.countDown();
    }
  }

  private VpnManager newManager(Path dir, VpnClient up, VpnManager.OtpPrompt prompt) {
    VpnSiteStore store = new VpnSiteStore(dir.resolve("vpn-sites.json"));
    PowerShellRunner runner = new PowerShellRunner("test");
    return new VpnManager(runner, new FakeProbe(up), store, new EnumMap<>(VpnClient.class), null, prompt);
  }

  @Test
  void dryRunSwitchGoesThroughAllStatesAndPersistsLastSite(@TempDir Path dir) throws Exception {
    VpnManager m = newManager(dir, VpnClient.FORTI, (site, auto, timeout) -> CompletableFuture.completedFuture("123456"));
    VpnSiteDTO site = new VpnSiteDTO("Tekirdağ", VpnClient.GLOBALPROTECT, "vpn1.example.com", "u", "p", 1);
    CollectingListener l = new CollectingListener();

    assertTrue(m.switchTo(site, true, l));
    assertFalse(m.switchTo(site, true, l), "meşgulken ikinci iş reddedilmeli");
    assertTrue(l.done.await(20, TimeUnit.SECONDS));

    VpnManager.Result r = l.result.get();
    assertNotNull(r);
    assertTrue(r.success(), () -> "sonuç: " + r);
    assertEquals(VpnManager.State.CONNECTED, r.state());
    assertTrue(l.states.contains(VpnManager.State.DISCONNECTING), "Forti Up olduğu için önce kesilmeli");
    assertTrue(l.states.contains(VpnManager.State.WAITING_OTP));
    assertTrue(l.states.contains(VpnManager.State.SUBMITTING_OTP));
    assertTrue(l.logs.stream().anyMatch(s -> s.contains("OTP gönderiliyor: 123456")));
    assertTrue(l.logs.stream().noneMatch(s -> s.contains("stdin: p)")), "şifre logda açık görünmemeli");

    VpnSiteStore.Data d = new VpnSiteStore(dir.resolve("vpn-sites.json")).load();
    assertEquals("Tekirdağ", d.getLastConnectedSite());
    assertFalse(m.isBusy());
    m.shutdown();
  }

  @Test
  void otpCancelledGivesFailure(@TempDir Path dir) throws Exception {
    VpnManager m = newManager(dir, null, (site, auto, timeout) -> CompletableFuture.completedFuture(null));
    VpnSiteDTO site = new VpnSiteDTO("Adana", VpnClient.FORTI, "Adana", "u", "p", 1);
    CollectingListener l = new CollectingListener();
    assertTrue(m.switchTo(site, true, l));
    assertTrue(l.done.await(20, TimeUnit.SECONDS));
    VpnManager.Result r = l.result.get();
    assertFalse(r.success());
    assertEquals("TIMEOUT_OTP", r.code());
    assertFalse(l.states.contains(VpnManager.State.DISCONNECTING), "hiçbir adaptör Up değilken kesme adımı olmamalı");
    m.shutdown();
  }

  @Test
  void cancelDuringOtpEndsCancelled(@TempDir Path dir) throws Exception {
    CompletableFuture<String> never = new CompletableFuture<>();
    VpnManager m = newManager(dir, null, (site, auto, timeout) -> never);
    VpnSiteDTO site = new VpnSiteDTO("Adana", VpnClient.FORTI, "Adana", "u", "p", 1);
    CollectingListener l = new CollectingListener();
    assertTrue(m.switchTo(site, true, l));
    long deadline = System.currentTimeMillis() + 10_000;
    while (!l.states.contains(VpnManager.State.WAITING_OTP) && System.currentTimeMillis() < deadline) {
      Thread.sleep(50);
    }
    m.cancel();
    assertTrue(l.done.await(20, TimeUnit.SECONDS));
    assertEquals(VpnManager.State.CANCELLED, l.result.get().state());
    m.shutdown();
  }

  @Test
  void dryRunDisconnect(@TempDir Path dir) throws Exception {
    VpnManager m = newManager(dir, VpnClient.GLOBALPROTECT, null);
    CollectingListener l = new CollectingListener();
    assertTrue(m.disconnectCurrent(true, l));
    assertTrue(l.done.await(20, TimeUnit.SECONDS));
    assertEquals(VpnManager.State.DISCONNECTED, l.result.get().state());
    m.shutdown();
  }

  @Test
  void maskHidesPassword() throws IOException {
    assertEquals("(boş)", DryRunDriver.mask(""));
    assertEquals("***", DryRunDriver.mask("abc"));
    assertEquals("********", DryRunDriver.mask("abcdefghijkl"));
  }
}
