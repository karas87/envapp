package tr.com.envapp.kroki;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class KrokiFileBridgeTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  private static JsonNode parse(String s) throws Exception {
    return JSON.readTree(s);
  }

  @Test
  void writesAndReadsTextUnderHomeFolder(@TempDir Path home) throws Exception {
    KrokiFileBridge b = new KrokiFileBridge(home.toString(), home.resolve("kroki.log"));
    assertTrue(parse(b.writeText("~/Documents/Kroki/a.drawio", "<mxfile>ç</mxfile>")).get("ok").asBoolean());
    assertEquals("<mxfile>ç</mxfile>", Files.readString(home.resolve("Documents/Kroki/a.drawio")));
    JsonNode r = parse(b.readText("~\\Documents\\Kroki\\a.drawio"));
    assertEquals("<mxfile>ç</mxfile>", r.get("value").asText());
  }

  @Test
  void binaryRoundTripThroughBase64(@TempDir Path home) throws Exception {
    KrokiFileBridge b = new KrokiFileBridge(home.toString(), home.resolve("kroki.log"));
    byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0, (byte) 0xff};
    String path = home.resolve("x/y.png").toString();
    assertTrue(parse(b.writeBase64(path, Base64.getEncoder().encodeToString(png))).get("ok").asBoolean());
    assertArrayEquals(png, Files.readAllBytes(Path.of(path)));
    assertArrayEquals(png, Base64.getDecoder().decode(parse(b.readBase64(path)).get("value").asText()));
  }

  @Test
  void listsStatsAndChecksExistence(@TempDir Path home) throws Exception {
    KrokiFileBridge b = new KrokiFileBridge(home.toString(), home.resolve("kroki.log"));
    assertTrue(parse(b.mkdir("~/d/sub")).get("ok").asBoolean());
    Files.writeString(home.resolve("d/one.drawio"), "abc");
    JsonNode list = parse(b.readdir("~/d")).get("value");
    assertEquals(2, list.size());
    JsonNode st = parse(b.stat("~/d/one.drawio")).get("value");
    assertEquals(3, st.get("size").asLong());
    assertTrue(st.get("isFile").asBoolean());
    assertTrue(st.get("mtimeMs").asLong() > 0);
    assertTrue(parse(b.exists("~/d/one.drawio")).get("value").asBoolean());
    assertFalse(parse(b.exists("~/d/none.drawio")).get("value").asBoolean());
  }

  @Test
  void missingFileReportsEnoent(@TempDir Path home) throws Exception {
    KrokiFileBridge b = new KrokiFileBridge(home.toString(), home.resolve("kroki.log"));
    JsonNode r = parse(b.readText("~/yok.drawio"));
    assertFalse(r.get("ok").asBoolean());
    assertEquals("ENOENT", r.get("code").asText());
  }

  @Test
  void inflatesRawDeflateLikeDrawio(@TempDir Path home) throws Exception {
    byte[] plain = "%3CmxGraphModel%3E%C3%A7%3C%2FmxGraphModel%3E".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    java.util.zip.Deflater d = new java.util.zip.Deflater(java.util.zip.Deflater.DEFAULT_COMPRESSION, true);
    d.setInput(plain);
    d.finish();
    byte[] buf = new byte[256];
    int n = d.deflate(buf);
    d.end();
    KrokiFileBridge b = new KrokiFileBridge(home.toString(), home.resolve("kroki.log"));
    String b64 = Base64.getEncoder().encodeToString(java.util.Arrays.copyOf(buf, n));
    JsonNode r = parse(b.inflate("deflate-raw", b64));
    assertTrue(r.get("ok").asBoolean());
    assertArrayEquals(plain, Base64.getDecoder().decode(r.get("value").asText()));
    assertFalse(parse(b.inflate("deflate-raw", "AAAA")).get("ok").asBoolean());
  }

  @Test
  void logAppendsLines(@TempDir Path home) throws Exception {
    Path log = home.resolve("data/kroki.log");
    KrokiFileBridge b = new KrokiFileBridge(home.toString(), log);
    b.log("bir");
    b.log("iki");
    assertEquals(2, Files.readAllLines(log).size());
  }
}
