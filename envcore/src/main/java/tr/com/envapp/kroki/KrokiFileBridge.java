package tr.com.envapp.kroki;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * WebView'deki Kroki sayfasının dosya işlemleri için Java köprüsü ({@code window.krokiHost}).
 *
 * <p>Metotlar JavaScript'ten FX thread'inde çağrılır ve her zaman JSON döner:
 * {@code {"ok":true,"value":...}} ya da {@code {"ok":false,"code":"ENOENT","error":"..."}}.
 * Yollar {@code ~} ile başlayabilir (kullanıcı klasörü); {@code /} ve {@code \} aynı kabul edilir.
 */
public final class KrokiFileBridge {

  private static final ObjectMapper JSON = new ObjectMapper();

  private final String home;
  private final Path logFile;

  public KrokiFileBridge() {
    this(System.getProperty("user.home"), Path.of("data", "kroki.log"));
  }

  KrokiFileBridge(String home, Path logFile) {
    this.home = home;
    this.logFile = logFile;
  }

  Path resolve(String p) {
    String s = p == null ? "" : p.trim();
    if (s.equals("~")) {
      s = home;
    } else if (s.startsWith("~/") || s.startsWith("~\\")) {
      s = home + s.substring(1);
    }
    return Path.of(s).toAbsolutePath().normalize();
  }

  public String mkdir(String p) {
    try {
      Files.createDirectories(resolve(p));
      return ok(null);
    } catch (Exception e) {
      return fail(e);
    }
  }

  public String exists(String p) {
    try {
      return ok(Files.exists(resolve(p)));
    } catch (Exception e) {
      return fail(e);
    }
  }

  public String stat(String p) {
    try {
      BasicFileAttributes a = Files.readAttributes(resolve(p), BasicFileAttributes.class);
      ObjectNode o = JSON.createObjectNode();
      o.put("size", a.size());
      o.put("mtimeMs", a.lastModifiedTime().toMillis());
      o.put("isFile", a.isRegularFile());
      o.put("isDirectory", a.isDirectory());
      return ok(o);
    } catch (Exception e) {
      return fail(e);
    }
  }

  public String readdir(String p) {
    try (DirectoryStream<Path> ds = Files.newDirectoryStream(resolve(p))) {
      ArrayNode arr = JSON.createArrayNode();
      for (Path c : ds) {
        ObjectNode o = arr.addObject();
        o.put("name", c.getFileName().toString());
        o.put("isFile", Files.isRegularFile(c));
        o.put("isDirectory", Files.isDirectory(c));
      }
      return ok(arr);
    } catch (Exception e) {
      return fail(e);
    }
  }

  public String readText(String p) {
    try {
      return ok(Files.readString(resolve(p), StandardCharsets.UTF_8));
    } catch (Exception e) {
      return fail(e);
    }
  }

  public String readBase64(String p) {
    try {
      return ok(Base64.getEncoder().encodeToString(Files.readAllBytes(resolve(p))));
    } catch (Exception e) {
      return fail(e);
    }
  }

  public String writeText(String p, String text) {
    try {
      Path f = resolve(p);
      createParent(f);
      Files.writeString(f, text == null ? "" : text, StandardCharsets.UTF_8);
      return ok(null);
    } catch (Exception e) {
      return fail(e);
    }
  }

  public String writeBase64(String p, String b64) {
    try {
      Path f = resolve(p);
      createParent(f);
      Files.write(f, Base64.getDecoder().decode(b64 == null ? "" : b64));
      return ok(null);
    } catch (Exception e) {
      return fail(e);
    }
  }

  /**
   * Sıkıştırılmış veriyi açar ({@code DecompressionStream} yerine; JavaFX WebKit'te yok).
   * Biçimler: {@code deflate-raw} (draw.io sıkıştırması), {@code deflate} (zlib), {@code gzip}.
   */
  public String inflate(String format, String b64) {
    try {
      byte[] in = Base64.getDecoder().decode(b64 == null ? "" : b64);
      byte[] out;
      if ("gzip".equals(format)) {
        try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(in))) {
          out = gz.readAllBytes();
        }
      } else {
        Inflater inf = new Inflater("deflate-raw".equals(format));
        try (InflaterInputStream z = new InflaterInputStream(new ByteArrayInputStream(in), inf)) {
          out = z.readAllBytes();
        } finally {
          inf.end();
        }
      }
      return ok(Base64.getEncoder().encodeToString(out));
    } catch (Exception e) {
      return fail(e);
    }
  }

  /** Dosyayı Gezgin'de seçili gösterir. */
  public String showInFolder(String p) {
    try {
      new ProcessBuilder("explorer.exe", "/select," + resolve(p)).start();
      return ok(null);
    } catch (Exception e) {
      return fail(e);
    }
  }

  /** Sayfadaki JavaScript hatalarını data/kroki.log dosyasına ekler (teşhis için). */
  public void log(String msg) {
    try {
      if (logFile.getParent() != null) {
        Files.createDirectories(logFile.getParent());
      }
      String line = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
          + " " + msg + System.lineSeparator();
      Files.writeString(logFile, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException ignored) {
      // log yazılamazsa sayfanın çalışmasını engelleme
    }
  }

  private static void createParent(Path f) throws IOException {
    if (f.getParent() != null) {
      Files.createDirectories(f.getParent());
    }
  }

  private static String ok(Object value) {
    ObjectNode o = JSON.createObjectNode();
    o.put("ok", true);
    o.set("value", JSON.valueToTree(value));
    return o.toString();
  }

  private static String fail(Exception e) {
    ObjectNode o = JSON.createObjectNode();
    o.put("ok", false);
    boolean missing = e instanceof NoSuchFileException;
    o.put("code", missing ? "ENOENT" : "EIO");
    String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    o.put("error", missing ? "dosya ya da klasör yok: " + msg : msg);
    return o.toString();
  }
}
