# Changelog

Tüm önemli değişiklikler bu dosyada belgelenmiştir.  
Format: [Keep a Changelog](https://keepachangelog.com/tr/1.0.0/)

---

## [3.9.0] - 26.11.2026

### Eklendi
- Kroki sekmesi: Kroki diyagram editörü (draw.io uyumlu) uygulama içinde açılır.
  - Kaydet, Aç ve Dışa aktar (PNG, SVG, .drawio) doğrudan diske çalışır; varsayılan klasör `Documents/Kroki` (kullanıcı klasöründe).
  - Açık diyagram otomatik saklanır ve uygulama yeniden açılınca geri gelir (`data/kroki-webview`).
  - `data/kroki.html` konursa paketteki sürüm yerine o kullanılır; yeni Kroki sürümü derlemeden denenebilir.
  - Sekme ilk açıldığında yüklenir; JavaScript hataları `data/kroki.log` dosyasına yazılır.
  - Klavye kısayolları (Ctrl+Z/Y/A/D/S/O, Delete, ok tuşları, zoom) çalışır: JavaFX WebKit tuş olaylarında
    boş gelen `key`/`code` alanları `keyCode`'dan doldurulur.

## [3.8.0] - 30.10.2026

### Eklendi
- Git
  - "Cookie File Update" butonu: Stash (F5) oturum cookie'si tek tıkla yenilenir.
    Credentials sekmesindeki Dev ortamının `stash` kaydıyla (yoksa URL'sinde "stash" geçen ilk kayıt; URL = Stash adresi,
    kullanıcı adı, şifre) arka planda giriş yapılır,
    SMS kodu Phone Link bildiriminden otomatik yakalanır (gelmezse elle giriş diyaloğu),
    oluşan `MRHSession`/`LastMRH_Session` çerezleri git'in `http.cookiefile` dosyasına yazılır
    (ayar yoksa `data/cookiefile.txt` yazılıp git config'e set edilir). Kaydın URL'si bir repo adresiyse
    (`.../git/scm/proje/repo.git`) sonuç `git ls-remote` ile doğrulanır.
  - Git sekmesi toast'ları ✖/⚠ ile başlayınca kırmızı gösterilir.

### Düzeltildi
- VPN
  - FortiClient: tıklama ve yazmadan önce pencerenin odakta olduğu doğrulanır; odak alınamazsa `FOCUS_LOST` hatası verilir ve hiçbir şey yazılmaz.
  - FortiClient: SMS kodu Enter'dan önce Token alanında kontrol edilir; alan boşsa yeniden yazılır, yine boşsa `OTP_NOT_TYPED` hatası verilir.

## [3.7.0] - 29.10.2026

### Eklendi
- VPN
  - VPN sekmesi eklendi: sahalar (FortiClient tüneli veya GlobalProtect portalı), kullanıcı adı/şifre `data/vpn-sites.json` içinde tutulur.
  - Tek tıkla saha geçişi: mevcut VPN kesilir, hedef istemci açılır, kimlik bilgileri girilir, SMS kodu alınır, bağlantı doğrulanır.
  - SMS kodu Phone Link (Telefon Bağlantısı) bildirimlerinden otomatik yakalanır; gelmezse elle giriş diyaloğu.
  - Bağlantı durumu VPN sanal adaptörlerinden (`Get-NetAdapter`) 15 sn'de bir okunur; isteğe bağlı kontrol host'u ile hangi sahanın bağlı olduğu kesinleştirilir.
  - Dry-run modu: hiçbir şey yapmadan akış loglanır.
  - İstemciler `resources/vpn/*.ps1` PowerShell betikleriyle sürülür (GlobalProtect: Win32 kontrolleri, FortiClient: klavye/fare otomasyonu).
  - Faz 0 keşif betikleri: `resources/vpn/spike/uia-dump.ps1`, `otp-capture-test.ps1`.
- `data/` klasörü `.gitignore`'a alındı.
- VPN sahaları kodda tutulmaz; `data/vpn-sites.json` yoksa boş liste ile başlanır, sahalar sekmeden eklenir.

## [3.6.0] - 17.08.2026

### [Eklendi]
- Tekil Çalışma Mantığı (Single Instance)
  - Uygulamanın aynı anda yalnızca tek bir instance'ının çalışmasını sağlayan singleton mekanizması eklendi.

## [3.0.0] - 09.08.2026

### Eklendi
- Credentials
  - Ortam ekleme/yükleme getirildi.
  - Credential eklerken password göster/gizle butonu eklendi.
- Search
  - Arama için paralel dosya okuma optimizasyonları yapıldı.
  - Arama sonuçlarında test class'larının gösterilmesi sağlandı.
  - Arama sonuçlarının grid üzerinde gösterilmesi sağlandı.
  - Arama sonuçlarının içinde client-side search desteği getirildi.
  - Arama sonuçlarına özet pop-up'ı eklendi.
  - Arama sonuçlarındaki kolonların yanına kopyalama butonu eklendi.
  - Arama sonuçlarındaki Test dosyalarının yeşil renkte gösterilmesi sağlandı.
  - Aramaya index desteği getirildi.
  - Arama için indexleme kullanılacaksa index yenile ve sil butonları ile index güncellenmesi sağlandı.
- Token
  - Token sekmesi tasarlandı ve JWT token oluşturma desteği getirildi.
  - Token ortamlarının credential ortamlarıyla aynı şekilde yönetilmesi sağlandı.
  - Yenile butonu ile ortamların yenilenmesi sağlandı.
  - Ortamlara bağlı uygun URL'lerin credentials'tan alınarak gösterilmesi sağlandı.
  - Organizasyon bilgisinin seçilen ortama ve kulancıya göre gösterilmesi sağlandı.
  - Token alındığında (ortam - kullanıcı - organizasyon - token alma tarihi) bilgisinin cookie label'ının yanında gösterilmesi sağlandı.
- Terminal
  - Terminal sekmesi tasarlandı ve gömülü terminal desteği getirildi.
  - Shell seçimi(cmd/powershell) sağlandı.
  - Shell, Path ve Java versiyonu seçimi sağlandı.
  - Seçilen kombinasyonların kaydedilmesi ve sonraki açılışlarda gelmesi sağlandı.
  - Terminal'i çalıştırabilmek için uygun java sürümlerinin listelenmesi sağlandı.
  - Çalıştır ve Durdur butonları ile Webterminal'in başlatılması ve durdurulması sağlandı.
  - Temizle butonu ile logların temizlenmesi sağlandı.
  - Bat dosyasının çalıştırılması ve logların gösterilmesi sağlandı.
- Git
  - Git sekmesi tasarlandı ve workspace klasörü seçme desteği getirildi.
  - Seçilen klasördeki tüm Git projeleri otomatik olarak taranarak listelendi.
  - Her proje için aktif branch adı ve versiyon bilgisi gösterildi.
  - Seçilen projelerde Fetch, Pull ve Checkout işlemlerinin çalıştırılması sağlandı.
  - Branch veya tag girişiyle Checkout işlemi sağlandı.
  - Tek tıkla `release` branch'ine geçiş (Checkout Release) butonu eklendi.
  - Checkout Release & Pull birleşik işlem butonu eklendi.
  - JAVA projeler için Maven build komutları eklendi: Clean Install, Clean Install (Skip Tests), Clean Install (4C), Clean Install (4C, Skip Tests).
  - REACT projeler için Yarn Install komutu eklendi.
  - Seçilen projenin tipine göre build butonları dinamik olarak gösterildi/gizlendi.
  - İşlem çıktıları konsol/log alanına anlık olarak aktarıldı.
  - İşlemi Durdur butonu ile çalışan process tree'nin sonlandırılması sağlandı.
---

## [2.0.0]

### Eklendi
- Sistem tepsisi (System Tray) desteği: tek tıkla göster/gizle, çıkış menüsü
- Toast bildirimi (panoya kopyalama onayı)
- Dark tema CSS (`dark-theme.css`)
- Tablo sütunlarında satır içi düzenleme (inline edit)
- URL sütununda tıklanabilir `Hyperlink` + 📋 kopyalama butonu
- Anahtar (`key`) arama/filtreleme (`FilteredList`)
---

## [1.0.0]

### Eklendi
- Temel kimlik bilgisi yönetimi (Key, URL, Username, Password)
- Ortam bazlı JSON veri depolama (`data/<Ortam>.json`)
- JavaFX tablo görünümü ile CRUD işlemleri

---

### Teknik
- Java 21, JavaFX 21.0.6
- Jackson Databind 2.21.2
- Lombok 1.18.38
- Maven Shade Plugin ile fat JAR üretimi

