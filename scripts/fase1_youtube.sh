#!/usr/bin/env bash
# Fase 1: SmartTube nuevo + WebView funcionando.
set -e
. "$(dirname "$0")/comun.sh"
conectar

echo "== Instalando SmartTube estable 32.80 (armeabi-v7a)"
$A install -r "$CARPETA/apks/SmartTube_stable_32.80_armeabi-v7a.apk"

echo "== Reactivando Chrome como motor WebView (proveedor ya configurado: com.android.chrome)"
$A shell pm enable com.android.chrome
$A shell settings put global webview_provider com.android.chrome

echo "== Limpiando caché vieja del SmartTube F-Droid (no borra la cuenta)"
$A shell 'am force-stop app.smarttube.fdroid; rm -rf /data/data/app.smarttube.fdroid/cache/* /data/data/app.smarttube.fdroid/files/challenge-solver'

echo "Listo. Abrí SmartTube nuevo en la tele, vinculá la cuenta y probá un video."
echo "Cuando ande: adb -s $DEV uninstall app.smarttube.fdroid"
