package tr.com.envapp.git;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Netscape/cURL biçimindeki cookie dosyasını (git {@code http.cookiefile}) okur.
 * <p>Satır biçimi (sekme ile ayrılmış):
 * {@code domain  includeSubdomains  path  secure  expires(epoch sn, 0 = oturum)  name  value}.
 * {@code #HttpOnly_} ile başlayan satırlar yorum değil, HttpOnly cookie'dir.</p>
 * <p>Cookie değerleri bellekte tutulmaz; yalnızca uzunlukları saklanır.</p>
 */
public final class NetscapeCookieFile {

  public record Cookie(String domain, String path, boolean secure, boolean httpOnly, long expiresEpochSec, String name, int valueLength) {

    public boolean isSession() {
      return expiresEpochSec <= 0;
    }

    public Instant expiry() {
      return isSession() ? null : Instant.ofEpochSecond(expiresEpochSec);
    }
  }

  private static final String HTTP_ONLY_PREFIX = "#HttpOnly_";
  private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

  private final List<Cookie> cookies;

  private NetscapeCookieFile(List<Cookie> cookies) {
    this.cookies = Collections.unmodifiableList(cookies);
  }

  public static NetscapeCookieFile read(Path file) throws IOException {
    return parse(Files.readString(file, StandardCharsets.UTF_8));
  }

  /** Verilen çerezleri (ad → değer) tek bir domain için secure oturum cookie'si olarak yazar (LF, UTF-8). */
  public static void write(Path file, String domain, Map<String, String> cookies) throws IOException {
    Path dir = file.toAbsolutePath().getParent();
    if (dir != null && !Files.exists(dir)) {
      Files.createDirectories(dir);
    }
    Files.writeString(file, format(domain, cookies), StandardCharsets.UTF_8);
  }

  static String format(String domain, Map<String, String> cookies) {
    StringBuilder sb = new StringBuilder();
    sb.append("# Netscape HTTP Cookie File\n");
    sb.append("# envapp tarafından ").append(FMT.format(Instant.now().atZone(ZoneId.systemDefault()))).append(" tarihinde yazıldı\n\n");
    cookies.forEach((name, value) -> sb.append(domain).append('\t').append("FALSE").append('\t').append('/').append('\t')
        .append("TRUE").append('\t').append('0').append('\t').append(name).append('\t').append(value == null ? "" : value).append('\n'));
    return sb.toString();
  }

  public static NetscapeCookieFile parse(String content) {
    List<Cookie> list = new ArrayList<>();
    if (content == null) {
      return new NetscapeCookieFile(list);
    }
    for (String raw : content.split("\\r?\\n")) {
      String line = raw.stripTrailing();
      if (line.isBlank()) {
        continue;
      }
      boolean httpOnly = false;
      if (line.startsWith(HTTP_ONLY_PREFIX)) {
        httpOnly = true;
        line = line.substring(HTTP_ONLY_PREFIX.length());
      } else if (line.startsWith("#")) {
        continue;
      }
      String[] f = line.split("\t", -1);
      if (f.length < 6) {
        continue;
      }
      long expires;
      try {
        expires = Long.parseLong(f[4].strip());
      } catch (NumberFormatException e) {
        expires = 0;
      }
      String value = f.length >= 7 ? f[6] : "";
      list.add(new Cookie(f[0].strip(), f[2].strip(), "TRUE".equalsIgnoreCase(f[3].strip()), httpOnly, expires, f[5].strip(), value.length()));
    }
    return new NetscapeCookieFile(list);
  }

  public List<Cookie> cookies() {
    return cookies;
  }

  public int size() {
    return cookies.size();
  }

  public boolean isEmpty() {
    return cookies.isEmpty();
  }

  /** Oturum cookie'leri (expires=0) hariç en erken son kullanma anı. */
  public Optional<Instant> earliestExpiry() {
    return cookies.stream()
        .filter(c -> !c.isSession())
        .map(Cookie::expiry)
        .min(Instant::compareTo);
  }

  /** En az bir kalıcı cookie'nin süresi dolmuşsa true. */
  public boolean isExpired(Instant now) {
    return earliestExpiry().map(e -> e.isBefore(now)).orElse(false);
  }

  public boolean hasDomainContaining(String fragment) {
    String f = fragment.toLowerCase();
    return cookies.stream().anyMatch(c -> c.domain().toLowerCase().contains(f));
  }

  public String names() {
    return cookies.stream().map(Cookie::name).collect(Collectors.joining(", "));
  }

  /** Durum satırı için kısa özet: adet, isimler ve geçerlilik. */
  public String describe(Instant now, ZoneId zone) {
    if (cookies.isEmpty()) {
      return "Dosyada cookie yok";
    }
    StringBuilder sb = new StringBuilder();
    sb.append(cookies.size()).append(" cookie (").append(names()).append(")");
    Optional<Instant> exp = earliestExpiry();
    if (exp.isPresent()) {
      String when = FMT.format(exp.get().atZone(zone));
      if (exp.get().isBefore(now)) {
        sb.append(" · SÜRESİ DOLMUŞ (").append(when).append(")");
      } else {
        sb.append(" · ").append(when).append("'e kadar (").append(remaining(Duration.between(now, exp.get()))).append(" kaldı)");
      }
    } else {
      sb.append(" · oturum cookie'leri, son kullanma tarihi yok");
    }
    return sb.toString();
  }

  static String remaining(Duration d) {
    long days = d.toDays();
    long hours = d.toHours() % 24;
    long minutes = d.toMinutes() % 60;
    if (days > 0) {
      return days + " gün " + hours + " sa";
    }
    if (hours > 0) {
      return hours + " sa " + minutes + " dk";
    }
    return Math.max(0, minutes) + " dk";
  }
}
