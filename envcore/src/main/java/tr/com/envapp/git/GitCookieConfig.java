package tr.com.envapp.git;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Git'in {@code http.cookiefile} ayarı, Downloads'taki cookie dosyaları ve
 * cookie'nin Stash'te geçerli olup olmadığını {@code git ls-remote} ile sınama.
 */
public final class GitCookieConfig {

  public static final String CONFIG_KEY = "http.cookiefile";
  private static final Duration SHORT_TIMEOUT = Duration.ofSeconds(20);

  /** ls-remote sınama sonucu; {@code detail} git çıktısının son satırları. */
  public record TestResult(boolean ok, String message, String detail) {
  }

  record ProcessResult(Integer exitCode, String output) {
  }

  private GitCookieConfig() {
  }

  /** {@code git config --global --get http.cookiefile}; ayarlı değilse boş string. */
  public static String readGlobalCookieFile() throws IOException {
    ProcessResult r = run(List.of("git", "config", "--global", "--get", CONFIG_KEY), null, Map.of(), SHORT_TIMEOUT);
    if (r.exitCode() == null) {
      throw new IOException("git config zaman aşımına uğradı");
    }
    if (r.exitCode() != 0) {
      return "";
    }
    return r.output().strip();
  }

  /** {@code git config --global http.cookiefile <path>} (ileri eğik çizgili mutlak yol). */
  public static void writeGlobalCookieFile(Path path) throws IOException {
    String value = toGitPath(path);
    ProcessResult r = run(List.of("git", "config", "--global", CONFIG_KEY, value), null, Map.of(), SHORT_TIMEOUT);
    if (r.exitCode() == null || r.exitCode() != 0) {
      throw new IOException("git config yazılamadı: " + r.output().strip());
    }
  }

  public static String toGitPath(Path path) {
    return path.toAbsolutePath().normalize().toString().replace('\\', '/');
  }

  /**
   * Cookie dosyasını kullanarak {@code git ls-remote --heads <repoUrl>} çalıştırır.
   * Etkileşimli şifre sorgusu kapalıdır; cookie geçersizse Stash F5 giriş sayfasına (/my.policy) yönlendirir.
   */
  public static TestResult testAgainstStash(Path cookieFile, String repoUrl, Duration timeout) {
    List<String> cmd = List.of("git", "-c", CONFIG_KEY + "=" + toGitPath(cookieFile), "ls-remote", "--heads", repoUrl);
    Map<String, String> env = Map.of(
        "GIT_TERMINAL_PROMPT", "0",
        "GCM_INTERACTIVE", "never",
        "GIT_ASKPASS", "echo");
    ProcessResult r;
    try {
      r = run(cmd, null, env, timeout);
    } catch (IOException e) {
      return new TestResult(false, "git çalıştırılamadı: " + e.getMessage(), "");
    }
    return classify(r.exitCode(), r.output());
  }

  static TestResult classify(Integer exitCode, String output) {
    String out = output == null ? "" : output;
    String lower = out.toLowerCase(Locale.ROOT);
    if (exitCode == null) {
      return new TestResult(false, "Zaman aşımı: git ls-remote yanıt vermedi (şifre sorgusunda takılmış olabilir)", tail(out));
    }
    if (exitCode == 0) {
      long heads = out.lines().filter(l -> l.contains("refs/heads/")).count();
      return new TestResult(true, "Cookie geçerli: " + heads + " branch listelendi", "");
    }
    if (lower.contains("my.policy")) {
      return new TestResult(false, "Cookie geçersiz veya süresi dolmuş: Stash F5 giriş sayfasına (/my.policy) yönlendirdi", tail(out));
    }
    if (lower.contains("authentication failed") || lower.contains("http 401") || lower.contains("http 403")) {
      return new TestResult(false, "Cookie kabul edildi ama git kimlik bilgisi reddedildi (credential manager kaydını kontrol edin)", tail(out));
    }
    if (lower.contains("could not resolve host") || lower.contains("failed to connect") || lower.contains("connection timed out")) {
      return new TestResult(false, "Stash'e erişilemiyor (ağ/VPN?)", tail(out));
    }
    if (lower.contains("no such file") || lower.contains("cookiefile")) {
      return new TestResult(false, "Cookie dosyası okunamadı", tail(out));
    }
    return new TestResult(false, "git ls-remote başarısız (exit " + exitCode + ")", tail(out));
  }

  private static String tail(String out) {
    List<String> lines = out.lines().filter(l -> !l.isBlank()).toList();
    int from = Math.max(0, lines.size() - 6);
    return String.join("\n", lines.subList(from, lines.size()));
  }

  static ProcessResult run(List<String> cmd, Path dir, Map<String, String> env, Duration timeout) throws IOException {
    ProcessBuilder pb = new ProcessBuilder(cmd);
    if (dir != null) {
      pb.directory(dir.toFile());
    }
    pb.environment().putAll(env);
    pb.redirectErrorStream(true);
    Process p = pb.start();
    StringBuilder sb = new StringBuilder();
    Thread reader = Thread.startVirtualThread(() -> {
      try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), Charset.defaultCharset()))) {
        String line;
        while ((line = br.readLine()) != null) {
          synchronized (sb) {
            sb.append(line).append('\n');
          }
        }
      } catch (IOException ignored) {
      }
    });
    try {
      boolean done = p.waitFor(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
      if (!done) {
        p.destroyForcibly();
        p.descendants().forEach(h -> {
          try {
            h.destroyForcibly();
          } catch (Exception ignored) {
          }
        });
        reader.join(2000);
        synchronized (sb) {
          return new ProcessResult(null, sb.toString());
        }
      }
      reader.join(5000);
      synchronized (sb) {
        return new ProcessResult(p.exitValue(), sb.toString());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      p.destroyForcibly();
      throw new IOException("kesildi", e);
    }
  }

}
