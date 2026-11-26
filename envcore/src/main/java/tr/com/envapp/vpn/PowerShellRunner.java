package tr.com.envapp.vpn;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * resources/vpn/*.ps1 betiklerini diske çıkarır ve powershell.exe ile çalıştırır.
 * stdout satır protokolü ({@link ProtocolLine}) olarak dinleyiciye iletilir, stdin'e satır yazılabilir.
 */
public class PowerShellRunner {

  /** Jar içinden çıkarılacak betikler. */
  static final String[] SCRIPTS = {
      "common.ps1",
      "vpn-status.ps1",
      "forti-connect.ps1",
      "forti-disconnect.ps1",
      "gp-connect.ps1",
      "gp-disconnect.ps1",
      "otp-listen.ps1"
  };

  private final String version;
  private volatile Path scriptDir;
  private final List<ScriptProcess> live = Collections.synchronizedList(new ArrayList<>());

  public PowerShellRunner(String version) {
    this.version = version == null ? "dev" : version;
  }

  /** Betiklerin çıkarıldığı klasör (%TEMP%\envapp-vpn-<version>). İlk çağrıda çıkarılır. */
  public synchronized Path getScriptDir() throws IOException {
    if (scriptDir != null) {
      return scriptDir;
    }
    Path dir = Path.of(System.getProperty("java.io.tmpdir"), "envapp-vpn-" + version);
    Files.createDirectories(dir);
    for (String name : SCRIPTS) {
      try (InputStream in = PowerShellRunner.class.getResourceAsStream("/vpn/" + name)) {
        if (in == null) {
          continue; // henüz yazılmamış betik
        }
        Files.copy(in, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
      }
    }
    scriptDir = dir;
    return dir;
  }

  /**
   * Betiği başlatır. Dinleyici, okuma iş parçacığında çağrılır (FX thread değil).
   */
  public ScriptProcess start(String scriptName, List<String> args, Consumer<ProtocolLine> listener) throws IOException {
    Path script = getScriptDir().resolve(scriptName);
    if (!Files.exists(script)) {
      throw new IOException("Betik bulunamadı: " + script);
    }
    List<String> cmd = new ArrayList<>();
    cmd.add("powershell.exe");
    cmd.add("-NoProfile");
    cmd.add("-NonInteractive");
    cmd.add("-ExecutionPolicy");
    cmd.add("Bypass");
    cmd.add("-File");
    cmd.add(script.toString());
    if (args != null) {
      cmd.addAll(args);
    }
    ProcessBuilder pb = new ProcessBuilder(cmd);
    pb.redirectErrorStream(true);
    pb.directory(script.getParent().toFile());
    Process p = pb.start();
    ScriptProcess sp = new ScriptProcess(scriptName, p, listener);
    live.add(sp);
    sp.startReader();
    return sp;
  }

  /** Çalışan tüm betikleri öldürür (uygulama çıkışı). */
  public void shutdownAll() {
    List<ScriptProcess> copy;
    synchronized (live) {
      copy = new ArrayList<>(live);
    }
    for (ScriptProcess sp : copy) {
      sp.kill();
    }
  }

  /** Çalışan bir betik süreci. */
  public class ScriptProcess {
    private final String name;
    private final Process process;
    private final Consumer<ProtocolLine> listener;
    private final BufferedWriter stdin;
    private final CompletableFuture<ProtocolLine> terminal = new CompletableFuture<>();
    private volatile boolean killed;

    ScriptProcess(String name, Process process, Consumer<ProtocolLine> listener) {
      this.name = name;
      this.process = process;
      this.listener = listener;
      this.stdin = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
    }

    void startReader() {
      Thread t = new Thread(this::readLoop, "vpn-ps-" + name);
      t.setDaemon(true);
      t.start();
    }

    private void readLoop() {
      try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
        String line;
        while ((line = r.readLine()) != null) {
          ProtocolLine pl = ProtocolLine.parse(line);
          if (pl.type() == ProtocolLine.Type.OTHER && pl.text().isEmpty()) {
            continue;
          }
          try {
            listener.accept(pl);
          } catch (Exception ignored) {
          }
          if (pl.isTerminal() && !terminal.isDone()) {
            terminal.complete(pl);
          }
        }
      } catch (IOException ignored) {
      } finally {
        int code = -1;
        try {
          code = process.waitFor();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        if (!terminal.isDone()) {
          String msg = killed ? "iptal edildi" : "betik OK/ERR vermeden bitti (exit=" + code + ")";
          terminal.complete(new ProtocolLine(ProtocolLine.Type.ERR, killed ? "CANCELLED" : "SCRIPT", msg, ""));
        }
        live.remove(this);
      }
    }

    public String getName() {
      return name;
    }

    /** OK veya ERR satırı (betik düzgün bitmezse ERR SCRIPT) ile tamamlanır. */
    public CompletableFuture<ProtocolLine> terminalLine() {
      return terminal;
    }

    public boolean isAlive() {
      return process.isAlive();
    }

    /** Betiğin stdin'ine bir satır yazar (şifre, OTP). */
    public synchronized void writeLine(String line) throws IOException {
      stdin.write(line == null ? "" : line);
      stdin.newLine();
      stdin.flush();
    }

    /** Belirtilen süre içinde OK/ERR bekler; süre dolarsa süreci öldürüp ERR TIMEOUT döner. */
    public ProtocolLine await(long timeout, TimeUnit unit) {
      try {
        return terminal.get(timeout, unit);
      } catch (java.util.concurrent.TimeoutException e) {
        kill();
        return new ProtocolLine(ProtocolLine.Type.ERR, "TIMEOUT", name + " zaman aşımı", "");
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        kill();
        return new ProtocolLine(ProtocolLine.Type.ERR, "CANCELLED", "kesildi", "");
      } catch (java.util.concurrent.ExecutionException e) {
        return new ProtocolLine(ProtocolLine.Type.ERR, "SCRIPT", String.valueOf(e.getCause()), "");
      }
    }

    /** Süreç ağacını zorla sonlandırır (taskkill /F /T). */
    public void kill() {
      killed = true;
      if (process.isAlive()) {
        long pid = process.pid();
        try {
          new ProcessBuilder("taskkill", "/F", "/T", "/PID", String.valueOf(pid))
              .redirectErrorStream(true)
              .start()
              .waitFor(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
        process.destroyForcibly();
        process.descendants().forEach(h -> {
          try {
            h.destroyForcibly();
          } catch (Exception ignored) {
          }
        });
      }
      try {
        stdin.close();
      } catch (IOException ignored) {
      }
    }
  }
}
