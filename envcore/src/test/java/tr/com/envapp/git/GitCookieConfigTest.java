package tr.com.envapp.git;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class GitCookieConfigTest {

  @Test
  void toGitPathUsesForwardSlashes() {
    String p = GitCookieConfig.toGitPath(Path.of("C:\\Users\\x\\Downloads\\cookiefile.txt"));
    assertFalse(p.contains("\\"), p);
    assertTrue(p.endsWith("Downloads/cookiefile.txt"), p);
  }

  @Test
  void classifySuccessCountsHeads() {
    GitCookieConfig.TestResult r = GitCookieConfig.classify(0, "abc\trefs/heads/master\ndef\trefs/heads/release\n");
    assertTrue(r.ok());
    assertTrue(r.message().contains("2 branch"), r.message());
  }

  @Test
  void classifyRecognisesF5Redirect() {
    String out = "fatal: unable to update url base from redirection:\n  asked for: https://stash.example.com/git/scm/x.git/info/refs\n   redirect: https://stash.example.com/my.policy\n";
    GitCookieConfig.TestResult r = GitCookieConfig.classify(128, out);
    assertFalse(r.ok());
    assertTrue(r.message().contains("my.policy"), r.message());
    assertTrue(r.detail().contains("redirect:"), r.detail());
  }

  @Test
  void classifyOtherCases() {
    assertTrue(GitCookieConfig.classify(null, "").message().contains("Zaman aşımı"));
    assertTrue(GitCookieConfig.classify(128, "fatal: Authentication failed for 'https://stash...'").message().contains("kimlik"));
    assertTrue(GitCookieConfig.classify(128, "fatal: unable to access: Could not resolve host: stash.example.com").message().contains("erişilemiyor"));
    assertTrue(GitCookieConfig.classify(1, "something else").message().contains("exit 1"));
  }
}
