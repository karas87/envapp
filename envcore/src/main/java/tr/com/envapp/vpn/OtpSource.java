package tr.com.envapp.vpn;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

/**
 * Tek kullanımlık kod kaynağı (Phone Link bildirimi, elle giriş...).
 */
public interface OtpSource {

  /**
   * Kod beklemeye başlar. Kod gelince future tamamlanır; iptal/zaman aşımında null ile tamamlanır.
   *
   * @param notBefore bu andan önce oluşmuş bildirimler yok sayılır
   */
  CompletableFuture<String> awaitOtp(Instant notBefore, Duration timeout);

  /** Beklemeyi iptal eder (süreç öldürülür / diyalog kapanır). */
  void cancel();
}
