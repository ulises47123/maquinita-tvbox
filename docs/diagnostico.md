# Maquinita — TV box como centro multimedia

Fecha del diagnóstico: 06/12/2026 · Conexión: `adb connect 192.168.18.26:5555` (cable Ethernet)

## 1. Qué es realmente el aparato

| Dato | Lo que dice la caja | Lo que es de verdad |
|---|---|---|
| Modelo | MX10 "Android 14" | TV box genérico, placa **Rockchip RK3229** (rk322x_box) |
| Android | 14 | **7.1.2** (SDK 25), parche de seguridad 2021, kernel 3.10 |
| RAM | 8 GB | **1 GB** (el sistema falsea `/proc/meminfo`; el kernel dice 1023 MB) |
| Almacenamiento | 160 GB | **eMMC de ~8 GB** → /data 4,8 GB (2,2 GB libres), /system 1,9 GB |
| CPU | — | 4× Cortex-A7 32 bits (armeabi-v7a), 408 MHz–1,2 GHz |
| GPU | — | Mali-400 MP2 (débil, GLES 2.0) |
| Video por hardware | — | H.264, **H.265/HEVC y VP9** (hasta 4K), MPEG-2, VP8 → bien |
| Salida HDMI | — | 1280×720p60 (soporta 1080p) |
| Red | — | Ethernet 100 Mbps (Wi-Fi apagado) |
| Bluetooth | — | deshabilitado en la ROM |
| Root | — | **Sí**: build `userdebug`, `adb root` funciona |

Lo bueno: decodifica VP9/HEVC por hardware y hay root total. Lo malo: 1 GB de RAM y una GPU de 2015.

## 2. Por qué SmartTube "se muere"

Lo reproduje en vivo: al abrir un video queda el **círculo girando para siempre**. El log dice
`ErrorFixerController: loadFormatInfo error: fromNullable result is null`. Causas, en orden de peso:

1. **SmartTube viejo (32.47, instalado el 16/09)**. YouTube cambia cada pocas semanas y la app deja de
   poder sacar los formatos del video. Hoy la estable es la **32.80** (19/11) y hay beta 32.87 (01/12).
   Además es la variante *F-Droid*, que no se autoactualiza.
2. **Caché vieja del "challenge solver"**: guarda el reproductor JS de YouTube del 18/09 (3,4 MB).
   Cuando YouTube rota el reproductor, la caché queda inválida → "llega un momento que no carga".
3. **WebView roto**: el proveedor configurado es Chrome, que está **deshabilitado** (y el WebView
   propio, versión 69, también). Todo lo que use WebView (login, algunos desafíos de YouTube) falla.
4. **Calidad preferida: VP9 4K a 60 fps**, en una tele a 720p con 1 GB de RAM. Con solo navegar
   SmartTube quedan **~60 MB libres**; un video 4K llena el búfer y el sistema mata procesos.
5. **"No conservar actividades" activado** (`always_finish_activities=1`): cada vez que salís de una
   pantalla Android la destruye. Rompe el reproductor en segundo plano y hace todo más lento.
6. **Interfaz renderizada a 1920×1080 sobre salida 720p** (`wm size` forzado): la GPU dibuja 2,25×
   más píxeles de los que se ven.
7. **Sin swap**: existe `zram0` pero está apagado. Con 1 GB, sin zram el sistema mata apps enseguida.

## 3. Plan

### Fase 1 — Que YouTube ande (lo urgente)
- [ ] Instalar **SmartTube estable 32.80 armeabi-v7a** (ya descargado en `apks/`). Es otro paquete
      (`app.smarttube.stable`): hay que volver a vincular la cuenta. Después desinstalar la 32.47.
- [ ] En SmartTube: **activar actualizaciones automáticas** (es la causa raíz; si no, vuelve a pasar).
- [ ] Ajustes del reproductor: códec **AVC (H.264)** o VP9 hasta **1080p30** (no 4K/60),
      búfer **bajo**, audio AAC/Opus en vez de AC-3.
- [ ] Reparar WebView: reactivar Chrome 101 solo como motor WebView (o instalar un WebView ≥ 100).

### Fase 2 — Exprimir el hardware (root)
- [ ] Apagar "No conservar actividades".
- [ ] Quitar el 1080p forzado → interfaz nativa a 720p (ajustando densidad para que no se vea gigante),
      o pasar el HDMI a 1080p si la tele lo soporta, pero que coincidan.
- [ ] Activar **zram de 384 MB** (lzo) en cada arranque mediante `/system/bin/install-recovery.sh`.
- [ ] Zona horaria a **America/Argentina/Jujuy** (hoy está en Nueva York).
- [ ] Deshabilitar lo que sobra: `com.DeviceTest`, `com.android.printspooler`, sincronización de
      contactos/calendario, `com.android.music`, `com.android.dreams.basic`, etc. (las apps de OTA chinas
      `com.uv.droid.uota*`, `com.yxotakeji.cdm`, `com.oranth.accessibility` ya están deshabilitadas: dejarlas así).
- [ ] Revisar la temperatura en uso largo: el RK3229 se calienta y baja la frecuencia → buena ventilación.

### Fase 3 — Centro multimedia
- [ ] **Launcher de TV liviano** (hoy hay un launcher de celular tipo Pixel). Opción: hacer uno propio
      "Maquinita" con 6 botones grandes (YouTube, Kodi, Música, Archivos, Enviar archivos, Ajustes).
- [ ] **Kodi 20.5** ya instalado: activar decodificación por hardware (MediaCodec Surface), skin liviano,
      y fuentes en red (carpeta compartida de la PC por SMB o servidor Jellyfin/DLNA en la PC).
- [ ] **Mandar cosas desde el celu**: SmartTube acepta "Vincular con código de TV" desde la app de YouTube
      del celular; LocalSend ya está para archivos.
- [ ] Música: probar SmartTube en modo audio o un cliente liviano compatible con Android 7.

### Fase 4 — Mantenimiento
- [ ] `scripts/mantenimiento.sh` desde la PC: limpiar caché de SmartTube, reiniciar, ver memoria.
- [ ] Revisar una vez por mes si hay SmartTube nuevo (o confiar en su autoactualización).

### Opcional (más adelante, con riesgo)
Instalar **LibreELEC** (Kodi puro sobre Linux) con el *rk322x multitool* de la comunidad: aprovecha
mucho mejor el hardware para videos locales, pero pierde SmartTube y flashear la eMMC puede dejar la caja
inservible. Solo si Android queda corto.

## 4. Archivos de esta carpeta
- `PLAN.md` — este documento.
- `apks/SmartTube_stable_32.80_armeabi-v7a.apk` — versión nueva, sin instalar todavía.
- `scripts/fase1_youtube.sh`, `scripts/fase2_optimizar.sh`, `scripts/revertir.sh`, `scripts/mantenimiento.sh` — preparados, **no ejecutados**.
- `captura_*.png` — capturas del diagnóstico (la de video muestra el spinner infinito).
