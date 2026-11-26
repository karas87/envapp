package tr.com.envapp.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import tr.com.envapp.model.CredentialDTO;

class CookieFileUpdaterTest {

  @Test
  void picksByKeyThenByStashUrl() {
    CredentialDTO other = new CredentialDTO("Dev", "jenkins", "https://jenkins.example.com", "u", "p");
    CredentialDTO byUrl = new CredentialDTO("Dev", "eski-ad", "https://stash.example.com", "u", "p");
    CredentialDTO byKey = new CredentialDTO("Dev", "Stash", "https://git.example.com", "u", "p");

    assertEquals(byKey, CookieFileUpdater.pickCredential(List.of(other, byUrl, byKey), "stash").orElseThrow());
    assertEquals(byUrl, CookieFileUpdater.pickCredential(List.of(other, byUrl), "stash").orElseThrow());
    assertTrue(CookieFileUpdater.pickCredential(List.of(other), "stash").isEmpty());
  }

  @Test
  void repoPathComesFromUrl() {
    assertEquals("/git/scm/proje/repo.git", CookieFileUpdater.repoPathOf("https://stash.example.com/git/scm/proje/repo.git"));
    assertEquals("/scm/proje/repo.git", CookieFileUpdater.repoPathOf(" https://stash.example.com/scm/proje/repo.git?x=1 "));
    assertEquals("", CookieFileUpdater.repoPathOf("https://stash.example.com"));
    assertEquals("", CookieFileUpdater.repoPathOf("https://stash.example.com/projects/ABC"));
    assertEquals("", CookieFileUpdater.repoPathOf(null));
  }
}
