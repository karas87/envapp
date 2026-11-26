package tr.com.envapp.git;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import tr.com.envapp.vpn.ManualOtpDialog;
import tr.com.envapp.vpn.OtpSource;

/**
 * Git sekmesindeki "Stash Cookie File" bölümü: tek buton.
 * Tıklanınca arka planda Stash'e (F5) giriş yapılır, SMS kodu alınır ve git {@code http.cookiefile} dosyası güncellenir.
 */
public class CookieFilePane extends VBox {

  public static final String CREDENTIAL_KEY = "stash";
  public static final Path CREDENTIALS_FILE = Path.of("data", "Dev.json");

  private final Consumer<String> log;
  private final Consumer<String> toast;
  private final OtpSource phoneLink;
  private final Supplier<Window> owner;
  private final Button updateBtn;
  private volatile boolean busy = false;

  public CookieFilePane(Consumer<String> log, Consumer<String> toast, OtpSource phoneLink, Supplier<Window> owner) {
    super(5);
    this.log = log;
    this.toast = toast;
    this.phoneLink = phoneLink;
    this.owner = owner;
    setPadding(new Insets(10, 0, 0, 0));

    Label title = new Label("Stash Cookie File");
    title.setStyle("-fx-text-fill: #a9b7c6; -fx-font-weight: bold;");

    updateBtn = GitTabPane.createStyledButton("🍪  Cookie File Update", e -> update());

    getChildren().addAll(title, updateBtn);
  }

  private void update() {
    if (busy) {
      toast.accept("⚠  Cookie güncellemesi sürüyor");
      return;
    }
    busy = true;
    updateBtn.setDisable(true);
    log.accept("\n> [cookie] Cookie File Update");
    CookieFileUpdater.OtpPrompt prompt = (auto, timeout) -> ManualOtpDialog.show(owner.get(), "Stash", auto, timeout);
    CookieFileUpdater updater = new CookieFileUpdater(
        msg -> log.accept("  [cookie] " + msg), phoneLink, prompt, CREDENTIALS_FILE, CREDENTIAL_KEY);
    Thread.startVirtualThread(() -> {
      CookieFileUpdater.Result r = updater.run();
      Platform.runLater(() -> {
        log.accept("  " + (r.ok() ? "✔ " : "✖ ") + r.message());
        toast.accept((r.ok() ? "✔  " : "✖  ") + r.message());
        busy = false;
        updateBtn.setDisable(false);
      });
    });
  }

  public boolean isBusy() {
    return busy;
  }
}
