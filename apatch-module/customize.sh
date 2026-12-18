#!/system/bin/sh
# NovaDesk Windows SystemUI - Güvenli APatch/KernelSU/Magisk kurulum betiği.
ui_print "*********************************************"
ui_print " NovaDesk Windows SystemUI (Android 16)"
ui_print "*********************************************"
ui_print "- SystemUI.apk dosyasina dokunulmaz (bootloop riski yok)."
ui_print "- Gezinme cubugunu gizlemek isterseniz:"
ui_print "  /data/adb/modules/novadesk_win_sysui/system.prop"
ui_print "  icindeki 'qemu.hw.mainkeys=1' satirinin basindaki # isaretini kaldirin."
ui_print "- Kurulum tamamlandi."
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755
