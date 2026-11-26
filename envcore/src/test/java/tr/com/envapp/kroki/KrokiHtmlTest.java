package tr.com.envapp.kroki;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class KrokiHtmlTest {

  private static final String HOST = "window.claude = {};";

  @Test
  void removesGoogleFontLinks() {
    String html = "<html><head><link rel=\"preconnect\" href=\"https://fonts.googleapis.com\">\n"
        + "<link href=\"https://fonts.googleapis.com/css2?family=Manrope\" rel=\"stylesheet\">\n"
        + "<link rel=\"icon\" href=\"x.png\"></head></html>";
    String out = KrokiHtml.transform(html, HOST);
    assertFalse(out.contains("fonts.googleapis"));
    assertTrue(out.contains("x.png"));
  }

  @Test
  void replacesLightDarkWithLightValue() {
    String out = KrokiHtml.transform("<head></head><style>:root{--bg:light-dark(#ffffff,#0f1317);--x:light-dark( #fbfbfc , #13181d )}</style>", HOST);
    assertTrue(out.contains("--bg:#ffffff;"));
    assertTrue(out.contains("--x:#fbfbfc}"));
    assertFalse(out.contains("light-dark("));
  }

  @Test
  void dropsNonScalingStrokeThatWebKitCannotDrawOnFilledShapes() {
    String out = KrokiHtml.transform("<head></head><script>const c = `stroke=\"x\" vector-effect=\"non-scaling-stroke\" stroke-linejoin=\"round\"`;</script>", HOST);
    assertFalse(out.contains("vector-effect"));
    assertTrue(out.contains("stroke=\"x\" stroke-linejoin=\"round\""));
  }

  @Test
  void injectsHostScriptRightAfterHead() {
    String out = KrokiHtml.transform("<!DOCTYPE html><html><head lang=\"tr\"><meta charset=\"utf-8\"><script>app()</script></head></html>", HOST);
    int host = out.indexOf(HOST);
    assertTrue(host > out.indexOf("<head lang=\"tr\">"));
    assertTrue(host < out.indexOf("app()"));
  }

  @Test
  void bundledPageTransformsCleanly() throws IOException {
    String page;
    try (InputStream in = KrokiHtml.class.getResourceAsStream("/kroki/kroki.html")) {
      page = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
    String out = KrokiHtml.transform(page, HOST);
    assertFalse(out.contains("light-dark("));
    assertFalse(out.contains("fonts.googleapis"));
    assertEquals(1, out.split(java.util.regex.Pattern.quote(HOST), -1).length - 1);
    assertTrue(out.indexOf(HOST) < out.indexOf("const $ = (s, r = document)"));
  }
}
