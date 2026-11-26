package tr.com.envapp.vpn;

import java.io.IOException;
import java.net.URL;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;

/**
 * VPN sekmesi: saha listesi, tek tıkla bağlan/kes, log alanı, SMS kodu diyaloğu.
 */
public class VpnPane {

  private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("HH:mm:ss");
  private static final int STATUS_REFRESH_SEC = 15;

  private static final String BTN_GREEN = "-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 14 4 14; -fx-background-radius: 4; -fx-cursor: hand;";
  private static final String BTN_GREEN_HOVER = "-fx-background-color: #2ecc71; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 14 4 14; -fx-background-radius: 4; -fx-cursor: hand;";
  private static final String BTN_RED = "-fx-background-color: #c0392b; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 14 4 14; -fx-background-radius: 4; -fx-cursor: hand;";
  private static final String BTN_RED_HOVER = "-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 14 4 14; -fx-background-radius: 4; -fx-cursor: hand;";
  private static final String BTN_GREY = "-fx-background-color: #444444; -fx-text-fill: #e0e0e0; -fx-font-size: 11px; -fx-padding: 4 12 4 12; -fx-background-radius: 4; -fx-cursor: hand;";
  private static final String BTN_GREY_HOVER = "-fx-background-color: #666666; -fx-text-fill: #e0e0e0; -fx-font-size: 11px; -fx-padding: 4 12 4 12; -fx-background-radius: 4; -fx-cursor: hand;";
  private static final String BTN_BLUE = "-fx-background-color: #4b6eaf; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 14 4 14; -fx-background-radius: 4; -fx-cursor: hand;";
  private static final String BTN_BLUE_HOVER = "-fx-background-color: #6a8fd8; -fx-text-fill: white; -fx-font-size: 11px; -fx-font-weight: bold; -fx-padding: 4 14 4 14; -fx-background-radius: 4; -fx-cursor: hand;";
  private static final String PANEL_STYLE = "-fx-border-color: #555555; -fx-border-radius: 4; -fx-background-color: #3c3f41; -fx-background-radius: 4;";
  private static final String LABEL_STYLE = "-fx-text-fill: #e0e0e0; -fx-font-weight: bold;";
  private static final String FIELD_STYLE = "-fx-prompt-text-fill: #bbbbbb;";

  private final VpnSiteStore store;
  private final PowerShellRunner runner;
  private final VpnStatusProbe probe;
  private final VpnManager manager;
  private final ExecutorService statusExecutor = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "vpn-status");
    t.setDaemon(true);
    return t;
  });
  private final AtomicBoolean probing = new AtomicBoolean(false);

  private VpnSiteStore.Data data = new VpnSiteStore.Data();
  private final ObservableList<VpnSiteRow> rows = FXCollections.observableArrayList();

  private TableView<VpnSiteRow> table;
  private Label statusLabel;
  private Button connectBtn;
  private Button disconnectBtn;
  private Button cancelBtn;
  private Button refreshBtn;
  private Button editBtn;
  private Button deleteBtn;
  private CheckBox dryRunCheck;
  private TextArea logArea;
  private Timeline statusTimer;

  // Form
  private VBox formPanel;
  private Button formToggleBtn;
  private TextField nameField;
  private ComboBox<VpnClient> clientCombo;
  private Label targetLabel;
  private TextField targetField;
  private TextField userField;
  private PasswordField passwordField;
  private TextField passwordVisible;
  private TextField checkHostField;
  private TextField noteField;
  private Button formSaveBtn;
  private VpnSiteDTO editing; // null = ekleme modu

  public VpnPane(String appVersion) {
    this.store = new VpnSiteStore();
    this.runner = new PowerShellRunner(appVersion);
    this.probe = new VpnStatusProbe(runner);
    PhoneLinkOtpSource phoneLink = new PhoneLinkOtpSource(runner, this::appendLog);
    VpnManager.OtpPrompt prompt = (site, autoCode, timeout) -> ManualOtpDialog.show(ownerWindow(), site.getName(), autoCode, timeout);
    this.manager = new VpnManager(runner, probe, store, VpnManager.defaultDrivers(), phoneLink, prompt);
  }

  public Pane build() {
    initComponents();
    Pane root = buildLayout();
    loadSites();
    statusTimer = new Timeline(new KeyFrame(Duration.seconds(STATUS_REFRESH_SEC), e -> refreshStatus(false)));
    statusTimer.setCycleCount(Timeline.INDEFINITE);
    statusTimer.play();
    Platform.runLater(() -> refreshStatus(false));
    return root;
  }

  public void shutdown() {
    if (statusTimer != null) {
      statusTimer.stop();
    }
    manager.shutdown();
    statusExecutor.shutdownNow();
  }

  // ---------------------------------------------------------------------------
  // Bileşenler
  // ---------------------------------------------------------------------------

  private void initComponents() {
    statusLabel = new Label("Durum sorgulanıyor…");
    statusLabel.setStyle("-fx-text-fill: #bbbbbb; -fx-font-size: 13px; -fx-font-weight: bold;");

    refreshBtn = styled(new Button("⟳  Yenile"), BTN_GREY, BTN_GREY_HOVER);
    refreshBtn.setOnAction(e -> refreshStatus(true));

    connectBtn = styled(new Button("🔌  Bağlan"), BTN_GREEN, BTN_GREEN_HOVER);
    connectBtn.setOnAction(e -> connectSelected());
    connectBtn.setDisable(true);

    disconnectBtn = styled(new Button("⏏  Bağlantıyı Kes"), BTN_BLUE, BTN_BLUE_HOVER);
    disconnectBtn.setOnAction(e -> disconnectCurrent());

    cancelBtn = styled(new Button("✖  İptal"), BTN_RED, BTN_RED_HOVER);
    cancelBtn.setOnAction(e -> manager.cancel());
    cancelBtn.setVisible(false);
    cancelBtn.setManaged(false);

    dryRunCheck = new CheckBox("Dry-run");
    dryRunCheck.setStyle("-fx-text-fill: #bbbbbb; -fx-font-size: 11px;");
    dryRunCheck.setTooltip(new javafx.scene.control.Tooltip("Hiçbir şey yapmadan akışı logla (OTP diyaloğu yine açılır)"));

    editBtn = styled(new Button("✎  Düzenle"), BTN_GREY, BTN_GREY_HOVER);
    editBtn.setOnAction(e -> startEdit());
    editBtn.setDisable(true);

    deleteBtn = styled(new Button("🗑  Sil"), BTN_GREY, BTN_GREY_HOVER);
    deleteBtn.setOnAction(e -> deleteSelected());
    deleteBtn.setDisable(true);

    formToggleBtn = new Button("▶  Yeni Site");
    formToggleBtn.setStyle("-fx-text-fill: #e0e0e0; -fx-font-size: 11px; -fx-padding: 4 12 4 12;");
    formToggleBtn.setOnAction(e -> {
      if (formPanel.isVisible()) {
        hideForm();
      } else {
        editing = null;
        clearForm();
        showForm();
      }
    });

    table = new TableView<>(rows);
    table.setStyle("-fx-background-color: #2b2b2b; -fx-control-inner-background: #2b2b2b; -fx-table-cell-border-color: #444444;");
    setupTableColumns();
    table.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> updateButtons());
    table.setRowFactory(tv -> {
      javafx.scene.control.TableRow<VpnSiteRow> row = new javafx.scene.control.TableRow<>();
      row.setOnMouseClicked(ev -> {
        if (ev.getClickCount() == 2 && !row.isEmpty()) {
          table.getSelectionModel().select(row.getItem());
          connectSelected();
        }
      });
      return row;
    });

    logArea = new TextArea();
    logArea.setEditable(false);
    logArea.setWrapText(true);
    logArea.setStyle("-fx-control-inner-background: #0c0c0c; -fx-text-fill: #cccccc; -fx-font-family: 'Consolas'; -fx-font-size: 12px; -fx-highlight-fill: #264f78;");

    buildForm();
  }

  private void buildForm() {
    nameField = new TextField();
    nameField.setPromptText("Site adı (ör. Adana)");
    nameField.setStyle(FIELD_STYLE);

    clientCombo = new ComboBox<>(FXCollections.observableArrayList(VpnClient.values()));
    clientCombo.setValue(VpnClient.FORTI);
    clientCombo.setStyle("-fx-font-size: 11px;");
    clientCombo.valueProperty().addListener((obs, o, n) -> updateTargetLabel());

    targetLabel = new Label("Tünel adı:");
    targetLabel.setStyle(LABEL_STYLE);
    targetField = new TextField();
    targetField.setStyle(FIELD_STYLE);
    updateTargetLabel();

    userField = new TextField();
    userField.setPromptText("Kullanıcı adı");
    userField.setStyle(FIELD_STYLE);

    passwordField = new PasswordField();
    passwordField.setPromptText("Şifre");
    passwordField.setStyle(FIELD_STYLE);
    passwordField.setMaxWidth(Double.MAX_VALUE);
    passwordVisible = new TextField();
    passwordVisible.setPromptText("Şifre");
    passwordVisible.setStyle(FIELD_STYLE);
    passwordVisible.setMaxWidth(Double.MAX_VALUE);
    passwordVisible.setVisible(false);
    passwordVisible.setManaged(false);
    passwordField.textProperty().addListener((obs, o, n) -> {
      if (!passwordVisible.isFocused()) {
        passwordVisible.setText(n);
      }
    });
    passwordVisible.textProperty().addListener((obs, o, n) -> {
      if (!passwordField.isFocused()) {
        passwordField.setText(n);
      }
    });
    Button showPasswordButton = new Button("👁");
    showPasswordButton.setStyle("-fx-background-color: transparent; -fx-text-fill: #aaaaaa; -fx-font-size: 14px; -fx-padding: 2 6 2 6; -fx-cursor: hand;");
    showPasswordButton.setOnMousePressed(e -> {
      passwordVisible.setText(passwordField.getText());
      passwordField.setVisible(false);
      passwordField.setManaged(false);
      passwordVisible.setVisible(true);
      passwordVisible.setManaged(true);
    });
    showPasswordButton.setOnMouseReleased(e -> {
      passwordField.setText(passwordVisible.getText());
      passwordVisible.setVisible(false);
      passwordVisible.setManaged(false);
      passwordField.setVisible(true);
      passwordField.setManaged(true);
    });
    StackPane passwordStack = new StackPane(passwordField, passwordVisible);
    HBox.setHgrow(passwordStack, Priority.ALWAYS);
    HBox passwordBox = new HBox(4, passwordStack, showPasswordButton);
    passwordBox.setAlignment(Pos.CENTER_LEFT);
    passwordBox.setMaxWidth(Double.MAX_VALUE);

    checkHostField = new TextField();
    checkHostField.setPromptText("Opsiyonel: bağlıyken erişilebilen host (ör. 10.10.1.5 veya 10.10.1.5:8080)");
    checkHostField.setStyle(FIELD_STYLE);

    noteField = new TextField();
    noteField.setPromptText("Not");
    noteField.setStyle(FIELD_STYLE);

    formSaveBtn = styled(new Button("✚  Ekle"), BTN_GREEN, BTN_GREEN_HOVER);
    formSaveBtn.setOnAction(e -> saveForm());
    Button formCancelBtn = styled(new Button("Vazgeç"), BTN_GREY, BTN_GREY_HOVER);
    formCancelBtn.setOnAction(e -> hideForm());
    HBox formButtons = new HBox(8, formSaveBtn, formCancelBtn);
    formButtons.setAlignment(Pos.CENTER_LEFT);

    GridPane grid = new GridPane();
    grid.setHgap(10);
    grid.setVgap(8);
    grid.setPadding(new Insets(8));
    ColumnConstraints c0 = new ColumnConstraints();
    c0.setMinWidth(110);
    c0.setPrefWidth(110);
    ColumnConstraints c1 = new ColumnConstraints();
    c1.setHgrow(Priority.ALWAYS);
    grid.getColumnConstraints().addAll(c0, c1);

    int r = 0;
    grid.add(formLabel("Site adı:"), 0, r);
    grid.add(nameField, 1, r++);
    grid.add(formLabel("İstemci:"), 0, r);
    grid.add(clientCombo, 1, r++);
    grid.add(targetLabel, 0, r);
    grid.add(targetField, 1, r++);
    grid.add(formLabel("Kullanıcı:"), 0, r);
    grid.add(userField, 1, r++);
    grid.add(formLabel("Şifre:"), 0, r);
    grid.add(passwordBox, 1, r++);
    grid.add(formLabel("Kontrol host:"), 0, r);
    grid.add(checkHostField, 1, r++);
    grid.add(formLabel("Not:"), 0, r);
    grid.add(noteField, 1, r++);
    grid.add(formButtons, 1, r);

    formPanel = new VBox(grid);
    formPanel.setStyle(PANEL_STYLE);
    formPanel.setVisible(false);
    formPanel.setManaged(false);
  }

  private Pane buildLayout() {
    Region spacer = new Region();
    HBox.setHgrow(spacer, Priority.ALWAYS);
    HBox topBar = new HBox(8, statusLabel, spacer, dryRunCheck, refreshBtn, connectBtn, disconnectBtn, cancelBtn);
    topBar.setAlignment(Pos.CENTER_LEFT);
    topBar.setPadding(new Insets(4, 0, 4, 0));

    HBox crudBar = new HBox(6, formToggleBtn, editBtn, deleteBtn);
    crudBar.setAlignment(Pos.CENTER_LEFT);

    Label sitesLabel = new Label("Sahalar");
    sitesLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: #bbbbbb;");
    VBox tableBox = new VBox(5, sitesLabel, table);
    tableBox.setStyle(PANEL_STYLE);
    tableBox.setPadding(new Insets(8));
    VBox.setVgrow(table, Priority.ALWAYS);

    VBox top = new VBox(8, topBar, crudBar, formPanel, tableBox);
    VBox.setVgrow(tableBox, Priority.ALWAYS);

    Label logLabel = new Label("Log");
    logLabel.setStyle("-fx-font-weight: bold; -fx-font-size: 12px; -fx-text-fill: #bbbbbb;");
    Button clearLogBtn = styled(new Button("🧹  Temizle"), BTN_GREY, BTN_GREY_HOVER);
    clearLogBtn.setOnAction(e -> logArea.clear());
    Region logSpacer = new Region();
    HBox.setHgrow(logSpacer, Priority.ALWAYS);
    HBox logBar = new HBox(8, logLabel, logSpacer, clearLogBtn);
    logBar.setAlignment(Pos.CENTER_LEFT);
    VBox bottom = new VBox(5, logBar, logArea);
    VBox.setVgrow(logArea, Priority.ALWAYS);

    SplitPane split = new SplitPane(top, bottom);
    split.setOrientation(Orientation.VERTICAL);
    split.setDividerPositions(0.62);

    BorderPane root = new BorderPane(split);
    root.setPadding(new Insets(10));
    return root;
  }

  private void setupTableColumns() {
    TableColumn<VpnSiteRow, String> nameCol = new TableColumn<>("Site");
    nameCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getName()));
    nameCol.setPrefWidth(130);
    nameCol.setStyle("-fx-font-weight: bold; -fx-font-size: 12px;");

    TableColumn<VpnSiteRow, String> clientCol = new TableColumn<>("İstemci");
    clientCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getClientLabel()));
    clientCol.setPrefWidth(110);

    TableColumn<VpnSiteRow, String> targetCol = new TableColumn<>("Tünel / Portal");
    targetCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getTarget()));
    targetCol.setStyle("-fx-font-family: 'Consolas'; -fx-font-size: 12px;");
    targetCol.setPrefWidth(260);
    targetCol.setCellFactory(col -> createCopyCell(VpnSiteRow::getTarget, "Tünel/Portal", false));

    TableColumn<VpnSiteRow, String> userCol = new TableColumn<>("Kullanıcı");
    userCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getUsername()));
    userCol.setStyle("-fx-font-family: 'Consolas'; -fx-font-size: 12px;");
    userCol.setPrefWidth(150);
    userCol.setCellFactory(col -> createCopyCell(VpnSiteRow::getUsername, "Kullanıcı", false));

    TableColumn<VpnSiteRow, String> passCol = new TableColumn<>("Şifre");
    passCol.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().getPassword()));
    passCol.setPrefWidth(120);
    passCol.setCellFactory(col -> createCopyCell(VpnSiteRow::getPassword, "Şifre", true));

    TableColumn<VpnSiteRow, String> statusCol = new TableColumn<>("Durum");
    statusCol.setCellValueFactory(cd -> cd.getValue().statusProperty());
    statusCol.setPrefWidth(200);
    statusCol.setCellFactory(col -> new TableCell<>() {
      @Override
      protected void updateItem(String item, boolean empty) {
        super.updateItem(item, empty);
        if (empty || item == null) {
          setText(null);
          setStyle("");
          return;
        }
        setText(item);
        String color;
        if (item.startsWith("●")) {
          color = "#2ecc71";
        } else if (item.startsWith("✖")) {
          color = "#e74c3c";
        } else if (item.startsWith("⟳")) {
          color = "#f1c40f";
        } else {
          color = "#888888";
        }
        setStyle("-fx-text-fill: " + color + "; -fx-font-weight: bold;");
      }
    });

    table.getColumns().addAll(List.of(nameCol, clientCol, targetCol, userCol, passCol, statusCol));
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
  }

  private TableCell<VpnSiteRow, String> createCopyCell(Function<VpnSiteRow, String> textProvider, String fieldName, boolean masked) {
    return new TableCell<>() {
      private final String copyBtnBase = "-fx-background-color: #4b6eaf; -fx-text-fill: white; -fx-font-size: 11px; -fx-padding: 2 6 2 6; -fx-cursor: hand; -fx-background-radius: 4;";
      private final String copyBtnHover = "-fx-background-color: #6a8fd8; -fx-text-fill: white; -fx-font-size: 11px; -fx-padding: 2 6 2 6; -fx-cursor: hand; -fx-background-radius: 4;";
      private final Label valueLabel = new Label();
      private final Button copyBtn = new Button("📋");
      private final Region spacer = new Region();
      private final HBox box = new HBox(6, valueLabel, spacer, copyBtn);

      {
        HBox.setHgrow(spacer, Priority.ALWAYS);
        valueLabel.setStyle("-fx-text-fill: #e0e0e0; -fx-font-size: 12px;");
        copyBtn.setStyle(copyBtnBase);
        copyBtn.setOnMouseEntered(e -> copyBtn.setStyle(copyBtnHover));
        copyBtn.setOnMouseExited(e -> copyBtn.setStyle(copyBtnBase));
        box.setAlignment(Pos.CENTER_LEFT);
        box.setMaxWidth(Double.MAX_VALUE);
        copyBtn.setOnAction(e -> {
          VpnSiteRow item = getCurrentRowItem();
          if (item != null) {
            copyToClipboard(textProvider.apply(item), fieldName);
          }
        });
      }

      @Override
      protected void updateItem(String item, boolean empty) {
        super.updateItem(item, empty);
        if (empty) {
          setGraphic(null);
        } else {
          String v = item == null ? "" : item;
          valueLabel.setText(masked ? (v.isEmpty() ? "(boş)" : "******") : v);
          setGraphic(box);
        }
      }

      private VpnSiteRow getCurrentRowItem() {
        int idx = getIndex();
        if (idx < 0 || getTableView() == null || idx >= getTableView().getItems().size()) {
          return null;
        }
        return getTableView().getItems().get(idx);
      }
    };
  }

  // ---------------------------------------------------------------------------
  // Veri
  // ---------------------------------------------------------------------------

  private void loadSites() {
    try {
      data = store.load();
    } catch (IOException e) {
      data = new VpnSiteStore.Data();
      showError("vpn-sites.json okunamadı: " + e.getMessage());
    }
    rows.clear();
    for (VpnSiteDTO s : data.getSites()) {
      rows.add(new VpnSiteRow(s));
    }
    updateButtons();
  }

  /** Orkestratörün dosyaya yazdığı son bağlanan sahayı ekrandaki kopyaya taşır. */
  private String syncLastConnected() {
    String last = store.loadOrEmpty().getLastConnectedSite();
    data.setLastConnectedSite(last);
    return last;
  }

  private void persist() {
    syncLastConnected(); // dosyadaki güncel değeri ezmemek için
    try {
      store.save(data);
    } catch (IOException e) {
      showError("vpn-sites.json yazılamadı: " + e.getMessage());
    }
  }

  private void saveForm() {
    String name = text(nameField);
    VpnClient client = clientCombo.getValue();
    String target = text(targetField);
    if (name.isEmpty() || client == null || target.isEmpty()) {
      showError("Site adı, istemci ve tünel/portal zorunludur.");
      return;
    }
    for (VpnSiteDTO s : data.getSites()) {
      if (s != editing && name.equalsIgnoreCase(s.getName())) {
        showError("Bu adda bir site zaten var: " + name);
        return;
      }
    }
    // İstemci/hedef uyuşmazlığı: FortiClient tünel adı bir sunucu adresine benziyorsa büyük ihtimalle GlobalProtect kastedilmiştir.
    boolean looksLikeHost = target.matches("^[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(:\\d+)?$") || target.matches("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?$");
    if (client == VpnClient.FORTI && looksLikeHost) {
      if (!confirm("\"" + target + "\" bir sunucu adresine benziyor ama istemci FortiClient seçili.\n"
          + "FortiClient için tünel adı girilir (ör. \"Adana\"), portal adresi GlobalProtect içindir.\n\nYine de FortiClient olarak kaydedilsin mi?")) {
        return;
      }
    }
    if (client == VpnClient.GLOBALPROTECT && !looksLikeHost) {
      if (!confirm("\"" + target + "\" bir portal adresine benzemiyor (ör. vpn.ornek.com).\n\nYine de GlobalProtect olarak kaydedilsin mi?")) {
        return;
      }
    }
    VpnSiteDTO dto = editing != null ? editing : new VpnSiteDTO();
    dto.setName(name);
    dto.setClient(client);
    dto.setTarget(target);
    dto.setUsername(text(userField));
    dto.setPassword(passwordField.getText() == null ? "" : passwordField.getText());
    dto.setCheckHost(text(checkHostField).isEmpty() ? null : text(checkHostField));
    dto.setNote(text(noteField).isEmpty() ? null : text(noteField));
    if (editing == null) {
      int maxOrder = 0;
      for (VpnSiteDTO s : data.getSites()) {
        if (s.getOrder() != null) {
          maxOrder = Math.max(maxOrder, s.getOrder());
        }
      }
      dto.setOrder(maxOrder + 1);
      data.getSites().add(dto);
      rows.add(new VpnSiteRow(dto));
      showToast("✔  " + name + " eklendi");
    } else {
      table.refresh();
      showToast("✔  " + name + " güncellendi");
    }
    persist();
    hideForm();
  }

  private void startEdit() {
    VpnSiteRow row = table.getSelectionModel().getSelectedItem();
    if (row == null) {
      return;
    }
    editing = row.getSite();
    nameField.setText(nz(editing.getName()));
    clientCombo.setValue(editing.getClient() == null ? VpnClient.FORTI : editing.getClient());
    targetField.setText(nz(editing.getTarget()));
    userField.setText(nz(editing.getUsername()));
    passwordField.setText(nz(editing.getPassword()));
    checkHostField.setText(nz(editing.getCheckHost()));
    noteField.setText(nz(editing.getNote()));
    showForm();
  }

  private void deleteSelected() {
    VpnSiteRow row = table.getSelectionModel().getSelectedItem();
    if (row == null) {
      return;
    }
    if (!confirm("\"" + row.getName() + "\" silinsin mi?")) {
      return;
    }
    data.getSites().remove(row.getSite());
    rows.remove(row);
    persist();
    showToast("✔  " + row.getName() + " silindi");
  }

  private void showForm() {
    formSaveBtn.setText(editing == null ? "✚  Ekle" : "💾  Kaydet");
    formToggleBtn.setText("▼  Yeni Site");
    formPanel.setVisible(true);
    formPanel.setManaged(true);
    nameField.requestFocus();
  }

  private void hideForm() {
    editing = null;
    clearForm();
    formToggleBtn.setText("▶  Yeni Site");
    formPanel.setVisible(false);
    formPanel.setManaged(false);
  }

  private void clearForm() {
    nameField.clear();
    clientCombo.setValue(VpnClient.FORTI);
    targetField.clear();
    userField.clear();
    passwordField.clear();
    passwordVisible.clear();
    checkHostField.clear();
    noteField.clear();
  }

  private void updateTargetLabel() {
    boolean gp = clientCombo.getValue() == VpnClient.GLOBALPROTECT;
    targetLabel.setText(gp ? "Portal:" : "Tünel adı:");
    targetField.setPromptText(gp ? "vpn.ornek.com" : "FortiClient'taki tünel adı (birebir)");
  }

  // ---------------------------------------------------------------------------
  // Bağlan / Kes / Durum
  // ---------------------------------------------------------------------------

  private void connectSelected() {
    VpnSiteRow row = table.getSelectionModel().getSelectedItem();
    if (row == null) {
      return;
    }
    VpnSiteDTO site = row.getSite();
    if (manager.isBusy()) {
      showToast("⚠  Bir işlem sürüyor");
      return;
    }
    if (nz(site.getUsername()).isBlank() || nz(site.getPassword()).isBlank()) {
      showError(site.getName() + " için kullanıcı adı/şifre girilmemiş. Düzenle ile ekleyin.");
      return;
    }
    boolean dry = dryRunCheck.isSelected();
    appendLog("══════ " + site.getName() + " → " + site.getClient().getLabel() + (dry ? " [dry-run]" : "") + " ══════");
    if (!dry) {
      appendLog("Lütfen işlem bitene kadar klavye/fareye dokunmayın.");
    }
    setBusyUi(true);
    row.setStatus("⟳ Başlıyor…");
    boolean started = manager.switchTo(site, dry, fxListener(row));
    if (!started) {
      setBusyUi(false);
      showToast("⚠  Bir işlem sürüyor");
    }
  }

  private void disconnectCurrent() {
    if (manager.isBusy()) {
      showToast("⚠  Bir işlem sürüyor");
      return;
    }
    boolean dry = dryRunCheck.isSelected();
    appendLog("══════ Bağlantıyı kes" + (dry ? " [dry-run]" : "") + " ══════");
    setBusyUi(true);
    boolean started = manager.disconnectCurrent(dry, fxListener(null));
    if (!started) {
      setBusyUi(false);
    }
  }

  private VpnManager.Listener fxListener(VpnSiteRow row) {
    return new VpnManager.Listener() {
      @Override
      public void onState(VpnManager.State state, String message) {
        Platform.runLater(() -> {
          appendLogNow("▶ " + message);
          if (row != null && !state.isTerminal()) {
            row.setStatus("⟳ " + state.getLabel());
          }
          statusLabel.setText("⟳ " + (row != null ? row.getName() + ": " : "") + state.getLabel());
          statusLabel.setStyle("-fx-text-fill: #f1c40f; -fx-font-size: 13px; -fx-font-weight: bold;");
        });
      }

      @Override
      public void onLog(String line) {
        appendLog(line);
      }

      @Override
      public void onFinished(VpnManager.Result result) {
        Platform.runLater(() -> {
          setBusyUi(false);
          if (row != null) {
            row.setStatus(result.success() ? VpnSiteRow.STATUS_CONNECTED : VpnSiteRow.STATUS_ERROR);
          }
          if (result.success() && result.site() != null) {
            data.setLastConnectedSite(result.site().getName());
          }
          if (result.success()) {
            showToast("✔  " + result.message());
          } else {
            showToast("✖  " + result.message());
          }
          refreshStatus(false);
        });
      }
    };
  }

  private void setBusyUi(boolean busy) {
    connectBtn.setDisable(busy || table.getSelectionModel().getSelectedItem() == null);
    disconnectBtn.setDisable(busy);
    refreshBtn.setDisable(busy);
    editBtn.setDisable(busy || table.getSelectionModel().getSelectedItem() == null);
    deleteBtn.setDisable(busy || table.getSelectionModel().getSelectedItem() == null);
    cancelBtn.setVisible(busy);
    cancelBtn.setManaged(busy);
  }

  private void updateButtons() {
    setBusyUi(manager.isBusy());
  }

  /** Adaptör durumunu arka planda sorgular ve tabloyu günceller. */
  private void refreshStatus(boolean manual) {
    if (manager.isBusy()) {
      return;
    }
    if (!probing.compareAndSet(false, true)) {
      return;
    }
    List<String> hosts = new ArrayList<>();
    for (VpnSiteDTO s : data.getSites()) {
      if (s.getCheckHost() != null && !s.getCheckHost().isBlank()) {
        hosts.add(s.getCheckHost().trim());
      }
    }
    statusExecutor.submit(() -> {
      try {
        VpnStatusProbe.VpnStatus st = probe.probe(hosts);
        Platform.runLater(() -> applyStatus(st, manual));
      } catch (Exception e) {
        Platform.runLater(() -> appendLogNow("durum sorgusu hatası: " + e));
      } finally {
        probing.set(false);
      }
    });
  }

  private void applyStatus(VpnStatusProbe.VpnStatus st, boolean manual) {
    if (manager.isBusy()) {
      return;
    }
    VpnClient up = st.upClient();
    String connectedName = null;
    boolean guessed = false;
    for (VpnSiteRow r : rows) {
      r.setStatus(VpnSiteRow.STATUS_DISCONNECTED);
    }
    if (up != null) {
      // 1) checkHost erişilebilen saha
      for (VpnSiteRow r : rows) {
        VpnSiteDTO s = r.getSite();
        if (s.getClient() == up && Boolean.TRUE.equals(st.reachable(s.getCheckHost()))) {
          r.setStatus(VpnSiteRow.STATUS_CONNECTED);
          connectedName = s.getName();
          break;
        }
      }
      // 2) istemcinin aktif tüneli/portalı (registry) sahanın hedefiyle eşleşiyorsa kesin
      String active = st.activeTarget(up);
      if (connectedName == null && active != null) {
        for (VpnSiteRow r : rows) {
          VpnSiteDTO s = r.getSite();
          if (s.getClient() == up && s.getTarget() != null && s.getTarget().trim().equalsIgnoreCase(active)) {
            r.setStatus(VpnSiteRow.STATUS_CONNECTED);
            connectedName = s.getName();
            break;
          }
        }
      }
      // 3) son bağlanan saha (tahmini) — dosyadaki güncel değer
      String last = syncLastConnected();
      if (connectedName == null && last != null) {
        for (VpnSiteRow r : rows) {
          VpnSiteDTO s = r.getSite();
          if (s.getClient() == up && last.equals(s.getName())) {
            r.setStatus(VpnSiteRow.STATUS_CONNECTED_GUESS);
            connectedName = s.getName();
            guessed = true;
            break;
          }
        }
      }
    }
    if (st.getError() != null) {
      statusLabel.setText("Durum okunamadı: " + st.getError());
      statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-size: 13px; -fx-font-weight: bold;");
    } else if (up == null) {
      statusLabel.setText("Bağlı değil");
      statusLabel.setStyle("-fx-text-fill: #bbbbbb; -fx-font-size: 13px; -fx-font-weight: bold;");
    } else if (connectedName != null) {
      statusLabel.setText("Bağlı: " + connectedName + (guessed ? " (tahmini)" : "") + "  [" + up.getLabel() + "]");
      statusLabel.setStyle("-fx-text-fill: #2ecc71; -fx-font-size: 13px; -fx-font-weight: bold;");
    } else {
      statusLabel.setText("Bağlı: " + up.getLabel() + " (saha bilinmiyor)");
      statusLabel.setStyle("-fx-text-fill: #2ecc71; -fx-font-size: 13px; -fx-font-weight: bold;");
    }
    if (manual) {
      appendLogNow("durum: " + st);
    }
  }

  // ---------------------------------------------------------------------------
  // Yardımcılar
  // ---------------------------------------------------------------------------

  private void appendLog(String line) {
    Platform.runLater(() -> appendLogNow(line));
  }

  private static final java.nio.file.Path LOG_FILE = java.nio.file.Path.of("data", "vpn.log");

  private void appendLogNow(String line) {
    String stamped = "[" + LocalTime.now().format(TS) + "] " + line;
    logArea.appendText(stamped + "\n");
    logArea.setScrollTop(Double.MAX_VALUE);
    // Uygulama kapanınca log kaybolmasın: data/vpn.log'a da yaz (sorun teşhisi için)
    try {
      java.nio.file.Files.writeString(LOG_FILE,
          java.time.LocalDate.now() + " " + stamped + System.lineSeparator(),
          java.nio.charset.StandardCharsets.UTF_8,
          java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    } catch (IOException ignored) {
    }
  }

  private Window ownerWindow() {
    return table != null && table.getScene() != null ? table.getScene().getWindow() : null;
  }

  private static Button styled(Button b, String base, String hover) {
    b.setStyle(base);
    b.setOnMouseEntered(e -> b.setStyle(hover));
    b.setOnMouseExited(e -> b.setStyle(base));
    return b;
  }

  private static Label formLabel(String text) {
    Label l = new Label(text);
    l.setStyle(LABEL_STYLE);
    return l;
  }

  private static String text(TextField f) {
    return f.getText() == null ? "" : f.getText().trim();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }

  private void copyToClipboard(String text, String fieldName) {
    if (text == null) {
      return;
    }
    Platform.runLater(() -> {
      ClipboardContent content = new ClipboardContent();
      content.putString(text);
      Clipboard.getSystemClipboard().setContent(content);
      showToast("✔  " + fieldName + " kopyalandı!");
    });
  }

  private void showToast(String message) {
    Window w = ownerWindow();
    if (!(w instanceof Stage appStage)) {
      return;
    }
    Popup popup = new Popup();
    Label label = new Label(message);
    boolean bad = message.startsWith("✖") || message.startsWith("⚠");
    label.setStyle("-fx-background-color: " + (bad ? "#c0392b" : "#27ae60") + "; -fx-text-fill: white; -fx-font-size: 13px; -fx-font-weight: bold; -fx-padding: 10 20 10 20; -fx-background-radius: 6;");
    popup.getContent().add(label);
    popup.setAutoHide(true);
    popup.show(appStage, 0, 0);
    double x = appStage.getX() + (appStage.getWidth() / 2) - (popup.getWidth() / 2);
    double y = appStage.getY() + appStage.getHeight() - 80;
    popup.setX(x);
    popup.setY(y);
    PauseTransition pause = new PauseTransition(Duration.seconds(bad ? 3 : 1.5));
    pause.setOnFinished(e -> popup.hide());
    pause.play();
  }

  private void showError(String msg) {
    ButtonType tamamType = new ButtonType("Tamam", ButtonBar.ButtonData.OK_DONE);
    Alert alert = new Alert(Alert.AlertType.ERROR, msg, tamamType);
    alert.setHeaderText(null);
    alert.setTitle("Hata");
    themeDialog(alert);
    alert.showAndWait();
  }

  private boolean confirm(String msg) {
    ButtonType evet = new ButtonType("Evet", ButtonBar.ButtonData.YES);
    ButtonType hayir = new ButtonType("Hayır", ButtonBar.ButtonData.NO);
    Alert alert = new Alert(Alert.AlertType.CONFIRMATION, msg, evet, hayir);
    alert.setHeaderText(null);
    alert.setTitle("Onay");
    themeDialog(alert);
    return alert.showAndWait().filter(bt -> bt == evet).isPresent();
  }

  private void themeDialog(Alert alert) {
    URL css = getClass().getResource("/dark-theme.css");
    if (css != null) {
      alert.getDialogPane().getStylesheets().add(css.toExternalForm());
    }
    alert.getDialogPane().setStyle(
        "-fx-base: #3c3f41; -fx-background: #2b2b2b; -fx-control-inner-background: #45494a;" +
            "-fx-text-fill: #e0e0e0; -fx-font-family: 'Segoe UI'; -fx-font-size: 11px;");
    Window w = ownerWindow();
    if (w instanceof Stage ownerStage) {
      alert.initOwner(ownerStage);
      alert.showingProperty().addListener((obs, was, is) -> {
        if (is) {
          Stage alertStage = (Stage) alert.getDialogPane().getScene().getWindow();
          alertStage.getIcons().addAll(ownerStage.getIcons());
        }
      });
    }
    URL iconUrl = getClass().getResource("/setting.png");
    if (iconUrl != null && w == null) {
      alert.showingProperty().addListener((obs, was, is) -> {
        if (is) {
          ((Stage) alert.getDialogPane().getScene().getWindow()).getIcons().add(new Image(iconUrl.toExternalForm()));
        }
      });
    }
  }

  /** Test/diagnostik için. */
  Map<VpnClient, Boolean> snapshotAdapters() {
    return probe.probe(null).getAdapterUp();
  }
}
