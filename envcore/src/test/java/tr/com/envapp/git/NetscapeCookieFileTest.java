package tr.com.envapp.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NetscapeCookieFileTest {

  private static final String SAMPLE = """
      # Netscape HTTP Cookie File
      # https://curl.haxx.se/rfc/cookie_spec.html
      # This is a generated file! Do not edit.

      stash.example.com\tFALSE\t/\tTRUE\t0\tMRHSession\tabcdef0123456789
      #HttpOnly_stash.example.com\tFALSE\t/\tTRUE\t0\tLastMRH_Session\t0123abcd
      .example.com\tTRUE\t/\tTRUE\t1893456000\tTIN\t12345
      bozuk satir
      """;

  @Test
  void parsesCommentsHttpOnlyAndSessionCookies() {
    NetscapeCookieFile cf = NetscapeCookieFile.parse(SAMPLE);
    assertEquals(3, cf.size());
    assertEquals("MRHSession, LastMRH_Session, TIN", cf.names());
    assertTrue(cf.cookies().get(0).isSession());
    assertFalse(cf.cookies().get(0).httpOnly());
    assertTrue(cf.cookies().get(1).httpOnly());
    assertEquals("stash.example.com", cf.cookies().get(1).domain());
    assertEquals(16, cf.cookies().get(0).valueLength());
    assertTrue(cf.hasDomainContaining("example"));
    assertFalse(cf.hasDomainContaining("baska-host"));
  }

  @Test
  void earliestExpiryIgnoresSessionCookies() {
    NetscapeCookieFile cf = NetscapeCookieFile.parse(SAMPLE);
    assertEquals(Instant.ofEpochSecond(1893456000L), cf.earliestExpiry().orElseThrow());
    assertFalse(cf.isExpired(Instant.ofEpochSecond(1893455999L)));
    assertTrue(cf.isExpired(Instant.ofEpochSecond(1893456001L)));
  }

  @Test
  void sessionOnlyFileHasNoExpiry() {
    NetscapeCookieFile cf = NetscapeCookieFile.parse("a.example\tFALSE\t/\tFALSE\t0\tx\ty\n");
    assertTrue(cf.earliestExpiry().isEmpty());
    assertFalse(cf.isExpired(Instant.now()));
    assertTrue(cf.describe(Instant.now(), ZoneId.of("Europe/Istanbul")).contains("oturum cookie'leri"));
  }

  @Test
  void emptyValueIsAccepted() {
    NetscapeCookieFile cf = NetscapeCookieFile.parse("a.example\tFALSE\t/\tFALSE\t0\tempty\t\n");
    assertEquals(1, cf.size());
    assertEquals(0, cf.cookies().get(0).valueLength());
  }

  @Test
  void describeShowsExpiredOrRemaining() {
    Instant exp = Instant.ofEpochSecond(1893456000L);
    NetscapeCookieFile cf = NetscapeCookieFile.parse("a.example\tFALSE\t/\tFALSE\t" + exp.getEpochSecond() + "\tx\ty\n");
    ZoneId zone = ZoneId.of("Europe/Istanbul");
    String expired = cf.describe(exp.plusSeconds(60), zone);
    assertTrue(expired.contains("SÜRESİ DOLMUŞ"), expired);
    String valid = cf.describe(exp.minus(Duration.ofDays(2)).minus(Duration.ofHours(3)), zone);
    assertTrue(valid.contains("2 gün 3 sa kaldı"), valid);
  }

  @Test
  void remainingFormats() {
    assertEquals("1 gün 2 sa", NetscapeCookieFile.remaining(Duration.ofHours(26)));
    assertEquals("5 sa 7 dk", NetscapeCookieFile.remaining(Duration.ofMinutes(307)));
    assertEquals("12 dk", NetscapeCookieFile.remaining(Duration.ofMinutes(12)));
  }

  @Test
  void writeThenReadRoundTrip(@TempDir Path dir) throws IOException {
    Path f = dir.resolve("sub").resolve("cookiefile.txt");
    Map<String, String> cookies = new LinkedHashMap<>();
    cookies.put("MRHSession", "0123456789abcdef0123456789abcdef");
    cookies.put("LastMRH_Session", "89abcdef");
    NetscapeCookieFile.write(f, "stash.example.com", cookies);

    String text = Files.readString(f);
    assertTrue(text.startsWith("# Netscape HTTP Cookie File\n"), text);
    assertTrue(text.contains("stash.example.com\tFALSE\t/\tTRUE\t0\tMRHSession\t0123456789abcdef0123456789abcdef\n"), text);
    assertFalse(text.contains("\r"), "LF bekleniyor");

    NetscapeCookieFile cf = NetscapeCookieFile.read(f);
    assertEquals(2, cf.size());
    assertEquals("MRHSession, LastMRH_Session", cf.names());
    assertTrue(cf.cookies().get(0).secure());
    assertTrue(cf.cookies().get(0).isSession());
    assertTrue(cf.hasDomainContaining("example"));
  }

  @Test
  void emptyAndNullContent() {
    assertTrue(NetscapeCookieFile.parse("").isEmpty());
    assertTrue(NetscapeCookieFile.parse(null).isEmpty());
    assertEquals("Dosyada cookie yok", NetscapeCookieFile.parse("# only comment").describe(Instant.now(), ZoneId.systemDefault()));
  }
}
