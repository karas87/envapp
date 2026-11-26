package tr.com.envapp.vpn;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * otp-listen.ps1 ile Phone Link (Telefon Bağlantısı) toast bildirimlerinden SMS kodunu yakalar.
 */
public class PhoneLinkOtpSource implements OtpSource {

  private final PowerShellRunner runner;
  private final Consumer<String> log;
  private volatile PowerShellRunner.ScriptProcess process;
  private volatile CompletableFuture<String> current;

  public PhoneLinkOtpSource(PowerShellRunner runner, Consumer<String> log) {
    this.runner = runner;
    this.log = log == null ? s -> { } : log;
  }

  @Override
  public CompletableFuture<String> awaitOtp(Instant notBefore, Duration timeout) {
    cancel();
    CompletableFuture<String> f = new CompletableFuture<>();
    current = f;
    String nb = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(notBefore.atZone(ZoneId.systemDefault()));
    try {
      PowerShellRunner.ScriptProcess sp = runner.start("otp-listen.ps1",
          List.of("-NotBefore", nb, "-TimeoutSec", String.valueOf(timeout.toSeconds())),
          line -> {
            switch (line.type()) {
              case OTP -> {
                String code = OtpCodeExtractor.extract(line.arg()).orElse(null);
                if (code != null && !f.isDone()) {
                  log.accept("📱 Phone Link'ten kod alındı: " + code);
                  f.complete(code);
                }
              }
              case LOG -> log.accept("📱 " + line.text());
              case ERR -> {
                if (!f.isDone()) {
                  log.accept("📱 Phone Link dinleyici: " + line.arg() + " " + line.text());
                  f.complete(null);
                }
              }
              default -> {
              }
            }
          });
      process = sp;
      sp.terminalLine().thenAccept(t -> {
        if (!f.isDone()) {
          f.complete(null);
        }
      });
    } catch (IOException e) {
      log.accept("📱 Phone Link dinleyici başlatılamadı: " + e.getMessage());
      f.complete(null);
    }
    return f;
  }

  @Override
  public void cancel() {
    PowerShellRunner.ScriptProcess p = process;
    process = null;
    if (p != null) {
      p.kill();
    }
    CompletableFuture<String> c = current;
    if (c != null && !c.isDone()) {
      c.complete(null);
    }
  }

  public boolean isListening() {
    PowerShellRunner.ScriptProcess p = process;
    return p != null && p.isAlive();
  }
}
