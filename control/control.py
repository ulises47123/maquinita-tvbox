# -*- coding: utf-8 -*-
"""Control remoto por ADB para un TV box Android (Windows, tkinter).

Uso: python control.py   (o iniciar.bat, que lo abre sin consola).
Todos los comandos van por `adb -s IP:5555` para no tocar otros dispositivos.
Sin dependencias externas. Pillow es opcional (solo mejora la vista previa).
"""

import base64
import io
import json
import math
import os
import queue
import re
import shutil
import struct
import subprocess
import threading
import time
import tkinter as tk
from tkinter import messagebox, simpledialog

try:  # Pillow es opcional: si no está, la vista usa tkinter.PhotoImage
    from PIL import Image, ImageTk
    PIL_DISPONIBLE = True
except ImportError:
    PIL_DISPONIBLE = False


CARPETA = os.path.dirname(os.path.abspath(__file__))
ARCHIVO_CONFIG = os.path.join(CARPETA, "config.json")
PUERTO = 5555
TIMEOUT = 5                      # segundos máximos por comando adb
FLAGS_SIN_CONSOLA = getattr(subprocess, "CREATE_NO_WINDOW", 0)
ADB_RESPALDO = r"C:\Users\Usuario\Android\sdk\platform-tools\adb.exe"
VISTA_ANCHO, VISTA_ALTO = 640, 360
INTERVALO_CAPTURA = 1.5          # segundos entre capturas de la vista previa
INTERVALO_ESTADO = 8000          # milisegundos entre chequeos de conexión
INTERVALO_VOLUMEN = 30           # segundos entre lecturas de volumen

FONDO = "#0B0B12"
PANEL = "#15151F"
BOTON = "#1F1F2E"
BOTON_ACTIVO = "#2B2B40"
CIAN = "#2BF3FF"
ROSA = "#FF2BD6"
TEXTO = "#E8E8F0"
GRIS = "#7A7A90"
ROJO = "#FF5577"
VERDE = "#5CFFA0"

FUENTE_BASE = ("Segoe UI", 10)
FUENTE_BOTON = ("Segoe UI", 11, "bold")
FUENTE_CHICA = ("Segoe UI", 9, "bold")
FUENTE_GRANDE = ("Segoe UI", 16, "bold")
FUENTE_TITULO = ("Segoe UI", 12, "bold")

CARACTERES_ESPECIALES = set("\\\"'`$&|;<>()*?[]{}#~!^%")


# ---------------------------------------------------------------------------
# Funciones puras (sin tkinter): fáciles de probar sin abrir la ventana
# ---------------------------------------------------------------------------

def ip_valida(texto):
    """True si el texto tiene formato IPv4 a.b.c.d (cada parte entre 0 y 255)."""
    partes = texto.split(".")
    if len(partes) != 4:
        return False
    for parte in partes:
        if not re.fullmatch(r"[0-9]{1,3}", parte) or int(parte) > 255:
            return False
    return True


def cargar_ip():
    """Lee la IP guardada en config.json. Devuelve '' si no hay o no es válida."""
    try:
        with open(ARCHIVO_CONFIG, encoding="utf-8") as archivo:
            ip = json.load(archivo).get("ip", "")
    except (OSError, ValueError, AttributeError):
        return ""
    return ip if ip_valida(ip) else ""


def guardar_ip(ip):
    with open(ARCHIVO_CONFIG, "w", encoding="utf-8") as archivo:
        json.dump({"ip": ip}, archivo, indent=2)


def dispositivo(ip):
    return f"{ip}:{PUERTO}"


def escapar_texto_input(texto):
    """Prepara un texto para `input text` en el shell de Android.

    Los espacios pasan a %s (así los interpreta `input`), y los caracteres
    especiales del shell se escapan con barra invertida. Los saltos de línea
    se descartan. Los acentos y ñ pueden no escribirse: `input text` solo
    maneja bien ASCII en muchos aparatos.
    """
    partes = []
    for caracter in texto:
        if caracter == " ":
            partes.append("%s")
        elif caracter in CARACTERES_ESPECIALES:
            partes.append("\\" + caracter)
        elif caracter in "\r\n\t":
            continue
        else:
            partes.append(caracter)
    return "".join(partes)


def parsear_wm_size(texto):
    """Devuelve (ancho, alto) reales. Si hay 'Override size' se usa ese, que es el vigente."""
    m = re.search(r"Override size:\s*(\d+)x(\d+)", texto) or re.search(
        r"Physical size:\s*(\d+)x(\d+)", texto)
    if not m:
        return None
    return int(m.group(1)), int(m.group(2))


def parsear_volumen_media(texto):
    """Lee 'volume is 10 in range [0..15]' de `media volume --get`. Devuelve (actual, máximo) o None."""
    m = re.search(r"volume is (\d+) in range \[(\d+)\.\.(\d+)\]", texto)
    if not m:
        return None
    return int(m.group(1)), int(m.group(3))


def parsear_volumen_dumpsys(texto):
    """Lee el volumen de STREAM_MUSIC en `dumpsys audio`. Devuelve (actual, máximo) o None."""
    inicio = texto.find("STREAM_MUSIC")
    if inicio < 0:
        return None
    fin = texto.find("- STREAM", inicio + 1)
    bloque = texto[inicio:fin] if fin > 0 else texto[inicio:inicio + 800]
    maximo = re.search(r"Max:\s*(\d+)", bloque)
    actual = re.search(r"Current:[^\n]*?:\s*(\d+)", bloque)
    if not maximo or not actual:
        return None
    return int(actual.group(1)), int(maximo.group(1))


def leer_dimensiones_png(datos):
    """Devuelve (ancho, alto) leyendo el encabezado IHDR de un PNG, o None."""
    if len(datos) < 24 or datos[:8] != b"\x89PNG\r\n\x1a\n":
        return None
    return struct.unpack(">II", datos[16:24])


def calcular_factor_subsample(ancho, alto, max_ancho=VISTA_ANCHO, max_alto=VISTA_ALTO):
    """Factor entero para que la imagen quepa en max_ancho x max_alto (tkinter sin Pillow)."""
    return max(1, math.ceil(ancho / max_ancho), math.ceil(alto / max_alto))


def mapear_a_real(x, y, vista_ancho, vista_alto, real_ancho, real_alto):
    """Convierte un punto de la vista previa a coordenadas reales del TV."""
    if vista_ancho <= 0 or vista_alto <= 0:
        return None
    rx = min(max(round(x * real_ancho / vista_ancho), 0), real_ancho - 1)
    ry = min(max(round(y * real_alto / vista_alto), 0), real_alto - 1)
    return rx, ry


# ---------------------------------------------------------------------------
# Llamadas a adb (siempre con timeout y sin ventana de consola)
# ---------------------------------------------------------------------------

def ruta_adb():
    encontrado = shutil.which("adb")
    if encontrado:
        return encontrado
    if os.path.exists(ADB_RESPALDO):
        return ADB_RESPALDO
    return "adb"


def ejecutar_adb(args, binario=False):
    """Ejecuta adb con timeout. Devuelve (ok, salida, error); salida es bytes si binario=True."""
    vacio = b"" if binario else ""
    try:
        resultado = subprocess.run(
            [ruta_adb()] + list(args),
            capture_output=True,
            stdin=subprocess.DEVNULL,
            timeout=TIMEOUT,
            creationflags=FLAGS_SIN_CONSOLA,
        )
    except subprocess.TimeoutExpired:
        return False, vacio, "Tiempo de espera agotado"
    except OSError as exc:
        return False, vacio, f"No se pudo ejecutar adb: {exc}"
    salida = resultado.stdout if binario else resultado.stdout.decode("utf-8", errors="replace")
    error = resultado.stderr.decode("utf-8", errors="replace").strip()
    return resultado.returncode == 0, salida, error


def adb_dispositivo(ip, *args):
    return ejecutar_adb(["-s", dispositivo(ip)] + list(args))


def consultar_conexion(ip):
    """True si `adb devices` lista la IP:5555 en estado 'device'."""
    ok, salida, _ = ejecutar_adb(["devices"])
    if not ok:
        return False
    for linea in salida.splitlines():
        partes = linea.split()
        if len(partes) >= 2 and partes[0] == dispositivo(ip) and partes[1] == "device":
            return True
    return False


def leer_volumen(ip):
    """Volumen de música (actual, máximo) o None si el aparato no lo informa. Solo lectura."""
    _, salida, _ = adb_dispositivo(ip, "shell", "media volume --stream 3 --get")
    volumen = parsear_volumen_media(salida)
    if volumen is None:
        _, salida, _ = adb_dispositivo(ip, "shell", "dumpsys audio")
        volumen = parsear_volumen_dumpsys(salida)
    return volumen


# Tareas: se ejecutan en el hilo trabajador. Todas devuelven (ok, datos, mensaje).

def tarea_conectar(ip):
    _, salida, error = ejecutar_adb(["connect", dispositivo(ip)])
    conectado = consultar_conexion(ip)
    return True, conectado, (salida or error).strip() or "Sin respuesta de adb"


def tarea_desconectar(ip):
    ok, salida, error = ejecutar_adb(["disconnect", dispositivo(ip)])
    return ok, None, error


def tarea_estado(ip, leer):
    conectado = consultar_conexion(ip)
    volumen = leer_volumen(ip) if (conectado and leer) else None
    return True, (conectado, volumen, leer), ""


def tarea_info(ip):
    _, salida, _ = adb_dispositivo(ip, "shell", "wm size")
    return True, parsear_wm_size(salida), ""


def tarea_volumen(ip):
    return True, leer_volumen(ip), ""


def tarea_shell(ip, comando):
    return adb_dispositivo(ip, "shell", comando)


def tarea_abrir_app(ip, paquete):
    """Abre una app con monkey: primero LEANBACK_LAUNCHER y, si falla, LAUNCHER."""
    for categoria in ("LEANBACK_LAUNCHER", "LAUNCHER"):
        _, salida, _ = adb_dispositivo(
            ip, "shell", f"monkey -p {paquete} -c android.intent.category.{categoria} 1")
        if "Events injected: 1" in salida:
            return True, None, "Abierta"
    return False, None, "monkey no pudo abrirla"


def tarea_reiniciar(ip):
    return adb_dispositivo(ip, "reboot")


# ---------------------------------------------------------------------------
# Interfaz
# ---------------------------------------------------------------------------

class ControlRemoto:
    def __init__(self, raiz):
        self.raiz = raiz
        self.ip = cargar_ip()
        self.conectado = False
        self.dimensiones_reales = None     # (ancho, alto) según wm size
        self.parar = threading.Event()
        self.cola_trabajos = queue.Queue()
        self.resultados = queue.Queue()    # (callback, resultado): se ejecutan en el hilo de tkinter
        self._ver_pantalla = False         # lo leen los hilos; la casilla se toca solo en tkinter
        self._chequeo_en_curso = False
        self._pedir_volumen = False
        self._ultimo_volumen = 0.0
        self._foto = None
        self._dims_captura = None          # tamaño real de la última captura PNG
        self._vista_tam = (0, 0)
        self._arrastre = None
        self._construir_ui()
        self._vincular_teclas()
        threading.Thread(target=self._bucle_trabajos, daemon=True).start()
        threading.Thread(target=self._bucle_pantalla, daemon=True).start()
        self.raiz.protocol("WM_DELETE_WINDOW", self._cerrar)
        self.raiz.after(40, self._bombear)
        self.raiz.after(200, self._inicio)
        self.raiz.after(INTERVALO_ESTADO, self._chequeo_periodico)

    # ----- hilos y cola de resultados -----

    def _encolar(self, funcion, *args, al_terminar=None):
        self.cola_trabajos.put((funcion, args, al_terminar))

    def _bucle_trabajos(self):
        while not self.parar.is_set():
            try:
                funcion, args, al_terminar = self.cola_trabajos.get(timeout=0.2)
            except queue.Empty:
                continue
            try:
                resultado = funcion(*args)
            except Exception as exc:  # un error inesperado no debe matar el hilo
                resultado = (False, None, f"Error interno: {exc}")
            if al_terminar is not None:
                self.resultados.put((al_terminar, resultado))

    def _bombear(self):
        """Corre en tkinter: ejecuta los callbacks que dejaron los hilos."""
        while True:
            try:
                callback, resultado = self.resultados.get_nowait()
            except queue.Empty:
                break
            try:
                callback(resultado)
            except Exception as exc:
                self._estado(f"Error interno: {exc}", ROJO)
        if not self.parar.is_set():
            self.raiz.after(40, self._bombear)

    def _bucle_pantalla(self):
        """Hilo aparte: captura la pantalla del TV solo mientras 'Ver pantalla' está activo."""
        ultimo = 0.0
        while not self.parar.is_set():
            if self._ver_pantalla and self.conectado and self.ip and \
                    time.time() - ultimo >= INTERVALO_CAPTURA:
                ultimo = time.time()
                ok, png, error = ejecutar_adb(
                    ["-s", dispositivo(self.ip), "exec-out", "screencap", "-p"], binario=True)
                self.resultados.put((self._mostrar_captura, (ok, png, error)))
            time.sleep(0.2)

    # ----- construcción de la interfaz -----

    def _boton(self, padre, texto, comando, color=CIAN, ancho=None, alto=None, fuente=FUENTE_BOTON):
        opciones = dict(
            text=texto, command=comando, bg=BOTON, fg=color,
            activebackground=BOTON_ACTIVO, activeforeground=ROSA,
            relief="flat", bd=0, highlightthickness=2,
            highlightbackground=color, highlightcolor=color,
            font=fuente, cursor="hand2", takefocus=0,
        )
        if ancho:
            opciones["width"] = ancho
        if alto:
            opciones["height"] = alto
        boton = tk.Button(padre, **opciones)
        # Al tocar un botón el foco vuelve a la ventana, así las teclas de la PC siguen funcionando
        boton.bind("<Button-1>", lambda _e: self.raiz.focus_set(), add="+")
        return boton

    def _fila(self, padre, botones, ancho=8, fuente=FUENTE_BOTON):
        fila = tk.Frame(padre, bg=FONDO)
        fila.pack(pady=3)
        for texto, comando, color in botones:
            self._boton(fila, texto, comando, color, ancho=ancho, fuente=fuente).pack(side="left", padx=3)
        return fila

    def _titulo(self, padre, texto):
        tk.Label(padre, text=texto.upper(), bg=FONDO, fg=GRIS, font=FUENTE_CHICA).pack(pady=(10, 2))

    def _construir_ui(self):
        r = self.raiz
        r.title("Control remoto - TV box")
        r.configure(bg=FONDO)

        barra = tk.Frame(r, bg=PANEL)
        barra.pack(fill="x")
        self.lbl_conexion = tk.Label(barra, text="● Desconectado", bg=PANEL, fg=ROJO, font=FUENTE_TITULO)
        self.lbl_conexion.pack(side="left", padx=12, pady=8)
        self._boton(barra, "Cambiar IP", self.cambiar_ip, ROSA, fuente=FUENTE_CHICA).pack(side="right", padx=6, pady=6)
        self._boton(barra, "Reconectar", self.reconectar, CIAN, fuente=FUENTE_CHICA).pack(side="right", padx=6, pady=6)

        self.lbl_mensaje = tk.Label(r, text="", bg=PANEL, fg=TEXTO, font=FUENTE_BASE, anchor="w")
        self.lbl_mensaje.pack(side="bottom", fill="x", ipady=4, padx=0)

        cuerpo = tk.Frame(r, bg=FONDO)
        cuerpo.pack(padx=12, pady=10)
        izq = tk.Frame(cuerpo, bg=FONDO)
        izq.grid(row=0, column=0, sticky="n", padx=10)
        der = tk.Frame(cuerpo, bg=FONDO)
        der.grid(row=0, column=1, sticky="n", padx=10)

        # ----- columna izquierda: controles -----
        self._titulo(izq, "Navegación")
        cruz = tk.Frame(izq, bg=FONDO)
        cruz.pack()
        self._boton(cruz, "↑", lambda: self.tecla("KEYCODE_DPAD_UP"), CIAN, ancho=5, alto=2,
                    fuente=FUENTE_GRANDE).grid(row=0, column=1, padx=4, pady=4)
        self._boton(cruz, "←", lambda: self.tecla("KEYCODE_DPAD_LEFT"), CIAN, ancho=5, alto=2,
                    fuente=FUENTE_GRANDE).grid(row=1, column=0, padx=4, pady=4)
        self._boton(cruz, "OK", lambda: self.tecla("KEYCODE_DPAD_CENTER"), ROSA, ancho=5, alto=2,
                    fuente=FUENTE_GRANDE).grid(row=1, column=1, padx=4, pady=4)
        self._boton(cruz, "→", lambda: self.tecla("KEYCODE_DPAD_RIGHT"), CIAN, ancho=5, alto=2,
                    fuente=FUENTE_GRANDE).grid(row=1, column=2, padx=4, pady=4)
        self._boton(cruz, "↓", lambda: self.tecla("KEYCODE_DPAD_DOWN"), CIAN, ancho=5, alto=2,
                    fuente=FUENTE_GRANDE).grid(row=2, column=1, padx=4, pady=4)

        self._titulo(izq, "Teclas")
        self._fila(izq, [
            ("Atrás", lambda: self.tecla("KEYCODE_BACK"), CIAN),
            ("Inicio", lambda: self.tecla("KEYCODE_HOME"), CIAN),
            ("Menú", lambda: self.tecla("KEYCODE_MENU"), CIAN),
            ("Recientes", lambda: self.tecla("KEYCODE_APP_SWITCH"), CIAN),
        ], ancho=8, fuente=FUENTE_CHICA)

        self._titulo(izq, "Volumen")
        self._fila(izq, [
            ("Vol +", lambda: self.volumen("KEYCODE_VOLUME_UP"), CIAN),
            ("Vol −", lambda: self.volumen("KEYCODE_VOLUME_DOWN"), CIAN),
            ("Silencio", lambda: self.volumen("KEYCODE_VOLUME_MUTE"), ROSA),
        ], ancho=8, fuente=FUENTE_CHICA)
        self.lbl_volumen = tk.Label(izq, text="", bg=FONDO, fg=VERDE, font=FUENTE_BASE)
        self.lbl_volumen.pack(pady=2)

        self._titulo(izq, "Multimedia")
        self._fila(izq, [
            ("Anterior", lambda: self.tecla("KEYCODE_MEDIA_PREVIOUS"), CIAN),
            ("Play/Pausa", lambda: self.tecla("KEYCODE_MEDIA_PLAY_PAUSE"), ROSA),
            ("Siguiente", lambda: self.tecla("KEYCODE_MEDIA_NEXT"), CIAN),
        ], ancho=8, fuente=FUENTE_CHICA)
        self._fila(izq, [
            ("« Retroceder", lambda: self.tecla("KEYCODE_MEDIA_REWIND"), CIAN),
            ("Adelantar »", lambda: self.tecla("KEYCODE_MEDIA_FAST_FORWARD"), CIAN),
        ], ancho=12, fuente=FUENTE_CHICA)

        self._titulo(izq, "Aparato")
        self._fila(izq, [
            ("Pantalla on/off", lambda: self.tecla("KEYCODE_POWER"), CIAN),
            ("Reiniciar aparato", self.reiniciar, ROJO),
        ], ancho=16, fuente=FUENTE_CHICA)

        # ----- columna derecha: vista previa, texto y accesos -----
        self._titulo(der, "Pantalla del TV")
        fila_vista = tk.Frame(der, bg=FONDO)
        fila_vista.pack(fill="x")
        self.var_pantalla = tk.BooleanVar(value=False)
        casilla = tk.Checkbutton(
            fila_vista, text="Ver pantalla", variable=self.var_pantalla,
            command=self._al_cambiar_pantalla, bg=FONDO, fg=CIAN, selectcolor=PANEL,
            activebackground=FONDO, activeforeground=CIAN, font=FUENTE_BOTON, takefocus=0)
        casilla.pack(side="left")
        casilla.bind("<Button-1>", lambda _e: self.raiz.focus_set(), add="+")
        tk.Label(fila_vista, text="Clic = tocar  ·  arrastrar = deslizar", bg=FONDO, fg=GRIS,
                 font=FUENTE_BASE).pack(side="right")

        self.canvas = tk.Canvas(der, width=VISTA_ANCHO, height=VISTA_ALTO, bg="#000000",
                                highlightthickness=2, highlightbackground=CIAN, highlightcolor=ROSA)
        self.canvas.pack(pady=4)
        self.canvas.bind("<ButtonPress-1>", self._pulsar_vista)
        self.canvas.bind("<ButtonRelease-1>", self._soltar_vista)
        self._mostrar_placeholder()

        self._titulo(der, "Escribir texto")
        fila_texto = tk.Frame(der, bg=FONDO)
        fila_texto.pack(fill="x")
        self.entrada = tk.Entry(fila_texto, width=34, bg=BOTON, fg=TEXTO, insertbackground=CIAN,
                                relief="flat", font=FUENTE_BASE, highlightthickness=1,
                                highlightbackground=CIAN, highlightcolor=ROSA)
        self.entrada.pack(side="left", ipady=5, padx=(0, 6))
        self.entrada.bind("<Return>", self.enviar_texto)
        self._boton(fila_texto, "Enviar", self.enviar_texto, CIAN, fuente=FUENTE_CHICA).pack(side="left", padx=3)
        self._boton(fila_texto, "Borrar", lambda: self.tecla("KEYCODE_DEL"), ROSA, fuente=FUENTE_CHICA).pack(side="left", padx=3)

        self._titulo(der, "Accesos rápidos")
        self._fila(der, [
            ("YouTube", lambda: self.abrir_app("org.smarttube.stable", "YouTube"), ROSA),
            ("Launcher", lambda: self.tecla("KEYCODE_HOME"), CIAN),
            ("Ajustes", lambda: self.abrir_app("com.android.tv.settings", "Ajustes"), CIAN),
        ], ancho=12, fuente=FUENTE_CHICA)

        self._pintar_conexion()
        r.focus_set()

    def _vincular_teclas(self):
        """Teclado de la PC: flechas, Enter, Atrás, volumen, Espacio, etc."""
        mapa = {
            "<Up>": lambda: self.tecla("KEYCODE_DPAD_UP"),
            "<Down>": lambda: self.tecla("KEYCODE_DPAD_DOWN"),
            "<Left>": lambda: self.tecla("KEYCODE_DPAD_LEFT"),
            "<Right>": lambda: self.tecla("KEYCODE_DPAD_RIGHT"),
            "<Return>": lambda: self.tecla("KEYCODE_DPAD_CENTER"),
            "<KP_Enter>": lambda: self.tecla("KEYCODE_DPAD_CENTER"),
            "<BackSpace>": lambda: self.tecla("KEYCODE_BACK"),
            "<Escape>": lambda: self.tecla("KEYCODE_BACK"),
            "<Home>": lambda: self.tecla("KEYCODE_HOME"),
            "<plus>": lambda: self.volumen("KEYCODE_VOLUME_UP"),
            "<equal>": lambda: self.volumen("KEYCODE_VOLUME_UP"),
            "<KP_Add>": lambda: self.volumen("KEYCODE_VOLUME_UP"),
            "<minus>": lambda: self.volumen("KEYCODE_VOLUME_DOWN"),
            "<KP_Subtract>": lambda: self.volumen("KEYCODE_VOLUME_DOWN"),
            "<m>": lambda: self.volumen("KEYCODE_VOLUME_MUTE"),
            "<M>": lambda: self.volumen("KEYCODE_VOLUME_MUTE"),
            "<space>": lambda: self.tecla("KEYCODE_MEDIA_PLAY_PAUSE"),
        }
        for secuencia, accion in mapa.items():
            self.raiz.bind(secuencia, self._tecla_pc(accion))

    def _tecla_pc(self, accion):
        def manejar(_evento):
            if self._escribiendo():
                return  # con el cursor en el cuadro de texto, las teclas escriben
            accion()
        return manejar

    def _escribiendo(self):
        try:
            return isinstance(self.raiz.focus_get(), tk.Entry)
        except (KeyError, tk.TclError):
            return False

    # ----- estado en pantalla -----

    def _estado(self, texto, color=TEXTO):
        self.lbl_mensaje.config(text=texto, fg=color)

    def _pintar_conexion(self):
        if self.conectado:
            self.lbl_conexion.config(text=f"● Conectado a {self.ip}", fg=VERDE)
        else:
            self.lbl_conexion.config(text="● Desconectado", fg=ROJO)

    def _mostrar_volumen(self, volumen):
        if volumen:
            self.lbl_volumen.config(text=f"Volumen música: {volumen[0]} / {volumen[1]}")
        else:
            self.lbl_volumen.config(text="")

    # ----- IP y conexión -----

    def _inicio(self):
        if self.ip:
            self.reconectar()
        elif self.pedir_ip():
            self.reconectar()
        else:
            self._cerrar()  # primera vez y el usuario canceló: no hay aparato que controlar

    def pedir_ip(self):
        """Diálogo con validación de formato. Guarda la IP en config.json. True si se guardó."""
        sugerida = self.ip
        while True:
            valor = simpledialog.askstring(
                "Dirección IP", "IP del TV box (por ejemplo 192.168.18.26):",
                initialvalue=sugerida, parent=self.raiz)
            if valor is None:
                return False
            valor = valor.strip()
            if ip_valida(valor):
                break
            messagebox.showerror(
                "IP no válida",
                f"«{valor}» no es una dirección IPv4 válida.\nEscribila así: 192.168.0.10",
                parent=self.raiz)
            sugerida = valor
        anterior = self.ip
        self.ip = valor
        try:
            guardar_ip(valor)
        except OSError as exc:
            self._estado(f"No se pudo guardar la IP: {exc}", ROJO)
        if anterior and anterior != valor:
            self._encolar(tarea_desconectar, anterior)
        return True

    def cambiar_ip(self):
        if self.pedir_ip():
            self.reconectar()

    def reconectar(self):
        if not self.ip:
            self.cambiar_ip()
            return
        self._estado(f"Conectando a {self.ip}...", GRIS)
        self._encolar(tarea_conectar, self.ip, al_terminar=self._al_conectar)

    def _al_conectar(self, resultado):
        ok, conectado, mensaje = resultado
        self.conectado = bool(ok and conectado)
        self._pintar_conexion()
        if self.conectado:
            self._estado(f"Conectado a {self.ip}", VERDE)
            self._encolar(tarea_info, self.ip, al_terminar=self._al_info)
            self._pedir_volumen = True
        else:
            self._mostrar_volumen(None)
            self._estado(f"No se pudo conectar a {self.ip}. {mensaje}", ROJO)

    def _al_info(self, resultado):
        ok, dimensiones, _ = resultado
        if ok and dimensiones:
            self.dimensiones_reales = dimensiones
        else:
            self.dimensiones_reales = None

    def _chequeo_periodico(self):
        """Cada pocos segundos revisa si el aparato sigue conectado (y el volumen, de vez en cuando)."""
        if self.parar.is_set():
            return
        if self.ip and not self._chequeo_en_curso:
            ahora = time.time()
            leer = self.conectado and (self._pedir_volumen or ahora - self._ultimo_volumen >= INTERVALO_VOLUMEN)
            if leer:
                self._ultimo_volumen = ahora
                self._pedir_volumen = False
            self._chequeo_en_curso = True
            self._encolar(tarea_estado, self.ip, leer,
                          al_terminar=lambda r, l=leer: self._al_estado(r, l))
        self.raiz.after(INTERVALO_ESTADO, self._chequeo_periodico)

    def _al_estado(self, resultado, leyo_volumen):
        self._chequeo_en_curso = False
        ok, datos, _ = resultado
        if not ok:
            return
        conectado, volumen, _ = datos
        cambio = conectado != self.conectado
        self.conectado = conectado
        self._pintar_conexion()
        if not conectado:
            self._mostrar_volumen(None)
        elif leyo_volumen:
            self._mostrar_volumen(volumen)
        if cambio and conectado:
            self._encolar(tarea_info, self.ip, al_terminar=self._al_info)

    def reiniciar(self):
        if not messagebox.askyesno("Reiniciar aparato",
                                   "¿Reiniciar el TV box ahora?\nSe cortará la conexión y hay que reconectar después.",
                                   parent=self.raiz):
            return
        if not self.ip:
            self.cambiar_ip()
            return
        self._encolar(tarea_reiniciar, self.ip, al_terminar=self._al_reinicio)
        self._estado("Reiniciando el aparato...", ROSA)

    def _al_reinicio(self, resultado):
        ok, _, error = resultado
        self.conectado = False
        self._pintar_conexion()
        if ok:
            self._estado("Reinicio enviado. Esperá y tocá «Reconectar».", VERDE)
        else:
            self._estado(f"No se pudo reiniciar: {error}", ROJO)

    # ----- envío de comandos -----

    def enviar(self, comando, al_terminar=None):
        if not self.conectado or not self.ip:
            self._estado("Sin conexión: tocá «Reconectar».", ROJO)
            return
        self._encolar(tarea_shell, self.ip, comando, al_terminar=al_terminar or self._al_comando)

    def _al_comando(self, resultado):
        ok, _, error = resultado
        if not ok:
            self._estado(f"Error: {error or 'el comando falló'}", ROJO)

    def tecla(self, codigo):
        self.enviar(f"input keyevent {codigo}")

    def volumen(self, codigo):
        self.enviar(f"input keyevent {codigo}", al_terminar=self._al_volumen_tecla)

    def _al_volumen_tecla(self, resultado):
        self._al_comando(resultado)
        if resultado[0] and self.conectado:
            self._encolar(tarea_volumen, self.ip, al_terminar=self._al_volumen)

    def _al_volumen(self, resultado):
        ok, volumen, _ = resultado
        if ok:
            self._mostrar_volumen(volumen)

    def abrir_app(self, paquete, nombre):
        if not self.conectado or not self.ip:
            self._estado("Sin conexión: tocá «Reconectar».", ROJO)
            return
        def al_terminar(resultado):
            ok, _, error = resultado
            if ok:
                self._estado(f"{nombre} abierta", VERDE)
            else:
                self._estado(f"No se pudo abrir {nombre}: {error}", ROJO)
        self._encolar(tarea_abrir_app, self.ip, paquete, al_terminar=al_terminar)

    def enviar_texto(self, _evento=None):
        texto = self.entrada.get()
        if not texto:
            return "break"
        escapado = escapar_texto_input(texto)
        if escapado:
            self.enviar(f"input text {escapado}")
            self.entrada.delete(0, "end")
        return "break"

    # ----- vista previa de la pantalla -----

    def _al_cambiar_pantalla(self):
        self._ver_pantalla = bool(self.var_pantalla.get())
        if not self._ver_pantalla:
            self._mostrar_placeholder()

    def _mostrar_placeholder(self):
        self.canvas.delete("all")
        self._foto = None
        self._vista_tam = (0, 0)
        self.canvas.config(width=VISTA_ANCHO, height=VISTA_ALTO)
        texto = "Cargando pantalla..." if self._ver_pantalla else "Activá «Ver pantalla» para ver el TV"
        self.canvas.create_text(VISTA_ANCHO // 2, VISTA_ALTO // 2, text=texto, fill=GRIS, font=FUENTE_BASE)

    def _mostrar_captura(self, resultado):
        ok, png, error = resultado
        if not self._ver_pantalla:
            return  # la casilla se desactivó mientras se capturaba
        if not ok or not png:
            self._estado(f"No se pudo capturar la pantalla: {error}", ROJO)
            return
        dims = leer_dimensiones_png(png)
        if dims is None:
            return
        self._dims_captura = dims
        try:
            if PIL_DISPONIBLE:
                imagen = Image.open(io.BytesIO(png)).convert("RGB")
                imagen.thumbnail((VISTA_ANCHO, VISTA_ALTO))
                foto = ImageTk.PhotoImage(imagen)
            else:
                # tkinter 8.6 lee PNG en base64; subsample reduce a ~640x360 con factor entero
                foto = tk.PhotoImage(data=base64.b64encode(png).decode("ascii"))
                factor = calcular_factor_subsample(dims[0], dims[1])
                if factor > 1:
                    foto = foto.subsample(factor)
        except (tk.TclError, OSError) as exc:
            self._estado(f"No se pudo mostrar la captura: {exc}", ROJO)
            return
        self._foto = foto
        self._vista_tam = (foto.width(), foto.height())
        self.canvas.delete("all")
        self.canvas.config(width=foto.width(), height=foto.height())
        self.canvas.create_image(0, 0, anchor="nw", image=foto)

    def _coord_real(self, x, y):
        dims = self.dimensiones_reales or self._dims_captura
        if not dims or self._vista_tam[0] == 0:
            return None
        return mapear_a_real(x, y, self._vista_tam[0], self._vista_tam[1], dims[0], dims[1])

    def _pulsar_vista(self, evento):
        self._arrastre = (evento.x, evento.y)

    def _soltar_vista(self, evento):
        if self._arrastre is None:
            return
        x1, y1 = self._arrastre
        self._arrastre = None
        p1 = self._coord_real(x1, y1)
        p2 = self._coord_real(evento.x, evento.y)
        if p1 is None or p2 is None:
            self._estado("Todavía no hay pantalla o resolución para tocar.", ROJO)
            return
        if math.hypot(evento.x - x1, evento.y - y1) <= 8:
            self.enviar(f"input tap {p1[0]} {p1[1]}")
        else:
            self.enviar(f"input swipe {p1[0]} {p1[1]} {p2[0]} {p2[1]} 300")

    # ----- cierre -----

    def _cerrar(self):
        self.parar.set()
        self.raiz.destroy()


def main():
    raiz = tk.Tk()
    ControlRemoto(raiz)
    raiz.mainloop()


if __name__ == "__main__":
    main()
