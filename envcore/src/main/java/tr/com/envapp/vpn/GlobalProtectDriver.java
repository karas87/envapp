package tr.com.envapp.vpn;

import java.util.List;

/**
 * Palo Alto GlobalProtect (PanGPA) sürücüsü: gp-connect.ps1 / gp-disconnect.ps1.
 */
public class GlobalProtectDriver extends ScriptDriver {

  @Override
  public ProtocolLine connect(VpnSiteDTO site, DriverContext ctx) {
    List<String> args = List.of(
        "-Portal", nz(site.getPortal()),
        "-User", nz(site.getUsername()));
    return runScript("gp-connect.ps1", args, nz(site.getPassword()), CONNECT_TIMEOUT_SEC, ctx);
  }

  @Override
  public ProtocolLine disconnect(DriverContext ctx) {
    return runScript("gp-disconnect.ps1", List.of(), null, DISCONNECT_TIMEOUT_SEC, ctx);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
