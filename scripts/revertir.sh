#!/usr/bin/env bash
# Deshace la fase 2.
. "$(dirname "$0")/comun.sh"
conectar
$A shell settings put global always_finish_activities 1
$A shell wm size 1920x1080
$A shell wm density reset
$A shell setprop persist.sys.timezone America/New_York
$A shell 'mount -o rw,remount /system; rm -f /system/etc/init/maquinita.rc /system/bin/maquinita_boot.sh; mount -o ro,remount /system; swapoff /dev/block/zram0 2>/dev/null'
for p in com.DeviceTest com.android.printspooler com.android.music com.android.dreams.basic \
         com.android.providers.calendar com.google.android.syncadapters.calendar \
         com.google.android.syncadapters.contacts com.android.wallpaperbackup com.android.cts.ctsshim \
         com.android.cts.priv.ctsshim; do
  $A shell pm enable "$p" >/dev/null 2>&1
done
echo "Revertido. Reiniciá la caja: adb -s $DEV reboot"
