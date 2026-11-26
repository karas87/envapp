package tr.com.envapp.vpn;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SMS metninden tek kullanımlık kodu (4–8 hane) çıkarır.
 *
 * <p>Öncelik sırası:
 * <ol>
 *   <li>"kod / code / token / şifre / parola / otp / pin" gibi bir anahtar kelimeden sonra gelen ilk sayı</li>
 *   <li>6 haneli aday</li>
 *   <li>ilk aday</li>
 * </ol>
 * '+' ile başlayan gönderici/telefon numaraları ve tarih-saat parçaları aday sayılmaz.
 */
public final class OtpCodeExtractor {

  private static final Pattern CANDIDATE = Pattern.compile("(?<!\\d)(\\d{4,8})(?!\\d)");
  private static final Pattern PHONE_PREFIX = Pattern.compile("(\\+|00)\\s?\\d{0,3}[\\s-]?$");
  private static final Pattern DATE_AROUND = Pattern.compile("[./:-]$");
  /** Anahtar kelime ile sayı arasında en fazla ~25 karakter (": ", " is ", "-" gibi) olabilir. */
  private static final Pattern KEYWORD_BEFORE = Pattern.compile(
      "(?i)(kod|kodu|kodunuz|code|token|şifre|sifre|parola|otp|pin|doğrulama|dogrulama|verification|passcode)[^\\d]{0,25}$");

  private OtpCodeExtractor() {
  }

  public static Optional<String> extract(String text) {
    if (text == null || text.isBlank()) {
      return Optional.empty();
    }
    List<String> candidates = new ArrayList<>();
    List<String> keywordCandidates = new ArrayList<>();
    Matcher m = CANDIDATE.matcher(text);
    while (m.find()) {
      String before = text.substring(0, m.start());
      String after = text.substring(m.end());
      // +496024 / +90 532 ... gibi gönderici ya da telefon numarası parçaları
      if (PHONE_PREFIX.matcher(before).find()) {
        continue;
      }
      // 29.10.2026 / 12:45 gibi tarih-saat parçaları
      if (DATE_AROUND.matcher(before).find()
          || (!after.isEmpty() && "./:-".indexOf(after.charAt(0)) >= 0 && after.length() > 1 && Character.isDigit(after.charAt(1)))) {
        continue;
      }
      String code = m.group(1);
      candidates.add(code);
      if (KEYWORD_BEFORE.matcher(before).find()) {
        keywordCandidates.add(code);
      }
    }
    if (!keywordCandidates.isEmpty()) {
      for (String c : keywordCandidates) {
        if (c.length() == 6) {
          return Optional.of(c);
        }
      }
      return Optional.of(keywordCandidates.get(0));
    }
    if (candidates.isEmpty()) {
      return Optional.empty();
    }
    for (String c : candidates) {
      if (c.length() == 6) {
        return Optional.of(c);
      }
    }
    return Optional.of(candidates.get(0));
  }

  /** Elle girilen kod geçerli mi (4–8 rakam). */
  public static boolean isValidCode(String code) {
    return code != null && code.matches("\\d{4,8}");
  }
}
