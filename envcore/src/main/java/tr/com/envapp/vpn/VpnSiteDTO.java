package tr.com.envapp.vpn;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * data/vpn-sites.json içindeki bir saha kaydı.
 * FORTI için tunnelName, GLOBALPROTECT için portal kullanılır.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class VpnSiteDTO {

  private String name;
  private VpnClient client;
  private String tunnelName;
  private String portal;
  private String username;
  private String password;
  private String checkHost;
  private String note;
  private Integer order;

  public VpnSiteDTO() {
  }

  public VpnSiteDTO(String name, VpnClient client, String target, String username, String password, Integer order) {
    this.name = name;
    this.client = client;
    setTarget(target);
    this.username = username;
    this.password = password;
    this.order = order;
  }

  /** İstemciye göre tünel adı ya da portal adresi. */
  @JsonIgnore
  public String getTarget() {
    return client == VpnClient.GLOBALPROTECT ? portal : tunnelName;
  }

  /** İstemciye göre tünel adı ya da portal adresini ayarlar, diğerini temizler. */
  @JsonIgnore
  public void setTarget(String target) {
    if (client == VpnClient.GLOBALPROTECT) {
      this.portal = target;
      this.tunnelName = null;
    } else {
      this.tunnelName = target;
      this.portal = null;
    }
  }

  public VpnSiteDTO copy() {
    VpnSiteDTO c = new VpnSiteDTO();
    c.name = name;
    c.client = client;
    c.tunnelName = tunnelName;
    c.portal = portal;
    c.username = username;
    c.password = password;
    c.checkHost = checkHost;
    c.note = note;
    c.order = order;
    return c;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
  }

  public VpnClient getClient() {
    return client;
  }

  public void setClient(VpnClient client) {
    this.client = client;
  }

  public String getTunnelName() {
    return tunnelName;
  }

  public void setTunnelName(String tunnelName) {
    this.tunnelName = tunnelName;
  }

  public String getPortal() {
    return portal;
  }

  public void setPortal(String portal) {
    this.portal = portal;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(String username) {
    this.username = username;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(String password) {
    this.password = password;
  }

  public String getCheckHost() {
    return checkHost;
  }

  public void setCheckHost(String checkHost) {
    this.checkHost = checkHost;
  }

  public String getNote() {
    return note;
  }

  public void setNote(String note) {
    this.note = note;
  }

  public Integer getOrder() {
    return order;
  }

  public void setOrder(Integer order) {
    this.order = order;
  }

  @Override
  public String toString() {
    return name + " (" + (client == null ? "?" : client.getLabel()) + ")";
  }
}
