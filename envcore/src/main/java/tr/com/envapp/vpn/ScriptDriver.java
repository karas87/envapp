package tr.com.envapp.vpn;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * PowerShell betiği çalıştıran sürücülerin ortak tabanı.
 * Şifre stdin'in ilk satırı olarak verilir; OTP_REQUIRED gelince kod istenip stdin'e yazılır.
 */
public abstract class ScriptDriver implements VpnClientDriver {

  protected static final long CONNECT_TIMEOUT_SEC = 300;
  protected static final long DISCONNECT_TIMEOUT_SEC = 90;

  protected ProtocolLine runScript(String script, List<String> args, String password, long timeoutSec, DriverContext ctx) {
    PowerShellRunner.ScriptProcess sp;
    try {
      sp = ctx.runner().start(script, args, line -> handleLine(line, ctx));
    } catch (IOException e) {
      return new ProtocolLine(ProtocolLine.Type.ERR, "SCRIPT", "betik başlatılamadı: " + e.getMessage(), "");
    }
    ctx.track(sp);
    currentProcess = sp;
    if (password != null) {
      try {
        sp.writeLine(password);
      } catch (IOException e) {
        sp.kill();
        return new ProtocolLine(ProtocolLine.Type.ERR, "SCRIPT", "şifre betiğe iletilemedi: " + e.getMessage(), "");
      }
    }
    ProtocolLine end = sp.await(timeoutSec, TimeUnit.SECONDS);
    currentProcess = null;
    if (ctx.isCancelled() && end.type() == ProtocolLine.Type.ERR) {
      return new ProtocolLine(ProtocolLine.Type.ERR, "CANCELLED", "iptal edildi", "");
    }
    return end;
  }

  private volatile PowerShellRunner.ScriptProcess currentProcess;

  private void handleLine(ProtocolLine line, DriverContext ctx) {
    switch (line.type()) {
      case LOG -> ctx.log(line.text());
      case STEP -> {
        try {
          ctx.step(VpnManager.State.valueOf(line.arg()));
        } catch (IllegalArgumentException e) {
          ctx.log("adım: " + line.arg());
        }
      }
      case OTP_REQUIRED -> {
        // Okuma iş parçacığını bloklamamak için ayrı thread'de iste.
        PowerShellRunner.ScriptProcess sp = currentProcess;
        Thread t = new Thread(() -> {
          // Betik STEP WAITING_OTP / SUBMITTING_OTP satırlarını kendisi yayar; burada tekrar edilmez.
          String code = ctx.requestOtp();
          try {
            if (code == null) {
              ctx.log("OTP alınamadı, betik iptal ediliyor");
              if (sp != null) {
                sp.writeLine("");
              }
            } else {
              if (sp != null) {
                sp.writeLine(code);
              }
            }
          } catch (IOException e) {
            ctx.log("OTP betiğe iletilemedi: " + e.getMessage());
          }
        }, "vpn-otp-request");
        t.setDaemon(true);
        t.start();
      }
      case OTHER -> ctx.log("? " + line.text());
      case ERR -> ctx.log("✖ " + line.arg() + ": " + line.text());
      default -> {
      }
    }
  }
}
