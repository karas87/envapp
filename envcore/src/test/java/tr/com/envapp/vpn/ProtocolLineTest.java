package tr.com.envapp.vpn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ProtocolLineTest {

  @Test
  void parsesEachType() {
    ProtocolLine l = ProtocolLine.parse("LOG portal secildi");
    assertEquals(ProtocolLine.Type.LOG, l.type());
    assertEquals("portal secildi", l.text());

    l = ProtocolLine.parse("STEP WAITING_OTP");
    assertEquals(ProtocolLine.Type.STEP, l.type());
    assertEquals("WAITING_OTP", l.arg());

    l = ProtocolLine.parse("OTP_REQUIRED");
    assertEquals(ProtocolLine.Type.OTP_REQUIRED, l.type());

    l = ProtocolLine.parse("OTP Kodunuz 123456 dir");
    assertEquals(ProtocolLine.Type.OTP, l.type());
    assertEquals("Kodunuz 123456 dir", l.arg());

    l = ProtocolLine.parse("ADAPTER GP Up");
    assertEquals(ProtocolLine.Type.ADAPTER, l.type());
    assertEquals("GP", l.arg());
    assertEquals("Up", l.text());

    l = ProtocolLine.parse("TARGET FORTI Ornek Tunel Adi");
    assertEquals(ProtocolLine.Type.TARGET, l.type());
    assertEquals("FORTI", l.arg());
    assertEquals("Ornek Tunel Adi", l.text());

    l = ProtocolLine.parse("REACH 10.0.0.1:443 false");
    assertEquals(ProtocolLine.Type.REACH, l.type());
    assertEquals("10.0.0.1:443", l.arg());
    assertEquals("false", l.text());

    l = ProtocolLine.parse("OK");
    assertEquals(ProtocolLine.Type.OK, l.type());
    assertTrue(l.isTerminal());

    l = ProtocolLine.parse("ERR AUTH_FAILED sifre hatali");
    assertEquals(ProtocolLine.Type.ERR, l.type());
    assertEquals("AUTH_FAILED", l.arg());
    assertEquals("sifre hatali", l.text());
    assertTrue(l.isTerminal());
  }

  @Test
  void errWithoutCodeDefaultsToScript() {
    ProtocolLine l = ProtocolLine.parse("ERR");
    assertEquals(ProtocolLine.Type.ERR, l.type());
    assertEquals("SCRIPT", l.arg());
  }

  @Test
  void unknownAndBlankLines() {
    ProtocolLine l = ProtocolLine.parse("At line:3 char:5 some powershell noise");
    assertEquals(ProtocolLine.Type.OTHER, l.type());
    assertFalse(l.isTerminal());
    assertEquals("", ProtocolLine.parse("   ").text());
    assertEquals(ProtocolLine.Type.OTHER, ProtocolLine.parse(null).type());
  }

  @Test
  void trailingWhitespaceIsTrimmed() {
    ProtocolLine l = ProtocolLine.parse("LOG  bosluklu   \r");
    assertEquals("bosluklu", l.text());
  }
}
