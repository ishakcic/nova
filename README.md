# NovaDesk Launcher (Android – telefon, tablet, TV)

Windows 11 düzeninde, Başlat menüsü solda olan bir ana ekran (launcher). Arayüz `app/src/main/assets/index.html`
(WebView içinde), Android'e bağlantı `Bridge.kt` üzerinden.

## GitHub'da derleme (önerilen)
1. github.com'da yeni bir depo oluştur (boş).
2. Bu klasörün içindekileri depoya yükle:

       git init
       git add .
       git commit -m "NovaDesk"
       git branch -M main
       git remote add origin https://github.com/KULLANICI/DEPO.git
       git push -u origin main

3. Depoda **Actions** sekmesi -> "APK derle" çalışır (yaklaşık 3-6 dk).
4. Bitince çalıştırmanın sayfasında **Artifacts > NovaDesk-debug-apk** indir, zip'i aç, `app-debug.apk`'yı telefona kur.
5. Hata olursa Actions'taki kırmızı adıma tıkla, log'u bana gönder.
6. İstersen `git tag v0.1 && git push origin v0.1` ile APK'yı Releases sayfasına da koyabilirsin.

## Yerelde derleme
Gereksinimler: JDK 17, Android SDK 34 (Android Studio Koala veya yenisi).

    ./gradlew assembleDebug
    adb install -r app/build/outputs/apk/debug/app-debug.apk

Ya da Android Studio'da klasörü aç -> Sync -> Run.

## Güncelleme sistemi (1.2)
Ayarlar > Güncelleme gerçekten çalışır: GitHub Releases'teki en son sürümü denetler (açılışta da sessizce), yenisi varsa indirir ve kurulum ekranını açar.
- Her `main` push'unda Actions APK'yı derler ve `v<versionName>` Release'i olarak yayınlar. **Sürüm numarası artmadıkça telefon güncelleme görmez**:
  değişiklikten önce `./bump-version.sh` çalıştır (kurallar `AGENTS.md` / `CLAUDE.md` / `.github/copilot-instructions.md` içinde, tüm araçlar aynısını yapar).
- Depo `ishakcic/nova`; farklıysa `Bridge.kt` içindeki `UPDATE_REPO` değerini değiştir. Depo herkese açık olmalı.
- Tüm sürümler sabit `app/nova.keystore` ile imzalanır, böylece güncelleme eski sürümün üstüne kurulur. **Bu sürüme geçerken eski APK'yı bir kez kaldırıp yeniden kurman gerekir** (önceki derlemeler rastgele anahtarla imzalıydı).
- İlk güncellemede Android "bu kaynaktan yüklemeye izin ver" diye sorar; izni verip Güncelleme sayfasında "Yükle"ye bas.

## Wi-Fi ve Bluetooth tamamen doğrudan (1.2)
Uygulamanın hedef sürümü (targetSdk) 28'e indirildi. Android 10+ yalnızca hedefi 29+ olan uygulamaların Wi-Fi/Bluetooth'u
değiştirmesini engeller; hedef 28 olunca anahtarlar panel açılmadan, anında çalışır. Mobil etkin nokta için böyle bir açık yol yoktur
(Android izin vermez), o yalnızca Hızlı Ayarlar yoluyla ya da root ile değişir.

## Hepsi doğrudan: Shizuku (1.3)
Mobil etkin nokta, uçak modu, mobil veri, otomatik döndürme, DND, konum ve pil tasarrufu için NovaDesk, root gerektirmeyen
**Shizuku** ile shell yetkisi kullanır (komutlar: `svc`, `cmd connectivity airplane-mode`, `cmd wifi start-softap` vb.).
Kurulum: Shizuku'yu yükle > Geliştirici seçenekleri > Kablosuz hata ayıklama > Shizuku'da "Kablosuz hata ayıklama ile başlat" >
NovaDesk Ayarlar > Ağ ve internet > "Tam doğrudan denetim" > Etkinleştir > izni onayla. Hotspot adı `NovaDesk`, parolası `novadesk123`
(`SystemControl.cmdFor` içinde değiştirilebilir). Shizuku yoksa eski yol (Hızlı Ayarlar) kullanılır.

## Ayar anahtarları artık doğrudan çalışır (1.1)
Wi-Fi, Bluetooth, mobil etkin nokta, uçak modu, mobil veri, konum, otomatik döndürme, Rahatsız Etmeyin, fener ve pil
tasarrufu; Ayarlar'da ve Hızlı Ayarlar'da Android'in ayar sayfasına gitmeden açılıp kapanır, durumları canlı izlenir.

Android 10+ uygulamaların Wi-Fi/Bluetooth/hotspot'u kendi başına değiştirmesine izin vermez. Bu yüzden her anahtar
sırayla şu yolları dener: (1) Android'in doğrudan izin verdiği yol (fener, döndürme, DND, WRITE_SECURE_SETTINGS varsa pil
tasarrufu ve konum), (2) root varsa `svc` komutları, (3) **NovaDesk Sistem Denetimi** erişilebilirlik hizmeti: Hızlı Ayarlar
panelini senin adına açıp ilgili kutucuğa dokunur ve kapatır.

Bir kerelik kurulum (Ayarlar > Ağ ve internet veya Bluetooth sayfasındaki "Etkinleştir" kartı):
1. Erişilebilirlik ayarlarında **NovaDesk Sistem Denetimi**'ni aç.
2. Android 13+ "Kısıtlanmış ayar" derse: Uygulama bilgisi > ⋮ > **Kısıtlanmış ayarlara izin ver**, sonra 1. adımı tekrarla.
3. İsteğe bağlı: `adb shell pm grant com.novadesk.launcher android.permission.WRITE_SECURE_SETTINGS`
   (hizmet kendiliğinden açılır; pil tasarrufu ve konum doğrudan, perdesiz değişir).
Otomatik döndürme ve Rahatsız Etmeyin için Android'in tek seferlik izin sayfaları da kullanılabilir; gerekmez.

## İlk kurulum
1. Ana ekran tuşuna bas -> NovaDesk -> "Her zaman".
2. Dosyalar > Dahili depolama: "tüm dosyalara erişim" izni sayfası açılır, izin ver, tekrar bas.
3. Ayarlar > Bluetooth ve cihazlar: eşleştirilmiş cihazları görmek için Bluetooth izni ver.
4. Termux (isteğe bağlı): `~/.termux/termux.properties` içine `allow-external-apps=true` yaz,
   Termux'u yeniden başlat; NovaDesk'e "Termux'ta komut çalıştır" izni ver.

## Uygulamaları pencerede açma (yeni)
Başlat, masaüstü, görev çubuğu veya Çalıştır'dan açılan her yüklü Android uygulaması için NovaDesk'te bir pencere (ve görev çubuğu düğmesi) oluşturulur. Varsayılan yol root sanal ekranıdır; böylece uygulamanın görüntüsü NovaDesk penceresinin içinde gösterilir;
uygulama bu pencerenin bulunduğu dikdörtgende gerçek bir serbest biçimli pencere olarak açılır (`ActivityOptions.setLaunchBounds`).
Pencerede **Öne getir** uygulamayı pencerenin güncel konumunda yeniden açar, **Tam ekran aç** eskisi gibi tam ekran açar.
Ayarlar > Uygulamalar > "Uygulamaları pencerede aç" ile kapatılabilir (kapalıyken eski tam ekran davranışı).

Önemli sınır: Android başka uygulamanın ekranını WebView'e gömmeye root olmadan izin vermez. Bu nedenle gerçek pencere içi uygulama görüntüsü için Magisk/KernelSU/APatch root izni gerekir; root yoksa sistemin serbest biçimli/bölünmüş ekranı kullanılabilir veya uygulama harici açılır. Pencere modu için cihazın serbest biçimli pencereleri
desteklemesi gerekir (masaüstü modlu tablet/TV kutuları ya da Geliştirici seçenekleri > "Serbest biçimli pencereleri etkinleştir" +
"Etkinlikleri yeniden boyutlandırılabilir yap", ardından yeniden başlatma). Destek yoksa uygulama tam ekran açılır; bölünmüş ekrandaysa yan yana açılır.
Pencereyi sürükleyince uygulama kendiliğinden taşınmaz; "Öne getir" yeni konuma açar. Pencereyi kapatmak uygulamayı kapatmaz.

## Neler var
- Başlat menüsü solda (Ayarlar > Kişiselleştirme > Görev çubuğu'ndan ortaya alınabilir), Tüm uygulamalar listesi, arama.
- Telefondaki gerçek uygulamalar: Başlat'ta listelenir; sağ tık / uzun bas: Başlat'a sabitle, görev çubuğuna sabitle,
  masaüstüne ekle, uygulama bilgisi, kaldır.
- Masaüstü: simgeler solda alt alta; seçme, çerçeve ile seçme, sağ tık / uzun bas menüleri (Görünüm, Sırala, Yeni,
  Yenile, Kişiselleştir; simge için Aç, Kaldır, Yeniden adlandır, Özellikler); Geri Dönüşüm Kutusu.
- Dosya Gezgini: gerçek depolama; kes/kopyala/yapıştır, yeniden adlandır, silme (Geri Dönüşüm Kutusu'na),
  paylaş, sırala, görünüm, küçük resimler, dosyayı sistemdeki uygulamayla açma.
- Tarayıcı: gerçek Android WebView sekmeleri (yer imleri, geçmiş, masaüstü sitesi, indirme).
- Terminal: yerleşik mini kabuk + Termux'a yönlendirme.
- Görev Yöneticisi: açık pencereler, Performans (arayüz yükü, bellek, depolama, pil).
- Ayarlar: Sistem, Bluetooth ve cihazlar, Ağ ve internet, Kişiselleştirme, Uygulamalar, Hesaplar (PIN),
  Zaman ve dil, Erişilebilirlik, Gizlilik ve güvenlik, Güncelleme. Cihaz düzeni: Otomatik/Telefon/Tablet/Masaüstü/TV.
- Win+X menüsü (Başlat'a sağ tık), Görev Görünümü, Çalıştır, kilit ekranı (PIN).

## 1.0 sürümünde değişenler
- Çökme riskleri giderildi: köprü yöntemleri istisna yakalar, WebView işlemi ölürse arayüz yeniden kurulur, ses/DND hatası çökertmez.
- Klavye açılınca alanlar örtülmüyor; klavye yüzünden telefon/yatay düzeni yanlışlıkla değişmiyor.
- Dosyalar: izin yoksa uyarı + "İzin ver" düğmesi; izinden dönünce otomatik tazelenir. Resimler yeni Fotoğraflar uygulamasında açılır.
- Uygulama listesi arka planda yüklenir (açılış donmaz), simgeler önbelleğe alınır, kurulum/kaldırmada güncellenir.
- Tarayıcı: hata sayfası, tam ekran video, güvenli URL denetimi, çerezler kalıcı.
- Windows 11 ayrıntıları: Snap (kenara sürükle, Win+oklar, büyüt düğmesinde düzen menüsü), Masaüstünü göster, Win+E/R/D/L/I/Tab, Alt+F4, açılış ekranı, bildirim kartları, yeni Hesap Makinesi (klavye destekli), yeni duvar kâğıtları, şarj göstergesi.
- Release APK de derlenir (debug anahtarıyla imzalı, doğrudan kurulabilir).

## Bilinenler
- Bu ortamda Android SDK olmadığından APK burada derlenmedi; Kotlin yalnızca sözdizimi açısından, arayüz ise Chromium'da sahte köprüyle test edildi. GitHub Actions ilk çalıştırmada derlemeyi doğrular.
- MANAGE_EXTERNAL_STORAGE izni Google Play'de özel onay ister; APK ile yan yükleme için sorun değil.
- Görev Yöneticisi diğer Android uygulamalarının işlemlerini göremez; değerler tahminidir.
- Cihaz eşleştirme ("Cihaz ekle"), VPN, yazıcı, güvenlik gibi ayarlar hâlâ Android'in kendi sayfasını açar; bunların uygulama içi karşılığı yoktur.
- Doğrudan denetim, Hızlı Ayarlar panelinde ilgili kutucuğun bulunmasına bağlıdır (kutucuk yoksa Android'in düzenle bölümünden ekle). Panel birkaç saniye perdeyle örtülür.
- Doğrudan denetim bu ortamda gerçek cihazda denenemedi; ilk denemede bir sorun olursa Wi-Fi/Bluetooth/hotspot anahtarına basıp sonucu bana bildir.
- PIN kilidi arayüz içindir; Android'in gerçek ekran kilidinin yerini tutmaz.
- Segoe UI yazı tipi lisanslı olduğu için paketlenmedi; Selawik (açık kaynak) fontunu eklemek görünümü daha da yaklaştırır.

## Winamp ve duvar kâğıtları (1.3)
Winamp penceresi [Webamp](https://github.com/captbaritone/webamp) 2.3.1 kullanır (MIT, `assets/winamp/LICENSE.txt`). Müzik eklemek için oynatıcıdaki çıkar (eject) düğmesine bas.
Duvar kâğıtları `assets/wall/` içinde; Ayarlar > Kişiselleştirme > Arka plan'dan cihazdaki bir resim de seçilebilir.

## Root ile pencerede açma (1.7)
Ayarlar > Uygulamalar > "Root ile pencerede aç". Root (Magisk/KernelSU) gerekir.
Her pencere için gizli bir sanal ekran (VirtualDisplay) açılır, uygulama `am start --display` ile orada başlar ve görüntüsü
NovaDesk penceresinin gövdesine çizilir. Dokunma ve Geri tuşu, root ile çalışan `InputServer` (app_process) üzerinden enjekte edilir.
Bilinen sınırlar: ekran klavyesi uygulamaya yazmaz, korumalı içerik (DRM, bazı bankacılık ekranları) siyah görünebilir.

## Pencere içi uygulama iyileştirmeleri (3.3.3)
- Root sanal ekranı varsayılan uygulama açma yolu yapıldı.
- Sanal ekranda açılış artık görev ekranında doğrulanmadan başarılı gösterilmez.
- Tam ekran kaçışında mevcut uygulama zorla kapatılmaz; temiz görevle bir kez yeniden denenir.

## Windows kimliği kipi (3.3.1)
Arayüzde görünen tüm marka/Android/Termux/LSPosed ifadeleri Windows 11 karşılıklarıyla değiştirildi (ana bilgisayar adı `DESKTOP-XXXXXXX`, Windows 11 Pro 23H2, `cmd` tarzı terminal, TUR/TRQ tepsi göstergesi).
Root/LSPosed/Shizuku ile ilgili kartlar **geliştirici kipinde** durur (3.3.2'den beri varsayılan AÇIK; gizlemek için): Ayarlar > Sistem > Hakkında > "İşletim sistemi derlemesi" satırına 7 kez dokun (tekrar 7 dokunuş kapatır). Gerçek sürüm geçmişi de orada görünür.
