package tr.com.envapp.kroki;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Kroki sayfasını WebView için hazırlar.
 *
 * <p>Kaynak: {@code data/kroki.html} varsa o (yeni sürüm yeniden derlemeden denenebilir), yoksa paketteki
 * {@code /kroki/kroki.html}. Hazırlık: Google Fonts bağlantıları kaldırılır (ağsız çalışır, çizim beklemez),
 * JavaFX WebKit'in tanımadığı {@code light-dark(a, b)} açık tema değerine çevrilir, ikonları yarım çizdiren
 * {@code vector-effect="non-scaling-stroke"} kaldırılır ve {@code kroki-host.js}
 * ilk betikten önce eklenir. Sonuç {@code %TEMP%\envapp-kroki-<sürüm>\kroki.html} dosyasına yazılır.
 */
public final class KrokiHtml {

  public static final Path OVERRIDE_FILE = Path.of("data", "kroki.html");

  private static final Pattern FONT_LINK =
      Pattern.compile("<link\\b[^>]*fonts\\.(?:googleapis|gstatic)\\.com[^>]*>\\s*", Pattern.CASE_INSENSITIVE);
  private static final Pattern LIGHT_DARK = Pattern.compile("light-dark\\(\\s*([^,()]+?)\\s*,\\s*([^()]+?)\\s*\\)");
  private static final Pattern HEAD_OPEN = Pattern.compile("<head\\b[^>]*>", Pattern.CASE_INSENSITIVE);

  private KrokiHtml() {
  }

  /** Sayfayı hazırlayıp diske yazar ve dosya yolunu döner. */
  public static Path prepare(String version) throws IOException {
    String html = Files.exists(OVERRIDE_FILE)
        ? Files.readString(OVERRIDE_FILE, StandardCharsets.UTF_8)
        : resource("/kroki/kroki.html");
    String out = transform(html, resource("/kroki/kroki-host.js"));
    Path dir = Path.of(System.getProperty("java.io.tmpdir"), "envapp-kroki-" + version);
    Files.createDirectories(dir);
    Path file = dir.resolve("kroki.html");
    Files.writeString(file, out, StandardCharsets.UTF_8);
    return file;
  }

  /** Saf dönüşüm; birim testlerde kullanılır. */
  static String transform(String html, String hostScript) {
    String s = FONT_LINK.matcher(html).replaceAll("");
    s = LIGHT_DARK.matcher(s).replaceAll(m -> Matcher.quoteReplacement(m.group(1)));
    // JavaFX WebKit, dolgulu şekillerde non-scaling-stroke kenarını çizmiyor (ikonlar yarım görünüyor).
    // Kaldırınca kenar ikon ölçeğiyle birlikte büyür; 56 px ikonda fark yaklaşık 0,2 px.
    s = s.replace("vector-effect=\"non-scaling-stroke\" ", "");
    String inject = "<script>\n" + hostScript + "\n</script>\n";
    Matcher head = HEAD_OPEN.matcher(s);
    if (head.find()) {
      return s.substring(0, head.end()) + "\n" + inject + s.substring(head.end());
    }
    return inject + s;
  }

  private static String resource(String name) throws IOException {
    try (InputStream in = KrokiHtml.class.getResourceAsStream(name)) {
      if (in == null) {
        throw new IOException("kaynak bulunamadı: " + name);
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
