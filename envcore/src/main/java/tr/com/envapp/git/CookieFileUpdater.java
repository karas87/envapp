package tr.com.envapp.git;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import tr.com.envapp.model.CredentialDTO;
import tr.com.envapp.vpn.OtpCodeExtractor;
import tr.com.envapp.vpn.OtpSource;

/**
 * Tek tık cookie güncelleme: Credentials'tan kullanıcı/şifre → F5 girişi → SMS kodu → çerezleri git'in
 * {@code http.cookiefile} dosyasına yaz → {@code git ls-remote} ile doğrula. Arka plan iş parçacığında çağrılır.
 */
public final class CookieFileUpdater {

  public static final Duration OTP_TIMEOUT = Duration.ofSeconds(120);
  public static final String PASSWORD_TYPE = "SMS";
  public static final Path FALLBACK_COOKIE_FILE = Path.of("data", "cookiefile.txt");

  public record Result(boolean ok, String message) {
  }

  /** Kod diyaloğu sağlayıcı; {@code autoCode} Phone Link'ten gelen kodla dolabilir. Kod ya da null ile tamamlanır. */
  public interface OtpPrompt {
    CompletableFuture<String> prompt(CompletableFuture<String> autoCode, Duration timeout);
  }

  private final Consumer<String> log;
  private final OtpSource phoneLink;
  private final OtpPrompt otpPrompt;
  private final Path credentialsFile;
  private final String credentialKey;
  private final ObjectMapper mapper = new ObjectMapper();

  public CookieFileUpdater(Consumer<String> log, OtpSource phoneLink, OtpPrompt otpPrompt, Path credentialsFile, String credentialKey) {
    this.log = log;
    this.phoneLink = phoneLink;
    this.otpPrompt = otpPrompt;
    this.credentialsFile = credentialsFile;
    this.credentialKey = credentialKey;
  }

  public Result run() {
    CompletableFuture<String> autoCode = null;
    try {
      // 1. Kimlik bilgisi
      Optional<CredentialDTO> cred = loadCredential();
      if (cred.isEmpty()) {
        return new Result(false, "Credentials sekmesinde Dev ortamına key=" + credentialKey
            + " ya da URL'si Stash adresi olan bir kayıt (kullanıcı adı/şifre) ekleyin");
      }
      String username = cred.get().getUsername() == null ? "" : cred.get().getUsername().strip();
      String password = cred.get().getPassword() == null ? "" : cred.get().getPassword();
      if (username.isEmpty() || password.isEmpty()) {
        return new Result(false, "key=" + credentialKey + " kaydında kullanıcı adı ya da şifre boş");
      }
      String rawUrl = cred.get().getUrl() == null ? "" : cred.get().getUrl().strip();
      if (rawUrl.isEmpty()) {
        return new Result(false, "key=" + credentialKey + " kaydının URL alanına Stash adresini yazın (ör. https://stash.example.com)");
      }
      StashLoginClient client;
      try {
        client = new StashLoginClient(rawUrl);
      } catch (IllegalArgumentException e) {
        return new Result(false, e.getMessage());
      }

      // 2. Hedef dosya
      Path target = resolveTargetFile();
      log.accept("Hedef dosya: " + target);

      // 3. SMS dinleyicisi (POST'tan önce, kod kaçmasın)
      if (phoneLink != null) {
        autoCode = phoneLink.awaitOtp(Instant.now().minusSeconds(5), OTP_TIMEOUT);
        log.accept("Phone Link SMS dinleyicisi başlatıldı");
      }

      // 4. Giriş
      log.accept("Giriş sayfası açılıyor: " + client.baseUrl() + StashLoginClient.LANDING);
      StashLoginClient.Step step = client.open();
      if (step.kind() != StashLoginClient.Kind.PAGE) {
        return fail(step.message());
      }
      StashLoginClient.LogonPage page = step.page();
      if (!page.asksCredentials()) {
        return fail("İlk sayfa kullanıcı adı/şifre istemiyor (alanlar: " + page.fieldNames() + ")");
      }
      Map<String, String> form = buildForm(page, username, password);
      log.accept("Kullanıcı adı/şifre gönderiliyor (" + username + ", Domain=" + form.getOrDefault("Domain", "-") + ", " + PASSWORD_TYPE + ")");
      step = client.submit(form);

      // 5. SMS kodu
      if (step.kind() == StashLoginClient.Kind.PAGE) {
        StashLoginClient.LogonPage next = step.page();
        if (next.asksCredentials()) {
          String err = next.errorText() == null || next.errorText().isBlank() ? "" : " — " + next.errorText();
          return fail("Kullanıcı adı/şifre reddedildi" + err);
        }
        Optional<StashLoginClient.Field> codeField = next.firstInput();
        if (codeField.isEmpty()) {
          return fail("Kod alanı bulunamadı (alanlar: " + next.fieldNames() + ")");
        }
        log.accept("SMS kodu bekleniyor (alan: " + codeField.get().name() + ")");
        String code = awaitCode(autoCode);
        if (code == null) {
          return fail("SMS kodu girilmedi (iptal / zaman aşımı)");
        }
        Map<String, String> codeForm = new LinkedHashMap<>();
        for (StashLoginClient.Field f : next.fields()) {
          if (f.name().equals(codeField.get().name())) {
            codeForm.put(f.name(), code);
          } else if (f.isSelect()) {
            codeForm.put(f.name(), !f.value().isEmpty() ? f.value() : (f.options().isEmpty() ? "" : f.options().get(0)));
          } else {
            codeForm.put(f.name(), f.value());
          }
        }
        log.accept("Kod gönderiliyor");
        step = client.submit(codeForm);
        if (step.kind() == StashLoginClient.Kind.PAGE) {
          String err = step.page().errorText() == null || step.page().errorText().isBlank() ? "" : " — " + step.page().errorText();
          return fail("Kod kabul edilmedi (yeni sayfa alanları: " + step.page().fieldNames() + ")" + err);
        }
      }
      if (step.kind() != StashLoginClient.Kind.SUCCESS) {
        return fail(step.message());
      }
      cancelListener();

      // 6. Dosyayı yaz
      Map<String, String> cookies = client.sessionCookies();
      if (!cookies.containsKey("MRHSession")) {
        return new Result(false, "Giriş başarılı görünüyor ama MRHSession çerezi yok (çerezler: " + String.join(", ", cookies.keySet()) + ")");
      }
      NetscapeCookieFile.write(target, client.cookieDomain(), cookies);
      log.accept("Cookie dosyası yazıldı: " + target + " (" + String.join(", ", cookies.keySet()) + ")");

      // 7. Doğrula (repo yolu kaydın URL alanından: https://stash.../git/scm/proje/repo.git)
      String testRepoPath = repoPathOf(rawUrl);
      if (testRepoPath.isEmpty()) {
        return new Result(true, "Cookie güncellendi (git ls-remote doğrulaması için kaydın URL alanına bir repo adresi yazın, "
            + "ör. https://stash.example.com/git/scm/proje/repo.git)");
      }
      String testRepoUrl = client.baseUrl() + testRepoPath;
      log.accept("Doğrulanıyor: git ls-remote --heads " + testRepoUrl);
      GitCookieConfig.TestResult t = GitCookieConfig.testAgainstStash(target, testRepoUrl, Duration.ofSeconds(60));
      if (t.ok()) {
        return new Result(true, "Cookie güncellendi — " + t.message());
      }
      if (!t.detail().isBlank()) {
        t.detail().lines().forEach(l -> log.accept("    " + l));
      }
      return new Result(false, "Dosya yazıldı ama doğrulama başarısız: " + t.message());
    } catch (IOException e) {
      return fail("G/Ç hatası: " + e.getMessage());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return fail("Kesildi");
    } catch (RuntimeException e) {
      return fail("Beklenmeyen hata: " + e);
    } finally {
      cancelListener();
    }
  }

  private Result fail(String msg) {
    cancelListener();
    return new Result(false, msg);
  }

  private void cancelListener() {
    if (phoneLink != null) {
      try {
        phoneLink.cancel();
      } catch (RuntimeException ignored) {
      }
    }
  }

  private String awaitCode(CompletableFuture<String> autoCode) throws InterruptedException {
    CompletableFuture<String> auto = autoCode != null ? autoCode : new CompletableFuture<>();
    CompletableFuture<String> f = otpPrompt != null ? otpPrompt.prompt(auto, OTP_TIMEOUT) : auto;
    try {
      String code = f.get(OTP_TIMEOUT.toSeconds() + 10, TimeUnit.SECONDS);
      return OtpCodeExtractor.isValidCode(code) ? code : null;
    } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException e) {
      return null;
    }
  }

  Optional<CredentialDTO> loadCredential() throws IOException {
    if (!Files.exists(credentialsFile)) {
      return Optional.empty();
    }
    List<CredentialDTO> list = mapper.readValue(credentialsFile.toFile(), new TypeReference<List<CredentialDTO>>() {
    });
    if (list == null) {
      return Optional.empty();
    }
    return pickCredential(list, credentialKey);
  }

  /** Önce key eşleşen kayıt; yoksa URL'sinde "stash" geçen ilk kayıt. */
  static Optional<CredentialDTO> pickCredential(List<CredentialDTO> list, String key) {
    Optional<CredentialDTO> byKey = list.stream()
        .filter(c -> c.getKey() != null && c.getKey().strip().equalsIgnoreCase(key)).findFirst();
    if (byKey.isPresent()) {
      return byKey;
    }
    return list.stream().filter(c -> c.getUrl() != null && c.getUrl().toLowerCase().contains("stash")).findFirst();
  }

  /** URL'deki repo yolu ({@code /git/scm/...git} ya da {@code /scm/...git}); yoksa boş. */
  static String repoPathOf(String url) {
    String u = url == null ? "" : url.strip();
    int scheme = u.indexOf("://");
    int slash = u.indexOf('/', scheme < 0 ? 0 : scheme + 3);
    if (slash < 0) {
      return "";
    }
    String path = u.substring(slash);
    int q = path.indexOf('?');
    if (q >= 0) {
      path = path.substring(0, q);
    }
    return path.contains("/scm/") && path.endsWith(".git") ? path : "";
  }

  /** git http.cookiefile; ayarlı değilse data/cookiefile.txt ayarlanır. */
  Path resolveTargetFile() throws IOException {
    String configured = GitCookieConfig.readGlobalCookieFile();
    if (!configured.isBlank()) {
      return Path.of(configured);
    }
    Path p = FALLBACK_COOKIE_FILE.toAbsolutePath();
    GitCookieConfig.writeGlobalCookieFile(p);
    log.accept("git http.cookiefile ayarlı değildi, " + GitCookieConfig.toGitPath(p) + " olarak yazıldı");
    return p;
  }

  /** İlk adım formu: username/password dolu, Domain ve passwordtype seçili, diğer alanlar sayfadaki değeriyle. */
  static Map<String, String> buildForm(StashLoginClient.LogonPage page, String username, String password) {
    Map<String, String> form = new LinkedHashMap<>();
    for (StashLoginClient.Field f : page.fields()) {
      String n = f.name();
      if (n.equalsIgnoreCase("username")) {
        form.put(n, username);
      } else if (n.equalsIgnoreCase("password")) {
        form.put(n, password);
      } else if (n.equalsIgnoreCase("Domain")) {
        form.put(n, !f.value().isEmpty() ? f.value() : (f.options().isEmpty() ? "" : f.options().get(0)));
      } else if (n.equalsIgnoreCase("passwordtype")) {
        form.put(n, f.options().contains(PASSWORD_TYPE) || f.options().isEmpty() ? PASSWORD_TYPE : f.options().get(0));
      } else if (f.isSelect()) {
        form.put(n, !f.value().isEmpty() ? f.value() : (f.options().isEmpty() ? "" : f.options().get(0)));
      } else {
        form.put(n, f.value());
      }
    }
    return form;
  }
}
