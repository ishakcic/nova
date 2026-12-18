# NovaDesk Launcher - R8 / ProGuard kuralları

# WebView <-> Kotlin JavaScript köprüsü
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.novadesk.launcher.Bridge { *; }
-keep class com.novadesk.launcher.Bridge$* { *; }

# app_process ile root yetkisinde doğrudan çağrılan giriş sunucusu
-keep class com.novadesk.launcher.InputServer {
    public static void main(java.lang.String[]);
}

# Manifest bileşenleri
-keep public class com.novadesk.launcher.MainActivity
-keep public class com.novadesk.launcher.FileShareProvider
-keep public class com.novadesk.launcher.NovaNotificationListener
-keep public class com.novadesk.launcher.FloatingTaskbarService
-keep public class com.novadesk.launcher.NovaAccessibilityService

# Shizuku API ve reflection ile çağrılan metotlar
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**

# Android hidden API reflection (ActivityOptions, WifiManager, IInputManager)
-dontwarn android.hardware.input.**
-dontwarn android.os.ServiceManager
-dontwarn android.view.InputEvent

# Teşhis loglarında okunabilir yığın izleri için satır numaralarını koru
-keepattributes SourceFile,LineNumberTable
