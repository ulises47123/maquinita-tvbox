# Variables y conexión comunes. Se usa con: . "$(dirname "$0")/comun.sh"
export MSYS_NO_PATHCONV=1          # Git Bash: no convertir /sdcard, /system... a rutas de Windows
IP="${MAQUINITA_IP:-192.168.18.26}"
DEV="$IP:5555"
A="adb -s $DEV"
CARPETA="$(cd "$(dirname "$0")/.." && pwd -W)"

conectar() {
  adb connect "$DEV" >/dev/null
  if [ "$($A shell id -u 2>/dev/null | tr -d '\r')" != "0" ]; then
    $A root >/dev/null 2>&1; sleep 3; adb connect "$DEV" >/dev/null; sleep 1
  fi
  echo "Conectado a $($A shell getprop ro.product.model | tr -d '\r') como uid $($A shell id -u | tr -d '\r')"
}
