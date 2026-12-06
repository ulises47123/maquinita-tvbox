#!/usr/bin/env bash
# Mantenimiento: limpia cachés, muestra memoria/swap y avisa si hay SmartTube nuevo.
. "$(dirname "$0")/comun.sh"
conectar

for p in app.smarttube.stable app.smarttube.fdroid; do
  $A shell "am force-stop $p; rm -rf /data/data/$p/cache/*" 2>/dev/null
done
$A shell pm trim-caches 999G
echo "== Memoria"; $A shell 'grep -E "MemAvailable|SwapTotal|SwapFree" /proc/meminfo'
echo "== Disco";   $A shell df -h /data | tail -1

inst=$($A shell dumpsys package app.smarttube.stable | grep -m1 versionName | cut -d= -f2 | tr -d '\r')
ult=$(curl -s "https://api.github.com/repos/yuliskov/SmartTube/releases?per_page=10" \
      | grep -oE '"tag_name": *"[0-9.]+s"' | head -1 | grep -oE '[0-9.]+' | head -1)
echo "== SmartTube instalado: ${inst:-ninguno} · última estable: ${ult:-?}"
