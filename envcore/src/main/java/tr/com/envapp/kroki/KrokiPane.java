package tr.com.envapp.kroki;

import java.awt.Desktop;
import java.net.URI;
import java.nio.file.Path;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import netscape.javascript.JSObject;

/**
 * "Kroki" sekmesi: Kroki diyagram editörünü (tek dosyalık HTML) WebView içinde çalıştırır.
 *
 * <p>WebView ağır olduğu için sekme ilk seçildiğinde yüklenir ({@link #ensureLoaded()}). Kroki'nin
 * kaydet/aç/dışa aktar işlemleri {@link KrokiFileBridge} ile diske yapılır; otomatik kayıt WebView'in
 * localStorage'ında ({@code data/kroki-webview}) tutulur.
 */
public final class KrokiPane {

  private static final Path WEB_DATA_DIR = Path.of("data", "kroki-webview");

  private final String version;
  // Köprü nesnesine güçlü referans tutulmalı; aksi halde JS tarafındaki window.krokiHost GC ile kaybolabilir.
  private final KrokiFileBridge bridge = new KrokiFileBridge();
  private final BorderPane root = new BorderPane();
  private WebView webView;
  private String pageUrl;
  private boolean loaded;

  public KrokiPane(String version) {
    this.version = version;
  }

  public Node build() {
    root.setCenter(message("Kroki yükleniyor…"));
    return root;
  }

  /** Sekme ilk seçildiğinde çağrılır; sayfayı bir kez yükler. */
  public void ensureLoaded() {
    if (loaded) {
      return;
    }
    loaded = true;
    try {
      pageUrl = KrokiHtml.prepare(version).toUri().toString();
      webView = new WebView();
      webView.setContextMenuEnabled(false);
      WebEngine engine = webView.getEngine();
      engine.setUserDataDirectory(WEB_DATA_DIR.toAbsolutePath().toFile());
      engine.getLoadWorker().stateProperty().addListener((obs, old, state) -> {
        if (state == Worker.State.SUCCEEDED && pageUrl.equals(engine.getLocation())) {
          JSObject window = (JSObject) engine.executeScript("window");
          window.setMember("krokiHost", bridge);
        } else if (state == Worker.State.FAILED) {
          Throwable ex = engine.getLoadWorker().getException();
          root.setCenter(message("Kroki yüklenemedi: " + (ex == null ? "bilinmeyen hata" : ex.getMessage())));
        }
      });
      // Sayfadan dışarı giden bir bağlantı WebView'i Kroki'den uzaklaştırmasın: tarayıcıda aç, Kroki'ye dön.
      engine.locationProperty().addListener((obs, old, loc) -> {
        if (loc != null && !loc.isEmpty() && !loc.equals(pageUrl) && (loc.startsWith("http://") || loc.startsWith("https://"))) {
          openInBrowser(loc);
          Platform.runLater(() -> engine.load(pageUrl));
        }
      });
      engine.setOnError(ev -> bridge.log("WebView hata: " + ev.getMessage()));
      engine.load(pageUrl);
      root.setCenter(webView);
    } catch (Exception e) {
      root.setCenter(message("Kroki açılamadı: " + e.getMessage()));
      bridge.log("Kroki açılamadı: " + e);
    }
  }

  private static void openInBrowser(String url) {
    try {
      if (Desktop.isDesktopSupported()) {
        Desktop.getDesktop().browse(URI.create(url));
      }
    } catch (Exception ignored) {
      // tarayıcı açılamazsa sessizce geç
    }
  }

  private static Label message(String text) {
    Label l = new Label(text);
    l.setStyle("-fx-text-fill: #c8c8c8; -fx-font-size: 13px;");
    BorderPane.setAlignment(l, Pos.CENTER);
    return l;
  }
}
