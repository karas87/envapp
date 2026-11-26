package tr.com.envapp.vpn;

/**
 * PowerShell betiklerinin stdout satır protokolü.
 *
 * <pre>
 * LOG &lt;metin&gt;          serbest ilerleme metni
 * STEP &lt;DURUM&gt;         durum makinesi geçişi
 * OTP_REQUIRED         betik stdin'den OTP bekliyor
 * OTP &lt;kod&gt;            (otp-listen) yakalanan kod
 * ADAPTER FORTI|GP Up|Down
 * REACH &lt;host&gt; true|false
 * OK                   başarı
 * ERR &lt;KOD&gt; &lt;metin&gt;    hata
 * </pre>
 */
public record ProtocolLine(Type type, String arg, String text, String raw) {

  public enum Type { LOG, STEP, OTP_REQUIRED, OTP, ADAPTER, TARGET, REACH, OK, ERR, OTHER }

  public static ProtocolLine parse(String line) {
    if (line == null) {
      return new ProtocolLine(Type.OTHER, null, "", "");
    }
    String raw = line.stripTrailing();
    String s = raw.strip();
    if (s.isEmpty()) {
      return new ProtocolLine(Type.OTHER, null, "", raw);
    }
    String head;
    String rest;
    int sp = s.indexOf(' ');
    if (sp < 0) {
      head = s;
      rest = "";
    } else {
      head = s.substring(0, sp);
      rest = s.substring(sp + 1).strip();
    }
    switch (head) {
      case "LOG":
        return new ProtocolLine(Type.LOG, null, rest, raw);
      case "STEP":
        return new ProtocolLine(Type.STEP, rest, "", raw);
      case "OTP_REQUIRED":
        return new ProtocolLine(Type.OTP_REQUIRED, null, rest, raw);
      case "OTP":
        return new ProtocolLine(Type.OTP, rest, "", raw);
      case "OK":
        return new ProtocolLine(Type.OK, null, rest, raw);
      case "ERR": {
        String[] p = splitFirst(rest);
        return new ProtocolLine(Type.ERR, p[0].isEmpty() ? "SCRIPT" : p[0], p[1], raw);
      }
      case "ADAPTER": {
        String[] p = splitFirst(rest);
        return new ProtocolLine(Type.ADAPTER, p[0], p[1], raw);
      }
      case "REACH": {
        String[] p = splitFirst(rest);
        return new ProtocolLine(Type.REACH, p[0], p[1], raw);
      }
      case "TARGET": {
        String[] p = splitFirst(rest);
        return new ProtocolLine(Type.TARGET, p[0], p[1], raw);
      }
      default:
        return new ProtocolLine(Type.OTHER, null, s, raw);
    }
  }

  private static String[] splitFirst(String s) {
    int sp = s.indexOf(' ');
    if (sp < 0) {
      return new String[] {s, ""};
    }
    return new String[] {s.substring(0, sp), s.substring(sp + 1).strip()};
  }

  public boolean isTerminal() {
    return type == Type.OK || type == Type.ERR;
  }
}
