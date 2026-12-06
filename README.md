# Maquinita — un TV box barato convertido en centro multimedia

Software hecho a medida para **un TV box genérico "MX10"**: un launcher liviano que se maneja
con el mando, un explorador de archivos, un reproductor, un lector de documentos y un **espejo de
pantalla propio** para ver el celular en la tele (con sonido), porque el Miracast de fábrica no
funcionaba.

Todo está escrito en Java "a mano", sin librerías ni Gradle, para que pese poco y vaya fluido en
un aparato con 1 GB de RAM.

> ⚠️ **Aviso importante:** esto se hizo y se probó **solamente en el equipo descrito abajo**.
> No sé si funciona bien en otro TV box, aunque sea de la misma marca o tenga el mismo nombre:
> estos aparatos cambian de placa y de ROM sin aviso. Si lo probás en otro equipo, hacelo
> bajo tu responsabilidad y tené a mano cómo volver atrás (`scripts/revertir.sh`).

## El equipo exacto en el que se probó

| Dato | Lo que dice la caja | Lo que es de verdad |
|---|---|---|
| Modelo | MX10 "Android 14", 8 GB | `ro.product.model=MX10`, placa `rk322x_box` |
| Compilación | — | `MX10-14-202503262108` (userdebug, test-keys) |
| Procesador | — | **Rockchip RK3229**, 4× Cortex-A7 32 bits (armeabi-v7a) |
| GPU | — | Mali-400 MP2 |
| Android | 14 | **Android 7.1.2 (API 25)**: la versión "14" es falsa |
| RAM | 8 GB | **1 GB** (`/proc/meminfo` también miente) |
| Almacenamiento | — | eMMC de ~8 GB (/data de 4,8 GB) |
| Video por hardware | — | H.264, H.265/HEVC y VP9 hasta 4096×2160 |
| Salida | — | HDMI 1280×720 |
| Root | — | sí: `adb root` funciona por ser build userdebug |

El celular con el que se probó el espejo: **Xiaomi REDMI Note 15 (2510DRA23L), Android 15, HyperOS 2**.

Más detalles del diagnóstico inicial en [docs/diagnostico.md](docs/diagnostico.md).

![Pantalla de inicio](docs/capturas/inicio.jpg)

## Descargas

Los APK listos para instalar están en la [última versión publicada (Releases)](https://github.com/ulises47123/maquinita-tvbox/releases/latest):

| Archivo | Dónde va | Qué es |
|---|---|---|
| [**Maquinita.apk**](https://github.com/ulises47123/maquinita-tvbox/releases/latest/download/Maquinita.apk) | TV box | El launcher con todo adentro: pantalla de inicio con 12 temas y 5 disposiciones, **Videos** (videoteca con portadas, "Seguir viendo" y series), **Música** (álbumes, artistas, tapas, sigue sonando en segundo plano), **Archivos** (explorador para copiar, mover y renombrar, con pendrive y tarjeta), lector de PDF/Word/HTML, visor de fotos y el receptor del espejo del celular. Incluye 73 fondos. |
| [**Espejo.apk**](https://github.com/ulises47123/maquinita-tvbox/releases/latest/download/Espejo.apk) | Celular (Android 10 o más nuevo) | Manda la pantalla y el sonido del celular a la tele (el celular se pone en 16:9 y en silencio mientras emite) y trae el **Control remoto**: cruceta, volumen, ⏯ y un teclado para escribir en la tele. |
| [**ayudante.jar**](https://github.com/ulises47123/maquinita-tvbox/releases/latest/download/ayudante.jar) | TV box (con root) | El programita que recibe las teclas del Control remoto y las aprieta en la maquinita. Se instala con `control-ayudante/instalar.sh`. |

Apps de otros que se usan junto con la Maquinita (no están en este repositorio, bajalas de su sitio
oficial): [SmartTube](https://github.com/yuliskov/SmartTube) para YouTube y
[LocalSend](https://github.com/localsend/localsend) para pasar archivos desde el celular.

## Qué hay en el repositorio

```
launcher/         App de la tele (com.maquinita.launcher)
  Principal         launcher: 12 temas, 5 disposiciones, íconos generados en el aparato con la paleta de cada tema
  Videoteca         videos como centro multimedia: portadas, Seguir viendo, series por carpeta
  Musica / Sonando  música: álbumes, artistas, tapas y colores de la tapa; suena en segundo plano
  Explorador        archivos: copiar, mover, renombrar, borrar, espacio libre, USB/SD
  Copiando          servicio que mantiene viva una copia larga (copia segura a .parcial)
  Reproductor       video con decodificación por hardware
  Visor / Lector    imágenes / PDF, docx, HTML y texto
  EspejoServicio    espera al celular (TCP 47000, búsqueda por UDP 47001)
  Espejo            muestra la pantalla y el sonido del celular
espejo-celular/   App del celular (com.maquinita.espejo): espejo de pantalla y control remoto
control-ayudante/ Ayudante que aprieta las teclas en la maquinita (corre como root con app_process)
scripts/          Ajustes del TV box por adb (zram, densidad, limpieza) y cómo revertirlos
control/          Borrador viejo: control desde la PC por adb (sin terminar, reemplazado por control-ayudante)
control-android/  Borrador viejo: control desde el celular por adb (sin terminar, reemplazado)
docs/             Diagnóstico del aparato, capturas y origen de cada fondo
```

El explorador, el reproductor y el lector corren en un proceso aparte (`:video`), y el espejo en
otro (`:espejo`): si uno se cuelga, el launcher sigue andando.

| Videos | Una serie |
|---|---|
| ![Videos](docs/capturas/videos.jpg) | ![Serie](docs/capturas/series.jpg) |

Los íconos se dibujan en el aparato con la paleta de cada tema:

![Temas 1](docs/capturas/temas_1.jpg)
![Temas 2](docs/capturas/temas_2.jpg)
![Temas 3](docs/capturas/temas_3.jpg)

## El espejo del celular

- El celular captura la pantalla (MediaProjection), la comprime en H.264 por hardware
  (máx. 1280×720, 4 Mbps, 30 fps) y la manda por TCP. El sonido va aparte (AudioPlaybackCapture,
  PCM 48 kHz estéreo).
- La tele la decodifica por hardware directo a la pantalla: usa ~9 MB de RAM y ~12 % de CPU.
- Protocolo: paquetes `[tipo:1][largo:4][pts:8][datos]`
  (0 = configuración de video, 1 = cuadro H.264, 2 = configuración de audio, 3 = PCM).
- Al emitir, el celular queda en silencio y vuelve a su volumen al detener.
- Para que la imagen llene la tele, el celular se pone en 16:9 mientras emite (como `wm size`)
  y vuelve a su tamaño al cortar. Eso necesita un permiso que se da **una sola vez** por adb:

  ```
  adb shell pm grant com.maquinita.espejo android.permission.WRITE_SECURE_SETTINGS
  ```
- En la tele, el **OK** del mando alterna entre "pantalla llena" y "ver todo"; **Atrás** corta.
- Al pedir permiso para grabar la pantalla hay que elegir **"Pantalla completa"**
  (con "una app" la imagen se congela).
- Requiere Android 10 o más nuevo en el celular, y los dos en la misma red.

## El control remoto desde el celular

La app del celular tiene una pantalla **Control remoto**: cruceta, OK (OK largo = pulsación larga),
Atrás, Inicio, Menú, volumen, silencio, ⏪ ⏯ ⏩ y un campo para **escribir en la tele** (buscar en
YouTube, nombrar carpetas…). Las flechas se repiten si se mantienen apretadas y los botones de
volumen del celular manejan el volumen de la tele mientras esa pantalla está abierta.

Una app común de Android no puede apretar teclas en otras apps, así que en la maquinita corre un
**ayudante** (`control-ayudante/`): un programa Java chiquito que init arranca como root con
`app_process` en cada encendido. Escucha en TCP 47002 órdenes de texto (`K 19` = tecla,
`L 23` = pulsación larga, `T hola` = escribir, `P` = ¿estás?) y las inyecta con `InputManager`.
Solo acepta conexiones de la red local.

```bash
bash control-ayudante/compilar.sh
bash control-ayudante/instalar.sh     # necesita adb root; agrega el servicio maq_control a init
```

## Cómo compilar

Hace falta el Android SDK (build-tools 35 y la plataforma android-34), un JDK 17 o más nuevo y
Python. En Windows se usa con Git Bash.

```bash
export ANDROID_HOME=/ruta/al/sdk     # o creá rutas.local.sh con ANDROID_HOME y JDK
bash launcher/compilar.sh             # → launcher/Maquinita.apk
bash espejo-celular/compilar.sh       # → espejo-celular/Espejo.apk
```

La primera vez cada script crea su propia firma (`firma.jks`), que no se sube al repositorio.
Ojo: un APK firmado con otra firma no se instala encima de los de Releases; hay que desinstalar
primero. El origen de los fondos está en [launcher/assets/fondos/LEEME.md](launcher/assets/fondos/LEEME.md).

## Cómo instalar en el TV box

```bash
adb connect IP-DEL-TVBOX:5555
adb install -r Maquinita.apk
adb shell input keyevent KEYCODE_HOME    # elegir Maquinita como pantalla de inicio
```

Los scripts de `scripts/` usan la IP de la variable `MAQUINITA_IP`. Cambian ajustes del sistema
con root: leelos antes de ejecutarlos.

## Licencia

MIT: ver [LICENSE](LICENSE).
