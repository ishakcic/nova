#!/system/bin/sh
# Cihaz acilisinda arka planda calisir; NovaDesk'e WRITE_SECURE_SETTINGS iznini otomatik verir.
until [ "$(getprop sys.boot_completed)" = "1" ]; do
  sleep 2
done
sleep 5
PKG="com.novadesk.launcher"
if pm path "$PKG" >/dev/null 2>&1; then
  pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
fi
