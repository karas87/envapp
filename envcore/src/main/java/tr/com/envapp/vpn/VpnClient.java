package tr.com.envapp.vpn;

/**
 * Desteklenen VPN istemcileri.
 */
public enum VpnClient {

  FORTI("FortiClient", "Fortinet SSL VPN", "FORTI"),
  GLOBALPROTECT("GlobalProtect", "PANGP Virtual", "GP");

  private final String label;
  private final String adapterDescriptionPrefix;
  private final String protocolKey;

  VpnClient(String label, String adapterDescriptionPrefix, String protocolKey) {
    this.label = label;
    this.adapterDescriptionPrefix = adapterDescriptionPrefix;
    this.protocolKey = protocolKey;
  }

  /** Arayüzde gösterilen ad. */
  public String getLabel() {
    return label;
  }

  /** Get-NetAdapter InterfaceDescription öneki (bağlantı durumu tespiti). */
  public String getAdapterDescriptionPrefix() {
    return adapterDescriptionPrefix;
  }

  /** PowerShell satır protokolünde kullanılan kısa anahtar (ADAPTER FORTI Up gibi). */
  public String getProtocolKey() {
    return protocolKey;
  }

  public static VpnClient fromProtocolKey(String key) {
    for (VpnClient c : values()) {
      if (c.protocolKey.equalsIgnoreCase(key)) {
        return c;
      }
    }
    return null;
  }

  @Override
  public String toString() {
    return label;
  }
}
