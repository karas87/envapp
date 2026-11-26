package tr.com.envapp.vpn;

/**
 * Hiçbir şey yapmadan akışı loglayan sürücü. OTP diyaloğunu yine açar (test için).
 */
public class DryRunDriver implements VpnClientDriver {

  private final VpnClient client;

  public DryRunDriver(VpnClient client) {
    this.client = client;
  }

  @Override
  public ProtocolLine connect(VpnSiteDTO site, DriverContext ctx) {
    String script = client == VpnClient.GLOBALPROTECT ? "gp-connect.ps1" : "forti-connect.ps1";
    String target = client == VpnClient.GLOBALPROTECT ? "-Portal " + site.getPortal() : "-Tunnel \"" + site.getTunnelName() + "\"";
    ctx.log("[dry-run] " + script + " " + target + " -User " + site.getUsername() + "  (şifre stdin: " + mask(site.getPassword()) + ")");
    if (pause(ctx)) {
      return cancelled();
    }
    ctx.step(VpnManager.State.LAUNCHING);
    ctx.log("[dry-run] " + client.getLabel() + " penceresi açılıyor");
    if (pause(ctx)) {
      return cancelled();
    }
    ctx.step(VpnManager.State.SELECTING_TARGET);
    ctx.log("[dry-run] hedef seçiliyor: " + site.getTarget());
    if (pause(ctx)) {
      return cancelled();
    }
    ctx.step(VpnManager.State.FILLING_CREDENTIALS);
    ctx.log("[dry-run] kullanıcı/şifre giriliyor, Connect tıklanıyor");
    if (pause(ctx)) {
      return cancelled();
    }
    ctx.step(VpnManager.State.WAITING_OTP);
    String code = ctx.requestOtp();
    if (code == null) {
      return new ProtocolLine(ProtocolLine.Type.ERR, ctx.isCancelled() ? "CANCELLED" : "TIMEOUT_OTP", "OTP alınamadı", "");
    }
    ctx.step(VpnManager.State.SUBMITTING_OTP);
    ctx.log("[dry-run] OTP gönderiliyor: " + code);
    if (pause(ctx)) {
      return cancelled();
    }
    ctx.step(VpnManager.State.WAIT_UP);
    ctx.log("[dry-run] adaptör Up bekleniyor");
    if (pause(ctx)) {
      return cancelled();
    }
    return new ProtocolLine(ProtocolLine.Type.OK, null, "dry-run", "");
  }

  @Override
  public ProtocolLine disconnect(DriverContext ctx) {
    ctx.log("[dry-run] " + client.getLabel() + " bağlantısı kesiliyor");
    if (pause(ctx)) {
      return cancelled();
    }
    return new ProtocolLine(ProtocolLine.Type.OK, null, "dry-run", "");
  }

  private static boolean pause(DriverContext ctx) {
    try {
      Thread.sleep(400);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return true;
    }
    return ctx.isCancelled();
  }

  private static ProtocolLine cancelled() {
    return new ProtocolLine(ProtocolLine.Type.ERR, "CANCELLED", "iptal edildi", "");
  }

  static String mask(String s) {
    if (s == null || s.isEmpty()) {
      return "(boş)";
    }
    return "*".repeat(Math.min(s.length(), 8));
  }
}
