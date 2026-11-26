package tr.com.envapp.vpn;

/**
 * Bir VPN istemcisini süren sürücü. Her iki metot bloklar ve OK/ERR satırı döner.
 */
public interface VpnClientDriver {

  ProtocolLine connect(VpnSiteDTO site, DriverContext ctx);

  ProtocolLine disconnect(DriverContext ctx);

  /** Sürücünün orkestratöre sunduğu bağlam. */
  interface DriverContext {

    void log(String text);

    void step(VpnManager.State state);

    /** OTP ister; kod gelene, iptal edilene ya da süre dolana kadar bloklar. Kod yoksa null. */
    String requestOtp();

    boolean isCancelled();

    PowerShellRunner runner();

    /** İptal durumunda öldürülmek üzere süreç kaydeder. */
    void track(PowerShellRunner.ScriptProcess process);
  }
}
