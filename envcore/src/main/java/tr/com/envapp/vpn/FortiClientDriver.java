package tr.com.envapp.vpn;

import java.nio.file.Path;
import java.util.List;

/**
 * FortiClient SSL VPN sürücüsü: forti-connect.ps1 / forti-disconnect.ps1.
 * Ana pencere CEF tabanlı olduğu için adımlar data/forti-macro.json makrosu ile yürütülür (kalibrasyon gerekir).
 */
public class FortiClientDriver extends ScriptDriver {

  public static final Path MACRO_FILE = Path.of("data", "forti-macro.json");

  @Override
  public ProtocolLine connect(VpnSiteDTO site, DriverContext ctx) {
    List<String> args = List.of(
        "-Tunnel", nz(site.getTunnelName()),
        "-User", nz(site.getUsername()),
        "-MacroFile", MACRO_FILE.toAbsolutePath().toString());
    return runScript("forti-connect.ps1", args, nz(site.getPassword()), CONNECT_TIMEOUT_SEC, ctx);
  }

  @Override
  public ProtocolLine disconnect(DriverContext ctx) {
    return runScript("forti-disconnect.ps1", List.of("-MacroFile", MACRO_FILE.toAbsolutePath().toString()), null, DISCONNECT_TIMEOUT_SEC, ctx);
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
