# NovaDesk – geliştirme kuralları (AI araçları ve geliştiriciler için)

Bu dosya Codex/AGENTS.md, Claude Code (CLAUDE.md) ve GitHub Copilot tarafından okunur. Hepsi aynı kuralı izler.

## 1. SÜRÜMÜ HER DEĞİŞİKLİKTE ARTIR (zorunlu)
Uygulamanın içindeki **Ayarlar > Güncelleme** sayfası GitHub Releases'teki en son sürümü, yüklü sürümle karşılaştırır.
Sürüm artmazsa kullanıcıya güncelleme görünmez. Bu yüzden kodda yaptığın **her** değişiklikten (küçük de olsa) önce:

    ./bump-version.sh

Bu komut `app/build.gradle.kts` içinde `versionCode`'u +1, `versionName`'in son rakamını +1 yapar (1.2 -> 1.3).
Elle yapıyorsan ikisini de artır; `versionName` her zaman `MAJOR.MINOR` biçimindedir.
Ayrıca `app/src/main/assets/index.html` içinde "Güncelleştirme geçmişi" listesinin (`s==="uh"`) en üstüne yeni sürümü ve bir satırlık açıklamasını ekle.

## 2. Yayın
`main` dalına push edilince GitHub Actions (`.github/workflows/build.yml`) APK'yı derler ve `v<versionName>` etiketiyle
Release olarak yayınlar. Uygulama bu Release'i (`UPDATE_REPO` sabiti, `Bridge.kt`) denetler, indirir ve kurar.
Depo adı değişirse yalnızca `UPDATE_REPO` değerini güncelle. Depo herkese açık olmalı (özel depoda GitHub API anahtarsız cevap vermez).

## 3. İmza
Güncellemenin eski sürümün üstüne kurulabilmesi için tüm derlemeler `app/nova.keystore` ile imzalanır. Bu dosyayı ve
`app/build.gradle.kts` içindeki `signingConfigs` ayarını değiştirme/silme; aksi halde kullanıcılar uygulamayı kaldırıp yeniden kurmak zorunda kalır.

## 4. Yapı
- Arayüz: `app/src/main/assets/index.html` (WebView). Android bağlantısı: `Bridge.kt`. Sistem anahtarları: `SystemControl.kt`, `QuickPanel.kt`.
- README.md'yi de güncel tut.
