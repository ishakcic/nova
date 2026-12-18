#!/system/bin/sh
# Cihaz acilisinda arka planda calisir; NovaDesk icin gerekli sistem izinlerini otomatik verir.
until [ "$(getprop sys.boot_completed)" = "1" ]; do
  sleep 2
done
sleep 5
PKG="com.novadesk.launcher"
if pm path "$PKG" >/dev/null 2>&1; then
  pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
  pm grant "$PKG" android.permission.DUMP >/dev/null 2>&1 || true
  appops set "$PKG" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 || true
fi
