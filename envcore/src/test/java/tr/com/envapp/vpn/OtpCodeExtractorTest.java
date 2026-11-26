package tr.com.envapp.vpn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class OtpCodeExtractorTest {

  @Test
  void sixDigitCodeInTurkishSms() {
    Optional<String> c = OtpCodeExtractor.extract("VPN giris kodunuz: 482913. Kimseyle paylasmayiniz.");
    assertEquals(Optional.of("482913"), c);
  }

  @Test
  void prefersSixDigitsOverOtherLengths() {
    Optional<String> c = OtpCodeExtractor.extract("Ref 1234 kod 775533 sure 10 dk");
    assertEquals(Optional.of("775533"), c);
  }

  @Test
  void fourAndEightDigitCodes() {
    assertEquals(Optional.of("4821"), OtpCodeExtractor.extract("Kod: 4821"));
    assertEquals(Optional.of("48213399"), OtpCodeExtractor.extract("Token 48213399"));
  }

  @Test
  void ignoresPhoneNumbersAndDates() {
    Optional<String> c = OtpCodeExtractor.extract("+90 5321234567 numarasindan 29.10.2026 12:45 tarihinde kod 913377");
    assertEquals(Optional.of("913377"), c);
  }

  @Test
  void realPhoneLinkNotificationSenderNumberIsNotTheCode() {
    // 29.10.2026 canlı deneme: başlık gönderici numarası, kod gövdede
    String text = "+496024 Username: kullanici.adi\nToken Code: 369425 B002";
    assertEquals(Optional.of("369425"), OtpCodeExtractor.extract(text));
  }

  @Test
  void keywordWinsOverEarlierSixDigitNumber() {
    assertEquals(Optional.of("222333"), OtpCodeExtractor.extract("Ref 111222 - Dogrulama kodu: 222333"));
    assertEquals(Optional.of("4455"), OtpCodeExtractor.extract("Hesap 987654 icin PIN 4455"));
    assertEquals(Optional.of("778899"), OtpCodeExtractor.extract("Sayin 123456, giris kodunuz 778899"));
  }

  @Test
  void noDigitsGivesEmpty() {
    assertTrue(OtpCodeExtractor.extract("Merhaba, toplanti saat ucte").isEmpty());
    assertTrue(OtpCodeExtractor.extract("").isEmpty());
    assertTrue(OtpCodeExtractor.extract(null).isEmpty());
  }

  @Test
  void tooLongNumbersAreNotCodes() {
    assertTrue(OtpCodeExtractor.extract("Siparis no 1234567890123").isEmpty());
  }

  @Test
  void validCode() {
    assertTrue(OtpCodeExtractor.isValidCode("123456"));
    assertFalse(OtpCodeExtractor.isValidCode("123"));
    assertFalse(OtpCodeExtractor.isValidCode("12a456"));
    assertFalse(OtpCodeExtractor.isValidCode(null));
  }
}
