package tr.com.envapp.vpn;

import java.net.URL;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/**
 * SMS doğrulama diyaloğu: geri sayım, Phone Link'ten otomatik dolan kod, elle giriş.
 * Dönen future kodla (ya da iptal/zaman aşımında null ile) tamamlanır; dışarıdan tamamlanırsa diyalog kapanır.
 */
public final class ManualOtpDialog {

  private static final String ROOT_STYLE =
      "-fx-base: #3c3f41;" +
          "-fx-background: #2b2b2b;" +
          "-fx-control-inner-background: #45494a;" +
          "-fx-control-inner-background-alt: #3c3f41;" +
          "-fx-accent: #4b6eaf;" +
          "-fx-focus-color: #4b6eaf;" +
          "-fx-faint-focus-color: #4b6eaf22;" +
          "-fx-text-fill: #e0e0e0;" +
          "-fx-text-background-color: #e0e0e0;" +
          "-fx-text-inner-color: #e0e0e0;" +
          "-fx-control-text-fill: #e0e0e0;" +
          "-fx-prompt-text-fill: #999999;" +
          "-fx-font-family: 'Segoe UI';" +
          "-fx-font-size: 12px;";

  private ManualOtpDialog() {
  }

  /** Herhangi bir iş parçacığından çağrılabilir; diyalog FX thread'de açılır. */
  public static CompletableFuture<String> show(Window owner, String siteName, CompletableFuture<String> autoCode, Duration timeout) {
    CompletableFuture<String> result = new CompletableFuture<>();
    Runnable open = () -> openDialog(owner, siteName, autoCode, timeout, result);
    if (Platform.isFxApplicationThread()) {
      open.run();
    } else {
      Platform.runLater(open);
    }
    return result;
  }

  private static void openDialog(Window owner, String siteName, CompletableFuture<String> autoCode, Duration timeout, CompletableFuture<String> result) {
    Stage stage = new Stage(StageStyle.DECORATED);
    stage.setTitle("SMS doğrulama — " + siteName);
    stage.setAlwaysOnTop(true);
    URL iconUrl = ManualOtpDialog.class.getResource("/setting.png");
    if (iconUrl != null) {
      stage.getIcons().add(new Image(iconUrl.toExternalForm()));
    }
    if (owner != null) {
      stage.initOwner(owner);
      stage.initModality(Modality.NONE);
    }

    Label title = new Label("Telefona gelen SMS kodunu girin");
    title.setStyle("-fx-text-fill: #e0e0e0; -fx-font-size: 13px; -fx-font-weight: bold;");

    long total = Math.max(1, timeout.toSeconds());
    Label countdown = new Label("SMS bekleniyor… (" + total + " sn)");
    countdown.setStyle("-fx-text-fill: #bbbbbb; -fx-font-size: 12px;");
    ProgressIndicator spinner = new ProgressIndicator();
    spinner.setPrefSize(22, 22);
    HBox waitBox = new HBox(8, spinner, countdown);
    waitBox.setAlignment(Pos.CENTER_LEFT);

    Label hint = new Label("Kod Phone Link üzerinden otomatik alınacak; gelmezse elle yazıp Gönder'e basın.");
    hint.setStyle("-fx-text-fill: #999999; -fx-font-size: 11px;");
    hint.setWrapText(true);

    TextField codeField = new TextField();
    codeField.setPromptText("123456");
    codeField.setStyle("-fx-font-family: 'Consolas'; -fx-font-size: 20px; -fx-prompt-text-fill: #666666;");
    codeField.setAlignment(Pos.CENTER);
    codeField.textProperty().addListener((obs, o, n) -> {
      if (n != null && !n.matches("\\d*")) {
        codeField.setText(n.replaceAll("\\D", ""));
      } else if (n != null && n.length() > 8) {
        codeField.setText(n.substring(0, 8));
      }
    });

    Button sendBtn = new Button("Gönder");
    styleButton(sendBtn, "#27ae60", "#2ecc71");
    sendBtn.setDefaultButton(true);
    Button cancelBtn = new Button("İptal");
    styleButton(cancelBtn, "#444444", "#666666");
    cancelBtn.setCancelButton(true);
    HBox buttons = new HBox(8, sendBtn, cancelBtn);
    buttons.setAlignment(Pos.CENTER_RIGHT);

    VBox content = new VBox(10, title, waitBox, hint, codeField, buttons);
    content.setPadding(new Insets(14));
    content.setStyle(ROOT_STYLE);
    VBox.setVgrow(codeField, Priority.NEVER);

    Scene scene = new Scene(content, 380, 210);
    URL css = ManualOtpDialog.class.getResource("/dark-theme.css");
    if (css != null) {
      scene.getStylesheets().add(css.toExternalForm());
    }
    stage.setScene(scene);
    stage.setResizable(false);

    final long[] remaining = {total};
    Timeline timer = new Timeline(new KeyFrame(javafx.util.Duration.seconds(1), e -> {
      remaining[0]--;
      if (remaining[0] <= 0) {
        countdown.setText("Süre doldu");
        if (!result.isDone()) {
          result.complete(null);
        }
      } else {
        countdown.setText("SMS bekleniyor… (" + remaining[0] + " sn)");
      }
    }));
    timer.setCycleCount((int) total);
    timer.play();

    Runnable submit = () -> {
      String code = codeField.getText() == null ? "" : codeField.getText().trim();
      if (!OtpCodeExtractor.isValidCode(code)) {
        codeField.setStyle("-fx-font-family: 'Consolas'; -fx-font-size: 20px; -fx-border-color: #e74c3c; -fx-border-radius: 3;");
        return;
      }
      if (!result.isDone()) {
        result.complete(code);
      }
    };
    sendBtn.setOnAction(e -> submit.run());
    cancelBtn.setOnAction(e -> {
      if (!result.isDone()) {
        result.complete(null);
      }
    });
    stage.setOnCloseRequest(e -> {
      if (!result.isDone()) {
        result.complete(null);
      }
    });

    if (autoCode != null) {
      autoCode.thenAccept(code -> Platform.runLater(() -> {
        if (result.isDone() || code == null || !OtpCodeExtractor.isValidCode(code)) {
          return;
        }
        codeField.setText(code);
        countdown.setText("Kod alındı: " + code + " — 1 sn sonra gönderilecek");
        spinner.setVisible(false);
        PauseTransition pause = new PauseTransition(javafx.util.Duration.seconds(1));
        pause.setOnFinished(ev -> {
          if (!result.isDone() && code.equals(codeField.getText().trim())) {
            result.complete(code);
          }
        });
        pause.play();
      }));
    }

    result.whenComplete((v, t) -> Platform.runLater(() -> {
      timer.stop();
      if (stage.isShowing()) {
        stage.close();
      }
    }));

    stage.show();
    stage.toFront();
    codeField.requestFocus();
  }

  private static void styleButton(Button b, String base, String hover) {
    String s = "-fx-background-color: %s; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 5 14 5 14; -fx-background-radius: 4; -fx-cursor: hand;";
    b.setStyle(String.format(s, base));
    b.setOnMouseEntered(e -> b.setStyle(String.format(s, hover)));
    b.setOnMouseExited(e -> b.setStyle(String.format(s, base)));
  }
}
