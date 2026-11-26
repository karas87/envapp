package tr.com.envapp.vpn;

import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Tablo satırı: JSON modelini (VpnSiteDTO) sarar, arayüz durumunu JavaFX property olarak tutar.
 */
public class VpnSiteRow {

  public static final String STATUS_DISCONNECTED = "○";
  public static final String STATUS_CONNECTED = "● Bağlı";
  public static final String STATUS_CONNECTED_GUESS = "● Bağlı (tahmini)";
  public static final String STATUS_ERROR = "✖ Hata";

  private final VpnSiteDTO site;
  private final StringProperty status = new SimpleStringProperty(STATUS_DISCONNECTED);

  public VpnSiteRow(VpnSiteDTO site) {
    this.site = site;
  }

  public VpnSiteDTO getSite() {
    return site;
  }

  public StringProperty statusProperty() {
    return status;
  }

  public String getStatus() {
    return status.get();
  }

  public void setStatus(String value) {
    status.set(value);
  }

  public String getName() {
    return site.getName();
  }

  public String getClientLabel() {
    return site.getClient() == null ? "-" : site.getClient().getLabel();
  }

  public String getTarget() {
    return site.getTarget();
  }

  public String getUsername() {
    return site.getUsername();
  }

  public String getPassword() {
    return site.getPassword();
  }
}
