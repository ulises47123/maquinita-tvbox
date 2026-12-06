#!/usr/bin/env bash
# Fase 2: liberar RAM y GPU. Todo se deshace con revertir.sh
set -e
. "$(dirname "$0")/comun.sh"
conectar

echo "== Guardando estado actual en estado_previo.txt"
{
  echo "always_finish_activities=$($A shell settings get global always_finish_activities)"
  $A shell wm size; $A shell wm density
  echo "timezone=$($A shell getprop persist.sys.timezone)"
  $A shell pm list packages -d
} > "$CARPETA/estado_previo.txt"

echo "== Apagando 'No conservar actividades'"
$A shell settings put global always_finish_activities 0

echo "== Interfaz a la resolución real de salida (720p) manteniendo el mismo tamaño visual"
# Antes: 1920x1080 a 160 dpi. 1280x720 a 107 dpi da el mismo ancho en dp, con 2,25x menos píxeles.
$A shell wm size reset
$A shell wm density 107

echo "== Zona horaria Argentina/Jujuy"
$A shell settings put global auto_time_zone 0
$A shell setprop persist.sys.timezone America/Argentina/Jujuy

echo "== zram de 384 MB en cada arranque (servicio maquinita_boot)"
$A shell mount -o rw,remount /system
$A shell "cat > /system/bin/maquinita_boot.sh" <<'EOF'
#!/system/bin/sh
# Maquinita: swap comprimida en RAM
if ! grep -q zram0 /proc/swaps; then
  echo 1 > /sys/block/zram0/reset
  echo lzo > /sys/block/zram0/comp_algorithm
  echo 402653184 > /sys/block/zram0/disksize
  mkswap /dev/block/zram0 && swapon /dev/block/zram0
fi
echo 60 > /proc/sys/vm/swappiness
EOF
$A shell "cat > /system/etc/init/maquinita.rc" <<'EOF'
service maquinita_boot /system/bin/sh /system/bin/maquinita_boot.sh
    class late_start
    user root
    oneshot
EOF
$A shell 'chmod 755 /system/bin/maquinita_boot.sh; chmod 644 /system/etc/init/maquinita.rc; sync'
$A shell mount -o ro,remount /system
$A shell sh /system/bin/maquinita_boot.sh   # activarlo ya, sin reiniciar
$A shell cat /proc/swaps

echo "== Deshabilitando apps de sistema que no se usan en una tele"
for p in com.DeviceTest com.android.printspooler com.android.music com.android.dreams.basic \
         com.android.providers.calendar com.google.android.syncadapters.calendar \
         com.google.android.syncadapters.contacts com.android.wallpaperbackup com.android.cts.ctsshim \
         com.android.cts.priv.ctsshim; do
  $A shell pm disable-user --user 0 "$p" >/dev/null 2>&1 && echo "  deshabilitada $p" || echo "  (no se pudo $p)"
done

echo "Listo. Reiniciando para aplicar la zona horaria y comprobar que zram arranca solo."
$A reboot
