package tr.com.envapp.git;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Stash önündeki F5 BigIP APM "modern" giriş akışı.
 * <p>Akış: {@code GET /t2fa/index.html} → {@code 302 /my.policy} → logon sayfası (alan tanımları HTML içindeki
 * {@code appLoader.configure({...})} JSON'unda) → alanlar {@code POST /my.policy} ile form-encoded gönderilir →
 * SMS kodu sayfası → kod gönderilir → {@code 302} landing. Başarıda çerez kavanozundaki {@code MRHSession} yetkilidir.</p>
 */
public final class StashLoginClient {

  public static final String LANDING = "/t2fa/index.html";
  public static final String POLICY = "/my.policy";

  private static final Duration TIMEOUT = Duration.ofSeconds(20);
  private static final String CONFIGURE_MARKER = "appLoader.configure(";

  /** Logon formundaki bir alan. {@code options} select için seçenek değerleri. */
  public record Field(String name, String type, String value, List<String> options) {

    public boolean isInput() {
      return "text".equalsIgnoreCase(type) || "password".equalsIgnoreCase(type);
    }

    public boolean isSelect() {
      return "select".equalsIgnoreCase(type);
    }
  }

  /** Sayfanın ayrıştırılmış hali. {@code pageType} "logon" dışındaysa alanlar boştur. */
  public record LogonPage(String pageType, List<Field> fields, String landingUri, String errorText) {

    public boolean isLogon() {
      return "logon".equalsIgnoreCase(pageType);
    }

    public boolean hasField(String name) {
      return fields.stream().anyMatch(f -> f.name().equalsIgnoreCase(name));
    }

    /** Kullanıcı adı + şifre isteyen ilk adım sayfası mı? */
    public boolean asksCredentials() {
      return isLogon() && hasField("username") && hasField("password");
    }

    public Optional<Field> firstInput() {
      return fields.stream().filter(Field::isInput).findFirst();
    }

    public String fieldNames() {
      return fields.stream().map(Field::name).collect(Collectors.joining(", "));
    }
  }

  public enum Kind { SUCCESS, PAGE, FAILED }

  /** Bir isteğin sonucu: giriş tamamlandı, yeni bir sayfa geldi ya da hata. */
  public record Step(Kind kind, LogonPage page, String message) {

    static Step success() {
      return new Step(Kind.SUCCESS, null, "");
    }

    static Step page(LogonPage p) {
      return new Step(Kind.PAGE, p, "");
    }

    static Step failed(String m) {
      return new Step(Kind.FAILED, null, m);
    }
  }

  private final String base;
  private final HttpClient client;
  private final CookieManager cookies;
  private final ObjectMapper mapper = new ObjectMapper();

  /** @param baseUrl Stash kök adresi, ör. {@code https://stash.example.com} (yol kısmı atılır) */
  public StashLoginClient(String baseUrl) {
    this.base = normalizeBase(baseUrl);
    this.cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    this.client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .cookieHandler(cookies)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
  }

  public String baseUrl() {
    return base;
  }

  /** Çerez dosyasına yazılacak domain (host adı). */
  public String cookieDomain() {
    return URI.create(base).getHost();
  }

  /** Landing sayfasına gider, yönlendirmeyi izler ve ilk logon sayfasını döner. */
  public Step open() throws IOException, InterruptedException {
    HttpResponse<String> r = send(get(base + LANDING));
    if (isRedirect(r)) {
      String loc = location(r);
      if (!loc.contains(POLICY)) {
        return Step.failed("Beklenmeyen yönlendirme: " + loc);
      }
      r = send(get(absolute(loc)));
    }
    if (r.statusCode() != 200) {
      return Step.failed("Giriş sayfası alınamadı: HTTP " + r.statusCode());
    }
    LogonPage page = parseLogonPage(r.body());
    if (page == null) {
      return Step.failed("Giriş sayfası tanınmadı (F5 logon JSON'u bulunamadı)");
    }
    return Step.page(page);
  }

  /** Alanları {@code POST /my.policy} ile gönderir ve sonucu sınıflandırır. */
  public Step submit(Map<String, String> fields) throws IOException, InterruptedException {
    String body = fields.entrySet().stream()
        .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue() == null ? "" : e.getValue(), StandardCharsets.UTF_8))
        .collect(Collectors.joining("&"));
    HttpRequest req = HttpRequest.newBuilder()
        .uri(URI.create(base + POLICY))
        .timeout(TIMEOUT)
        .header("Content-Type", "application/x-www-form-urlencoded")
        .header("Referer", base + POLICY)
        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
        .build();
    HttpResponse<String> r = send(req);
    if (isRedirect(r)) {
      String loc = location(r);
      if (!loc.contains(POLICY)) {
        return Step.success(); // landing'e yönlendirildi: oturum açıldı
      }
      r = send(get(absolute(loc)));
      if (isRedirect(r)) {
        return location(r).contains(POLICY) ? Step.failed("Giriş döngüye girdi: " + location(r)) : Step.success();
      }
    }
    if (r.statusCode() != 200) {
      return Step.failed("Beklenmeyen yanıt: HTTP " + r.statusCode());
    }
    LogonPage page = parseLogonPage(r.body());
    if (page == null) {
      return Step.failed("Yanıt sayfası tanınmadı (HTTP 200, F5 logon JSON'u yok)");
    }
    if (page.isLogon()) {
      return Step.page(page);
    }
    String err = page.errorText() == null || page.errorText().isBlank() ? "" : " — " + page.errorText();
    return Step.failed("F5 '" + page.pageType() + "' sayfası döndü" + err);
  }

  /** Kavanozdaki Stash çerezleri (ad → değer). */
  public Map<String, String> sessionCookies() {
    Map<String, String> out = new LinkedHashMap<>();
    for (HttpCookie c : cookies.getCookieStore().get(URI.create(base))) {
      out.put(c.getName(), c.getValue());
    }
    return out;
  }

  // ---------------------------------------------------------------------------
  // Ayrıştırma
  // ---------------------------------------------------------------------------

  /** HTML'deki {@code appLoader.configure({...})} JSON'unu okur; bulunamazsa null. */
  public static LogonPage parseLogonPage(String html) {
    if (html == null) {
      return null;
    }
    int at = html.indexOf(CONFIGURE_MARKER);
    if (at < 0) {
      return null;
    }
    String json = balancedBraces(html, html.indexOf('{', at + CONFIGURE_MARKER.length()));
    if (json == null) {
      return null;
    }
    JsonNode root;
    try {
      root = new ObjectMapper().readTree(json);
    } catch (IOException e) {
      return null;
    }
    String pageType = root.path("pageType").asText("");
    List<Field> fields = new ArrayList<>();
    for (JsonNode f : root.path("logon").path("form").path("fields")) {
      List<String> options = new ArrayList<>();
      for (JsonNode o : f.path("options")) {
        options.add(o.path("value").asText(""));
      }
      fields.add(new Field(f.path("name").asText(""), f.path("type").asText(""), f.path("value").asText(""), options));
    }
    String landing = root.path("general").path("config").path("landingUri").asText("");
    if (landing.isEmpty()) {
      landing = root.path("config").path("landingUri").asText("");
    }
    return new LogonPage(pageType, fields, landing, collectErrorText(root));
  }

  /** {@code logon} alt ağacında adı "error" içeren anahtarlardaki boş olmayan metinler (F5 giriş hatası). */
  static String collectErrorText(JsonNode root) {
    List<String> out = new ArrayList<>();
    walk(root.path("logon"), "", out);
    return String.join(" | ", out);
  }

  private static void walk(JsonNode n, String key, List<String> out) {
    if (n.isObject()) {
      n.fields().forEachRemaining(e -> walk(e.getValue(), e.getKey(), out));
    } else if (n.isArray()) {
      n.forEach(c -> walk(c, key, out));
    } else if (n.isTextual()) {
      String k = key.toLowerCase(Locale.ROOT);
      String v = n.asText().strip();
      if (!v.isEmpty() && k.contains("error") && !k.contains("image") && !k.contains("caption")) {
        out.add(v);
      }
    }
  }

  /** {@code start} konumundaki '{' ile başlayan dengeli bloğu döner (string içindeki parantezleri atlar). */
  static String balancedBraces(String s, int start) {
    if (start < 0 || start >= s.length() || s.charAt(start) != '{') {
      return null;
    }
    int depth = 0;
    boolean inString = false;
    for (int i = start; i < s.length(); i++) {
      char c = s.charAt(i);
      if (inString) {
        if (c == '\\') {
          i++;
        } else if (c == '"') {
          inString = false;
        }
        continue;
      }
      if (c == '"') {
        inString = true;
      } else if (c == '{') {
        depth++;
      } else if (c == '}') {
        depth--;
        if (depth == 0) {
          return s.substring(start, i + 1);
        }
      }
    }
    return null;
  }

  // ---------------------------------------------------------------------------
  // HTTP yardımcıları
  // ---------------------------------------------------------------------------

  private static HttpRequest get(String url) {
    return HttpRequest.newBuilder().uri(URI.create(url)).timeout(TIMEOUT).GET().build();
  }

  private HttpResponse<String> send(HttpRequest req) throws IOException, InterruptedException {
    return client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
  }

  private static boolean isRedirect(HttpResponse<?> r) {
    int s = r.statusCode();
    return s == 301 || s == 302 || s == 303 || s == 307 || s == 308;
  }

  private static String location(HttpResponse<?> r) {
    return r.headers().firstValue("Location").orElse("");
  }

  String absolute(String loc) {
    if (loc.startsWith("http://") || loc.startsWith("https://")) {
      return loc;
    }
    return base + (loc.startsWith("/") ? loc : "/" + loc);
  }

  /** "stash.x.com", "https://stash.x.com/", "https://stash.x.com/t2fa/index.html" → "https://stash.x.com". */
  static String normalizeBase(String url) {
    String u = url == null ? "" : url.strip();
    if (u.isEmpty()) {
      throw new IllegalArgumentException("Stash adresi boş");
    }
    if (!u.contains("://")) {
      u = "https://" + u;
    }
    URI uri = URI.create(u);
    if (uri.getHost() == null) {
      throw new IllegalArgumentException("Geçersiz Stash adresi: " + url);
    }
    String port = uri.getPort() > 0 ? ":" + uri.getPort() : "";
    return uri.getScheme() + "://" + uri.getHost() + port;
  }
}
