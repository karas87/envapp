package tr.com.envapp.vpn;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * data/vpn-sites.json okuma/yazma.
 * Dosya yoksa makinedeki bilinen 6 saha ile (kullanıcı/şifre boş) oluşturulur.
 */
public class VpnSiteStore {

  public static final Path DEFAULT_FILE = Path.of("data", "vpn-sites.json");

  @JsonInclude(JsonInclude.Include.NON_NULL)
  @JsonIgnoreProperties(ignoreUnknown = true)
  public static class Data {
    private String lastConnectedSite;
    private List<VpnSiteDTO> sites = new ArrayList<>();

    public String getLastConnectedSite() {
      return lastConnectedSite;
    }

    public void setLastConnectedSite(String lastConnectedSite) {
      this.lastConnectedSite = lastConnectedSite;
    }

    public List<VpnSiteDTO> getSites() {
      return sites;
    }

    public void setSites(List<VpnSiteDTO> sites) {
      this.sites = sites == null ? new ArrayList<>() : sites;
    }
  }

  private final Path file;
  private final ObjectMapper objectMapper = new ObjectMapper();

  public VpnSiteStore() {
    this(DEFAULT_FILE);
  }

  public VpnSiteStore(Path file) {
    this.file = file;
  }

  public Path getFile() {
    return file;
  }

  /** Dosyayı okur; yoksa boş listeyle oluşturup döner. */
  public Data load() throws IOException {
    if (!Files.exists(file)) {
      Data d = defaults();
      save(d);
      return d;
    }
    Data d = objectMapper.readValue(file.toFile(), Data.class);
    if (d.getSites() == null) {
      d.setSites(new ArrayList<>());
    }
    d.getSites().sort(Comparator.comparing(s -> s.getOrder() == null ? Integer.MAX_VALUE : s.getOrder()));
    return d;
  }

  /** Okur, hata olursa boş veri döner (arayüz için). */
  public Data loadOrEmpty() {
    try {
      return load();
    } catch (IOException e) {
      return new Data();
    }
  }

  public void save(Data data) throws IOException {
    Path dir = file.getParent();
    if (dir != null && !Files.exists(dir)) {
      Files.createDirectories(dir);
    }
    objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), data);
  }

  /** Boş liste: sahalar VPN sekmesinden eklenir (sunucu adları kodda tutulmaz). */
  public static Data defaults() {
    return new Data();
  }
}
