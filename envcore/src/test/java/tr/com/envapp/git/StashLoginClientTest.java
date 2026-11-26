package tr.com.envapp.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StashLoginClientTest {

  /** Gerçek /my.policy sayfasının iskeleti (30.10.2026). */
  private static final String LOGON_HTML = """
      <!DOCTYPE html>
      <html lang="en">
      <head>
          <script type="text/javascript" src="/public/include/js/modern/main.js?q=1784024231"></script>
          <script type="text/javascript">
          function init(apmui) {
              var appLoader = new apmui.AppLoader();
              appLoader.configure({
              "pageType": "logon",
              "source": "/Common/modern",
              "styles": [],
              "logon": {
                  "softToken": { "fieldName": "", "state": "", "newPin": "" },
                  "form": {
                      "id": "auth_form",
                      "title": "Stash",
                      "submitCaption": "Giri\\u015f",
                      "passwordVerifyDontMatch": "Password and confirmation do not match.",
                      "fields": [
                          { "type": "text", "name": "username", "caption": "Kullan\\u0131c\\u0131 Ad\\u0131:", "value": "", "disabled": false },
                          { "type": "password", "name": "password", "caption": "\\u015eifre:", "value": "", "disabled": false },
                          { "type": "select", "name": "Domain", "caption": "\\u015eirket Se\\u00e7imi:", "value": "", "disabled": false,
                            "options": [ { "value": "SIRKET-A", "text": "SIRKET-A" }, { "value": "SIRKET-B", "text": "SIRKET-B" }, { "value": "SIRKET-C", "text": "SIRKET-C" } ] },
                          { "type": "select", "name": "passwordtype", "caption": "Tek Kullan\\u0131ml\\u0131k \\u015eifre Alma Y\\u00f6ntemi:", "value": "", "disabled": false,
                            "options": [ { "value": "SMS", "text": "SMS" }, { "value": "BIP-MESAJ", "text": "BIP-MESAJ" } ] }
                      ]
                  },
                  "errorMessage": ""
              },
              "general": {
                  "footer": { "message": "Stash" },
                  "policyTimeout": { "message": "Your session is timed out.", "newSessionMessage": "New session" },
                  "config": { "pageTitle": "", "landingUri": "/t2fa/index.html", "landingUriBase64": "" }
              }
              });
          }
          </script>
      </head>
      <body><div id="app">{ "not": "json" }</div></body>
      </html>
      """;

  private static final String OTP_HTML = """
      <script>appLoader.configure({"pageType":"logon","logon":{"form":{"fields":[
        {"type":"password","name":"password","caption":"SMS Kodu:","value":"","disabled":false}
      ]},"errorMessage":"Kod hatal\\u0131"},"general":{"policyTimeout":{"message":"Your session is timed out."}},"config":{"landingUri":"/t2fa/index.html"}});</script>
      """;

  @Test
  void parsesRealLogonPage() {
    StashLoginClient.LogonPage p = StashLoginClient.parseLogonPage(LOGON_HTML);
    assertTrue(p.isLogon());
    assertTrue(p.asksCredentials());
    assertEquals("username, password, Domain, passwordtype", p.fieldNames());
    assertEquals(List.of("SIRKET-A", "SIRKET-B", "SIRKET-C"), p.fields().get(2).options());
    assertEquals(List.of("SMS", "BIP-MESAJ"), p.fields().get(3).options());
    assertEquals("/t2fa/index.html", p.landingUri());
    assertEquals("", p.errorText());
    assertEquals("username", p.firstInput().orElseThrow().name());
  }

  @Test
  void parsesOtpPageAndErrorText() {
    StashLoginClient.LogonPage p = StashLoginClient.parseLogonPage(OTP_HTML);
    assertTrue(p.isLogon());
    assertFalse(p.asksCredentials());
    assertEquals("password", p.firstInput().orElseThrow().name());
    assertEquals("Kod hatalı", p.errorText());
  }

  @Test
  void unknownHtmlGivesNull() {
    assertNull(StashLoginClient.parseLogonPage("<html><body>hello</body></html>"));
    assertNull(StashLoginClient.parseLogonPage(null));
    assertNull(StashLoginClient.parseLogonPage("appLoader.configure({ broken"));
  }

  @Test
  void balancedBracesSkipsStrings() {
    String s = "x({\"a\":\"}{\",\"b\":{\"c\":\"\\\"}\"}}) tail";
    assertEquals("{\"a\":\"}{\",\"b\":{\"c\":\"\\\"}\"}}", StashLoginClient.balancedBraces(s, 2));
    assertNull(StashLoginClient.balancedBraces(s, 0));
  }

  @Test
  void absoluteUrl() {
    StashLoginClient c = new StashLoginClient("https://stash.example.com/t2fa/index.html");
    assertEquals("https://stash.example.com", c.baseUrl());
    assertEquals("stash.example.com", c.cookieDomain());
    assertEquals("https://stash.example.com/my.policy", c.absolute("/my.policy"));
    assertEquals("https://stash.example.com/my.policy", c.absolute("my.policy"));
    assertEquals("https://x/y", c.absolute("https://x/y"));
  }

  @Test
  void normalizeBaseAcceptsHostOnlyAndStripsPath() {
    assertEquals("https://stash.example.com", StashLoginClient.normalizeBase("stash.example.com"));
    assertEquals("https://stash.example.com", StashLoginClient.normalizeBase(" https://stash.example.com/ "));
    assertEquals("http://stash.local:7990", StashLoginClient.normalizeBase("http://stash.local:7990/projects"));
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> StashLoginClient.normalizeBase(""));
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> StashLoginClient.normalizeBase("https://"));
  }

  @Test
  void firstStepFormFillsCredentialsAndDefaults() {
    StashLoginClient.LogonPage p = StashLoginClient.parseLogonPage(LOGON_HTML);
    Map<String, String> form = CookieFileUpdater.buildForm(p, "kullanici", "s3cret");
    assertEquals(List.of("username", "password", "Domain", "passwordtype"), List.copyOf(form.keySet()));
    assertEquals("kullanici", form.get("username"));
    assertEquals("s3cret", form.get("password"));
    assertEquals("SIRKET-A", form.get("Domain"));
    assertEquals("SMS", form.get("passwordtype"));
  }
}
