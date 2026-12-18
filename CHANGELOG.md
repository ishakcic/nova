# Changelog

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
