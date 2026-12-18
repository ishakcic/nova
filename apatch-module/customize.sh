#!/system/bin/sh
# NovaDesk Windows SystemUI - Güvenli APatch/KernelSU/Magisk kurulum betiği.
ui_print "*********************************************"
ui_print " NovaDesk Windows SystemUI v2.2.0 (Android 16)"
ui_print "*********************************************"
ui_print "- SystemUI.apk dosyasina dokunulmaz (bootloop riski yok)."
ui_print "- WRITE_SECURE_SETTINGS, overlay ve pil muafiyeti ayarlanir."
ui_print "- UYARI: Android 14-16 hareketli gezinmede qemu.hw.mainkeys=1"
ui_print "  satirini acmadan once yuzen gorev cubugu ve Erisilebilirlik"
ui_print "  servisinin calistigindan emin olun."
ui_print "- Kurulum tamamlandi."
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755
