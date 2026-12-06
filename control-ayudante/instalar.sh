#!/usr/bin/env bash
# Instala el ayudante del control en la maquinita (necesita adb root) y lo deja arrancando solo.
set -e
export MSYS_NO_PATHCONV=1
DEV="${MAQUINITA_IP:-192.168.18.26}:5555"; A="adb -s $DEV"
cd "$(dirname "$0")"
$A root >/dev/null 2>&1 || true; sleep 2; adb connect "$DEV" >/dev/null
$A shell mount -o rw,remount /system
$A shell mkdir -p /system/maquinita
$A push ayudante.jar /system/maquinita/ayudante.jar
$A shell chmod 644 /system/maquinita/ayudante.jar
$A shell "grep -q maq_control /system/etc/init/maquinita.rc || cat >> /system/etc/init/maquinita.rc" <<'RC'

service maq_control /system/bin/app_process -Djava.class.path=/system/maquinita/ayudante.jar /system/bin com.maquinita.ayudante.Ayudante
    class late_start
    user root
RC
$A shell 'sync; mount -o ro,remount /system'
# Arrancarlo ya (init lo levanta solo en los próximos arranques y si se cae)
$A shell 'pkill -f com.maquinita.ayudante 2>/dev/null; nohup app_process -Djava.class.path=/system/maquinita/ayudante.jar /system/bin com.maquinita.ayudante.Ayudante >/dev/null 2>&1 &'
sleep 3
$A shell "netstat -ltn | grep 47002" && echo "Ayudante andando en el puerto 47002"
