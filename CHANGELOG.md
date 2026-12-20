# Changelog

## v3.3.4 (versionCode 40)
- **Duvar kağıdı yolu hatası düzeltildi:** yerleşik fotoğraflar `css/wall/…` yoluna çözülüyordu (masaüstü siyah kalıyordu); artık `document.baseURI` ile mutlak URL.
- **Terminal yeniden yazıldı:** Windows biçiminde `dir`, `cd` (yol/`..`/`\`), `md/rd`, `del/rm`, `copy`, `move`, `ren`, `type`, `tree`, `echo metin > dosya` (`>>` ekleme), `open/start` (uygulama veya dosya), `tasklist`, `taskkill /im`, `hostname`, `time`, `exit`; ↑/↓ geçmiş, Tab tamamlama, Ctrl+L.
- **Hesap Makinesi:** Bilimsel mod (sin/cos/tan, ters trig., ln/log, √, xʸ, x², n!, π, e, |x|, 1/x), Derece/Radyan, hesap geçmişi, klavye kısayolları, otomatik parantez kapama.
- **Fotoğraflar:** Uygulama doğrudan açılınca yerleşik galeri (önizleme şeridi, yakınlaştır/döndür, slayt gösterisi, "Arka plan yap").
- **Microsoft Edge (web sürümü):** Adres çubuğu, geri/ileri/yenile, sekmeler, yer imi ve geçmiş artık pencere içindeki `iframe` ile çalışır (çerçeveyi engelleyen siteler için "Yeni sekmede aç").
- **WhatsApp:** Başlat'ta sabitli web uygulaması sarmalayıcısı (Android'de Edge penceresinde, web'de iframe/yeni sekme).
- **Pencere boyutlandırma:** 8 kenar/köşe tutamacı, fare ve dokunmatik (CSS `resize` dokunmatikte çalışmıyordu); eski köşe tutamacı kaldırıldı.
- **Odak halkası:** Pencere açılırken otomatik odaklanan öğede beyaz halka görünmez; klavyeyle gezince görünür.

## v3.3.2 (versionCode 38)
- **Selawik yazı tipi** (Segoe UI ile metrik uyumlu, OFL) pakete eklendi: `assets/fonts/`, `@font-face` ağırlıkları 300/400/600/700.
- **Fluent System Icons** (MIT): 67 simge anahtarı Fluent 24px "regular" dolgulu simgelerle değiştirildi (`FL` tablosu, `ico()`).
- **Pencerede açma:** İlk açılışta root pencere kipi (`rootEnable`) sessizce bir kez denenir; başarılıysa her uygulama sanal ekranda pencere içinde açılır, değilse serbest biçimli/bölünmüş pencere yedeği çalışır.
- **Geliştirici seçenekleri varsayılan açık** (`S.dev=1`); Hakkında > derleme satırına 7 dokunuşla kapatılabilir.

## v3.3.1 (versionCode 37)
- **Windows kimliği (gizlilik) yaması:** Kullanıcıya görünen tüm "NovaDesk/Android/Termux/LSPosed/APatch" ifadeleri Windows 11 karşılıklarıyla değiştirildi.
  - Terminal `cmd` görünümüne geçti (`C:\\Users\\ad>`, `ver`, `systeminfo`, `whoami`, Türkçe "tanınmıyor" hatası).
  - Ayarlar > Hakkında: `DESKTOP-XXXXXXX`, Windows 11 Pro 23H2 (22631.4602), cihaz/ürün kimliği; Güncelleştirme geçmişi Windows tarzı.
  - Root/LSPosed/Shizuku kartları ve satırları **geliştirici kipine** alındı: Hakkında > "İşletim sistemi derlemesi" satırına 7 kez dokun.
  - Tepsiye TUR/TRQ dil göstergesi; görev çubuğundaki "Widget" yazısı kaldırıldı; açılış bildirimi kaldırıldı.
  - Android tarafı: uygulama/erişilebilirlik/bildirim hizmeti etiketleri, ön plan hizmeti bildirimi, ekran görüntüsü dosya adı ("Ekran görüntüsü yyyy-MM-dd HHmmss.png") ve varsayılan hotspot adı (`DESKTOP-XXXXXXX`).

## v2.1.0 (versionCode 26)
- **Android Sistem Çubuklarını Devralma (`Bridge.setImmersiveBar`):** `Ayarlar → Kişiselleştirme → Görev çubuğu` altında APatch root ile `Kapalı / Alt çubuk / Üst çubuk / Tam ekran` seçimi.
- **Windows 11 UAC APK Kurulumu (`Bridge.installApkRoot`):** Dosya Gezgini'nden `.apk` açıldığında Windows 11 UAC onay penceresi (**Sessiz kur (Root)**, **Android ile kur**, **İptal**).
- **Dahili ZIP Arşiv Görüntüleyici (`APPS.zip` / `zipList` / `zipExtract`):** `.zip` dosyalarını doğrudan NovaDesk içinde listeler ve Zip Slip korumasıyla tek tıkla yan klasöre çıkarır.

## v2.0.0 (versionCode 24)
- **Masaüstü İkonlarını Sürükle-Bırak Sıralama:** Masaüstündeki kısayollar sürüklenerek yeniden sıralanabilir ve düzen `S.desk` / JSON yedekte saklanır.
- **Ekran Alıntısı / Ekran Görüntüsü (`Win+Shift+S` + Hızlı Ayarlar):** APatch root (`screencap -p`) ile `Pictures/Screenshots` klasörüne kaydedip sağ altta Windows 11 toast bildirimi gösterir (`Bridge.takeScreenshot()`).
- **Windows 11 Sağ Tık Üst Hızlı İşlem Şeridi (`.mn-bar`):** `Kes`, `Kopyala`, `Yeniden adlandır`, `Paylaş` ve `Sil` eylemleri sağ tık menüsünün en üstünde ikon çubuğu olarak gösterilir.
- **Pano Geçmişi (`Win+V` / `#clip`):** Son kopyalanan metinler için açılır pano penceresi ve tek tıkla temizleme.
- **Sanal Masaüstü Şeridi (`#tv`):** Görev Görünümü altında `Masaüstü 1` ve `+ Yeni masaüstü` yönetimi.

## v1.9.1 (versionCode 23)
- **Denetim ve Hata Düzeltmeleri:**
  - `window.__openWinSys` içindeki 6 satır içi `onclick` kaldırıldı; olay delegasyonuna (`data-ws-sw`, `data-ws-lock`) geçildi ve düğme metinleri (`Açık`/`Kapalı`) artık canlı güncelleniyor.
  - Güvenlik panelindeki **"Şimdi kilitle"** düğmesinin açık diyalog promise'ini askıda bırakması düzeltildi.
  - Tanımlı olup bağlanmamış **`unlock`** ve **`error`** sistem ses efektleri (`lock(false)` ve yanlış PIN denemesi) bağlandı.

## v1.9.0 (versionCode 22)
- **Yalnızca Windows SystemUI Modu (`S.winOnly`, varsayılan açık):**
  - Launcher içindeki **tüm `sys:*` bağlantıları** (`Bildirimler`, `Ses`, `Ağ`, `Bluetooth`, `VPN`, `Yazıcılar`, `Varsayılan Uygulamalar`, `Dil`, `Klavye`, `Erişilebilirlik`, `Güvenlik`, `Gizlilik`, `Geliştirici Seçenekleri`, `Güncelleme`) artık Android SystemUI yerine **doğrudan NovaDesk'in kendi Windows 11 panellerinde** açılır.
  - Her panelde doğrudan çalışan canlı anahtarlar/durumlar ve yalnızca istenirse en altta **"Android'de aç"** düğmesi yer alır.
  - **`Ayarlar → Sistem → Yalnızca Windows SystemUI`** anahtarıyla istenildiğinde eski davranışa dönülebilir.

## v1.8.0 (versionCode 21)
- **Windows 11 Sistem Sesleri (Web Audio API):** Ek ses dosyası olmadan hafif bildirim, kilit açma ve hata ses efektleri (`Ayarlar → Sistem → Ses → Sistem sesleri` ile açılıp kapanabilir, Rahatsız Etmeyin moduna saygılı).
- **`Win+X` Güç Kullanıcısı Menüsü:** Başlat düğmesi sağ tık menüsüne **Terminal** eklendi ve `Win+X` klavye kısayoluna bağlandı.
- **İnce Animasyon & Kilit Ekranı Cilası:** Sağ tık menüleri (`menuIn`) ve diyaloglar (`dlgIn`) için Fluent animasyon, görev çubuğu alt çizgi geçişleri ve kilit ekranı sağ alt ağ/pil durum rozeti.

## v1.7.0 (versionCode 20)
- **Canlı Bildirim Toast Köprüsü:** Android bildirim dinleyicisine gelen yeni bildirimler otomatik olarak Windows 11 sağ alt `#toasts` kuyruğunda kart olarak belirir.
- **Görev Görünümü (Alt+Tab / `#tv`) Yenileme:** Grid tabanlı pencere önizleme kartları, kısayol ipuçları (`Alt+Tab · Win+←/→`) ve hızlı `+ Yeni Dosya Gezgini` kartı.
- **Snap Layouts (`#sfl`) Cilası:** Büyütülmüş hover/aktif geri bildirimi ve net kenarlık/gölge.
- **Düşük Pil Saydamlık Koruması:** Pil `%15` altına düştüğünde (şarjda değilken) `backdrop-filter: blur` otomatik kapatılır, şarjda veya `%20` üstünde geri açılır.

## v1.6.0 (versionCode 19)
- **Modüler Mimari:** Satır içi stiller `app/src/main/assets/css/theme.css` dosyasına ayrıldı.
- **Kotlin `SystemBackend.kt`:** Root (APatch/KernelSU/Magisk), Shizuku ve Erişilebilirlik arka uçları için soyutlama katmanı (`BackendType`, `BackendStatus`, `BackendRegistry`) eklendi.
- **Windows 11 Görev Yöneticisi (`APPS.tasks`):** İşlem arama/filtreleme kutusu, üstte canlı KPI kartları (CPU, Bellek, Depolama, Pil) ve 60 saniyelik grafik yenilemesi.
- **Windows 11 Bildirim Toast Kuyruğu (`#toasts` / `window.__pushToast`):** Sağ altta en fazla 4 kart biriken, kapatılabilir ve otomatik kaybolan bildirim kartları.
- **Harici Ekran / DeX Otomatik Algılama:** `S.ui === "auto"` iken geniş ekranlarda otomatik masaüstü düzenine geçiş.

## v1.5.0 (versionCode 18)
- **Windows 11 Ayarlar Birebir Yenileme (`APPS.settings`):**
  - Yeni **Ana Sayfa** (`c = -1`, varsayılan açılış): cihaz hero kartı, canlı duvar kâğıdı önizlemeli monitör ikonu, ağ/güncelleme hızlı rozetleri ve 2 sütunlu kart düzeni (**Önerilen ayarlar**, **Kişiselleştirme**, **Depolama**, **Bluetooth ve cihazlar**, **Ağ ve internet**, **Güncelleme**).
  - Sol kenar çubuğunda profil kartı, alt çizgili yuvarlak arama çubuğu (`Bir ayar bul`) ve Ana Sayfa sekmesi.
- **APatch Modülü (`novadesk-sysui-apatch-v1.5.0.zip`):**
  - `service.sh` açılışta `WRITE_SECURE_SETTINGS`, `DUMP` ve `appops SYSTEM_ALERT_WINDOW` izinlerini otomatik ve güvenli (`|| true`) şekilde verir.

## v1.4.0 (versionCode 17)
- **Windows 11 SystemUI Birebir Yenileme:**
  - **Hızlı Ayarlar (`#quick`):** Üstte yuvarlatılmış 3 sütunlu kutucuklar, canlı accent vurgulu parlaklık ve ses kaydırıcıları (`.w11-range`), ayrı alt pil ve ayarlar çubuğu.
  - **Bildirim Merkezi (`#notif`):** Üstte gruplandırılmış bildirim kartı, altta daraltılabilir/genişletilebilir ayrı Takvim kartı.
  - **Başlat Menüsü (`#start`):** 2 sütunlu Önerilen bölümü, yuvarlatılmış arama çubuğu ve "Tümü ›" düğmesi.
- **Windows 11 Sekmeli Dosya Gezgini (`APPS.files`):**
  - Çoklu sekme desteği (`+` yeni sekme, `✕` sekme kapatma, `Ctrl+T`).
  - Yenilenen adres/navigasyon çubuğu, "+ Yeni" düğmeli komut çubuğu, **Ana Sayfa** (Hızlı erişim + kırmızı uyarı destekli depolama çubuğu + Son Kullanılanlar).
  - Açılıp kapanabilen sağ **Ayrıntılar** (Details) paneli (`Ayrıntılar` düğmesi ile önizleme, boyut, tür, tarih ve hızlı işlemler).

## v1.3.0 (versionCode 16) - 2026-12-18

### Görsel ve Deneyim (Windows 11 Fluent / Mica)
- **Windows 11 Widget Paneli (`#widgets`):** Görev çubuğunun solundaki düğme ile açılan canlı panel: saat/tarih, Pil, Ağ, Bellek (RAM), Depolama, hızlı kısayollar ve kalıcı Hızlı Not kartı.
- **Fluent Cam (Mica) ve Animasyonlar:** Pencere ve açılır paneller için yumuşak `cubic-bezier` açılış animasyonları, `inset` iç kenar parıltısı ve basma tepkisi (`scale(.96)`).
- **Masaüstü Simge Metinleri:** 2 satırlı kırpma (`-webkit-line-clamp: 2`) ile uzun simge adları düzgün sığar.
- **APatch modül sürümü:** `apatch-module/module.prop` `v1.3.0` (`versionCode=16`) olarak güncellendi.

## v1.2.0 (versionCode 15) - 2026-12-18

### Yeni Özellikler
- **Canlı Medya Kontrol Kartı (`MediaControl.kt`):** Hızlı Ayarlar panelinin üstünde aktif medya uygulaması (Spotify, YouTube Music vb.) için parça/sanatçı bilgisi ve oynat/duraklat/önceki/sonraki kontrolleri.
- **Windows 11 Ses OSD Göstergesi:** Donanım ses tuşlarına basıldığında veya ses kaydırıcısı hareket ettirildiğinde ekranın alt orta kısmında canlı, cam efektli ses göstergesi.
- **Hotspot SSID & Parola Düzenleyici:** Ayarlar > Ağ ve internet içinden `novadesk_sys` WPA2 ayarlarını doğrudan düzenleme (en az 8 karakter doğrulamalı).
- **Ayarlar Yedekleme / Geri Yükleme:** Ayarlar > Sistem > Hakkında altında JSON dışa/içe aktarma.

### Düzeltmeler
- **Güç menüsü hizalaması (`index.html`):** `menu()` için yukarı açılma (`up=1`) desteği eklendi; Başlat > Güç menüsü artık tam **⏻** düğmesinin üstüne hizalanıyor.
- **APatch modül sürümü:** `apatch-module/module.prop` `v1.2.0` (`versionCode=15`) olarak güncellendi.

## v1.0.0 (versionCode 13) - 2026-12-18

### Güvenlik
- `app/build.gradle.kts`: GitHub Actions Secrets ile ortam değişkeni tabanlı imzalama desteği eklendi (`NOVA_KEYSTORE_PATH`, `NOVA_STORE_PASSWORD`, `NOVA_KEY_ALIAS`, `NOVA_KEY_PASSWORD`); yerel geliştirme için `nova.keystore` geri düşüşü korundu.
- `AndroidManifest.xml`: Geniş `usesCleartextTraffic="true"` yerine `network_security_config.xml` tanımlandı (varsayılan HTTPS).
- `Bridge.kt`: `trashRestore()` içinde dosya adı doğrulaması (`../`, `/`, `\`, canonical yol kontrolü) eklendi.
- `Bridge.kt`: `updInstall()` içinde HTTP 200 durum kontrolü, `disconnect()`, isteğe bağlı SHA-256 doğrulama ve hatalı indirme temizliği eklendi.
- `RootDisplays.kt`: Kabuk enjeksiyonuna karşı `shQuote()` ve paket/bileşen adı doğrulaması eklendi.
- `FileShareProvider.kt`: `/f/` öneki açıkça doğrulandı.
- `SystemControl.kt`: Sabit hotspot parolası kaldırıldı; `SharedPreferences` üzerinden yapılandırılabilir hale getirildi.
- `index.html`: Dialog mesajı, pencere başlığı ve kilit ekranı mesajlarında HTML kaçışı (`esc()`) tamamlandı.

### Hata Düzeltmeleri ve Kararlılık
- `Bridge.kt`: `installApk()` yarış durumu `CountDownLatch` ve `@Volatile` ile giderildi.
- `Bridge.kt`: `thumb()` ve `image()` içinde ara `Bitmap` nesneleri `recycle()` edilerek OOM riski azaltıldı; `image()` `inSampleSize` hesabı düzeltildi.
- `Bridge.kt`: `iconCache` için boyut sınırı (`sizeOf`) eklendi.
- `MainActivity.kt`: `runJs()` için `onDestroy` / `isDestroyed` koruması, `onRenderProcessGone()` için çökme döngüsü koruması eklendi.
- `MainActivity.kt` & `BrowserHost.kt`: Ana WebView ve tarayıcı sekmeleri için dosya seçici istek kodları ayrıldı (`REQ_CHOOSER = 77`, `REQ_BROWSER_CHOOSER = 78`).
- `RootDisplays.kt`: `Surface.release()` ve `sender.shutdownNow()` eklendi; `inputProc` erişimi `inputLock` ile thread-safe yapıldı.
- `NovaAccessibilityService.kt`: `showCurtain()` / `hideCurtain()` yarış durumu token kontrolü ile giderildi.
- `QuickPanel.kt`: API 33 altında `AccessibilityNodeInfo` düğümleri güvenli biçimde `recycle()` edildi.
- `build.yml`: Commit mesajı release notlarına `env:` üzerinden güvenli biçimde aktarılıyor.

### Performans ve Yeni Özellikler
- `DiagLog.kt` + Ayarlar > Sistem > **Tanılama günlüğü**: Son 150 olayın uygulama içinden görüntülenmesi ve temizlenmesi.
- `index.html`: Sürekli `requestAnimationFrame` ve `setInterval(100)` polling yükü `ResizeObserver` ve olay tabanlı senkronizasyonla azaltıldı.
- `bump-version.sh`: SemVer (`major.minor.patch`) sürüm artırmayı destekler hale getirildi.
- `app/build.gradle.kts`: Release derlemelerinde lint denetimi etkinleştirildi (`checkReleaseBuilds = true`).

### Yükseltme Notu
- Android uygulama içi güncelleme `versionCode` değerine bakar (`12 -> 13`), bu yüzden `v1.0.0` eski `v1.9` kurulumunun üstüne sorunsuz kurulur. Ancak `v1.9` içindeki metin tabanlı sürüm karşılaştırıcısı `1.0.0 < 1.9` göreceğinden, bu sürüme geçişin bir kez manuel APK kurulumu ile yapılması gerekir.
