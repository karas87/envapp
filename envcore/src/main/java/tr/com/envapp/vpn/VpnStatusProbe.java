package tr.com.envapp.vpn;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * vpn-status.ps1 ile VPN sanal adaptörlerinin durumunu (ve isteğe bağlı host erişilebilirliğini) okur.
 */
public class VpnStatusProbe {

  /** Sorgu sonucu. */
  public static class VpnStatus {
    private final Map<VpnClient, Boolean> adapterUp = new LinkedHashMap<>();
    private final Map<VpnClient, String> activeTarget = new LinkedHashMap<>();
    private final Map<String, Boolean> reach = new LinkedHashMap<>();
    private String error;

    /** Bağlı istemcinin aktif tüneli/portalı (registry'den), bilinmiyorsa null. */
    public String activeTarget(VpnClient c) {
      return activeTarget.get(c);
    }

    public Map<VpnClient, String> getActiveTarget() {
      return activeTarget;
    }

    public boolean isUp(VpnClient c) {
      return Boolean.TRUE.equals(adapterUp.get(c));
    }

    /** Up olan ilk istemci ya da null. */
    public VpnClient upClient() {
      for (Map.Entry<VpnClient, Boolean> e : adapterUp.entrySet()) {
        if (Boolean.TRUE.equals(e.getValue())) {
          return e.getKey();
        }
      }
      return null;
    }

    public boolean anyUp() {
      return upClient() != null;
    }

    public Boolean reachable(String host) {
      return host == null ? null : reach.get(host);
    }

    public Map<VpnClient, Boolean> getAdapterUp() {
      return adapterUp;
    }

    public Map<String, Boolean> getReach() {
      return reach;
    }

    public String getError() {
      return error;
    }

    @Override
    public String toString() {
      return "adapters=" + adapterUp + " target=" + activeTarget + " reach=" + reach + (error == null ? "" : " error=" + error);
    }
  }

  private final PowerShellRunner runner;

  public VpnStatusProbe(PowerShellRunner runner) {
    this.runner = runner;
  }

  /** Bloklayan sorgu (FX thread dışında çağrılmalı). */
  public VpnStatus probe(List<String> checkHosts) {
    VpnStatus st = new VpnStatus();
    for (VpnClient c : VpnClient.values()) {
      st.adapterUp.put(c, false);
    }
    List<String> args = new ArrayList<>();
    if (checkHosts != null && !checkHosts.isEmpty()) {
      args.add("-CheckHost");
      args.add(String.join(",", checkHosts));
    }
    try {
      PowerShellRunner.ScriptProcess sp = runner.start("vpn-status.ps1", args, line -> {
        switch (line.type()) {
          case ADAPTER -> {
            VpnClient c = VpnClient.fromProtocolKey(line.arg());
            if (c != null) {
              st.adapterUp.put(c, "Up".equalsIgnoreCase(line.text()));
            }
          }
          case REACH -> st.reach.put(line.arg(), "true".equalsIgnoreCase(line.text()));
          case TARGET -> {
            VpnClient c = VpnClient.fromProtocolKey(line.arg());
            if (c != null && !line.text().isBlank()) {
              st.activeTarget.put(c, line.text().trim());
            }
          }
          default -> {
          }
        }
      });
      ProtocolLine end = sp.await(20, TimeUnit.SECONDS);
      if (end.type() == ProtocolLine.Type.ERR) {
        st.error = end.arg() + " " + end.text();
      }
    } catch (IOException e) {
      st.error = e.getMessage();
    }
    return st;
  }
}
