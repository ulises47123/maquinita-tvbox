package com.maquinita.control;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Vibrator;
import android.text.InputType;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Pantalla principal: control remoto de la maquinita (TV box) por ADB sobre Wi-Fi. */
public class MainActivity extends Activity {

    static final int CIAN = 0xFF2BF3FF;
    static final int ROSA = 0xFFFF2BD6;
    static final int FONDO = 0xFF0B0B12;
    static final int PANEL = 0xFF15151F;
    static final int BOTON = 0xFF1F1F2E;
    static final int VERDE = 0xFF5CFFA0;
    static final int ROJO = 0xFFFF5577;
    static final int GRIS = 0xFF7A7A90;
    static final int TEXTO = 0xFFE8E8F0;

    static final String PREFS = "maquinita";
    static final String CLAVE_IP = "ip";
    static final String PAQUETE_YOUTUBE = "org.smarttube.stable";
    static final String PAQUETE_AJUSTES = "com.android.tv.settings";
    static final int MAX_PENDIENTES_TECLAS = 6; // evita acumular comandos si se mantiene apretado

    // Códigos de tecla de Android
    static final int KEY_BACK = 4, KEY_HOME = 3, KEY_MENU = 82;
    static final int KEY_VOL_UP = 24, KEY_VOL_DOWN = 25, KEY_MUTE = 164;
    static final int KEY_MEDIA_ANTERIOR = 88, KEY_RETROCEDER = 89, KEY_PLAY_PAUSA = 85;
    static final int KEY_ADELANTAR = 90, KEY_MEDIA_SIGUIENTE = 87;
    static final int KEY_ARRIBA = 19, KEY_ABAJO = 20, KEY_IZQUIERDA = 21, KEY_DERECHA = 22, KEY_OK = 23;
    static final int KEY_DEL = 67, KEY_ENERGIA = 26;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService adb = Executors.newSingleThreadExecutor();
    private final AtomicInteger pendientes = new AtomicInteger(0);

    private SharedPreferences prefs;
    private Vibrator vibrador;
    private String ip;
    private AdbConexion conexion;
    private TextView indicador;
    private TextView estado;
    private EditText campoTexto;
    private boolean conectado = false;

    @Override
    protected void onCreate(Bundle guardado) {
        super.onCreate(guardado);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setBackgroundDrawable(new ColorDrawable(FONDO));
        setTitle("Control Maquinita");
        if (getActionBar() != null) {
            getActionBar().setBackgroundDrawable(new ColorDrawable(PANEL));
        }
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        vibrador = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        ip = prefs.getString(CLAVE_IP, null);
        if (ip != null && !Utiles.ipValida(ip)) {
            ip = null;
        }
        if (ip != null) {
            conexion = new AdbConexion(ip);
        }
        setContentView(construirInterfaz());
        if (ip != null) {
            conectar();
        } else {
            pedirIp();
        }
    }

    @Override
    protected void onDestroy() {
        final AdbConexion viejo = conexion;
        adb.execute(() -> {
            if (viejo != null) {
                viejo.cerrar();
            }
        });
        adb.shutdown();
        super.onDestroy();
    }

    // ----- menú -----

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, "Cambiar IP");
        menu.add(0, 2, 1, "Buscar en la red");
        menu.add(0, 3, 2, "Reconectar");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1:
                pedirIp();
                return true;
            case 2:
                buscarEnRed();
                return true;
            case 3:
                conectar();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    // ----- botones físicos de volumen: controlan la maquinita -----

    @Override
    public boolean onKeyDown(int codigo, KeyEvent evento) {
        if (codigo == KeyEvent.KEYCODE_VOLUME_UP) {
            tecla(KEY_VOL_UP);
            return true;
        }
        if (codigo == KeyEvent.KEYCODE_VOLUME_DOWN) {
            tecla(KEY_VOL_DOWN);
            return true;
        }
        return super.onKeyDown(codigo, evento);
    }

    @Override
    public boolean onKeyUp(int codigo, KeyEvent evento) {
        if (codigo == KeyEvent.KEYCODE_VOLUME_UP || codigo == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return true; // evita que suene el volumen del celular
        }
        return super.onKeyUp(codigo, evento);
    }

    // ----- conexión -----

    /** Conecta en segundo plano con la IP guardada. */
    void conectar() {
        if (conexion == null) {
            pedirIp();
            return;
        }
        mostrarEstado("Conectando a " + ip + "...", GRIS);
        final AdbConexion c = conexion;
        adb.execute(() -> {
            boolean ok = false;
            String error = null;
            try {
                c.conectar();
                ok = true;
            } catch (AdbConexion.AutorizacionRequerida e) {
                error = "El aparato pide autorización (no soportado)";
            } catch (IOException e) {
                error = "No se pudo conectar: " + e.getMessage();
            }
            final boolean fOk = ok;
            final String fError = error;
            ui.post(() -> actualizarConexion(fOk, fError));
        });
    }

    void actualizarConexion(boolean ok, String error) {
        conectado = ok;
        if (ok) {
            indicador.setText("● Conectado a " + ip);
            indicador.setTextColor(VERDE);
            estado.setTextColor(GRIS);
            estado.setText("Listo");
        } else {
            indicador.setText("● Desconectado");
            indicador.setTextColor(ROJO);
            estado.setTextColor(ROJO);
            estado.setText(error == null ? "Sin conexión" : error);
        }
    }

    void mostrarEstado(String texto, int color) {
        estado.setTextColor(color);
        estado.setText(texto);
    }

    /** Envía un comando de shell al aparato. Las teclas se descartan si hay muchos pendientes. */
    void ejecutar(final String comando, final boolean esTecla) {
        if (conexion == null) {
            mostrarEstado("Sin IP: elegí «Cambiar IP» en el menú", ROJO);
            return;
        }
        if (esTecla && pendientes.get() >= MAX_PENDIENTES_TECLAS) {
            return;
        }
        pendientes.incrementAndGet();
        final AdbConexion c = conexion;
        adb.execute(() -> {
            boolean ok = false;
            String error = null;
            try {
                c.ejecutarConReintento(comando);
                ok = true;
            } catch (AdbConexion.AutorizacionRequerida e) {
                error = "El aparato pide autorización (no soportado)";
            } catch (IOException e) {
                error = "Sin conexión con la maquinita";
            } finally {
                pendientes.decrementAndGet();
            }
            final boolean fOk = ok;
            final String fError = error;
            ui.post(() -> actualizarConexion(fOk, fError));
        });
    }

    void tecla(int codigo) {
        ejecutar("input keyevent " + codigo, true);
    }

    void abrirApp(final String paquete, final String nombre) {
        if (conexion == null) {
            mostrarEstado("Sin IP: elegí «Cambiar IP» en el menú", ROJO);
            return;
        }
        final AdbConexion c = conexion;
        adb.execute(() -> {
            String mensaje;
            boolean ok = false;
            try {
                String salida = c.ejecutarConReintento(
                        "monkey -p " + paquete + " -c android.intent.category.LEANBACK_LAUNCHER 1");
                if (!salida.contains("Events injected")) {
                    salida = c.ejecutarConReintento(
                            "monkey -p " + paquete + " -c android.intent.category.LAUNCHER 1");
                }
                ok = salida.contains("Events injected");
                mensaje = ok ? nombre + " abierta" : "No se pudo abrir " + nombre;
            } catch (IOException e) {
                mensaje = "Sin conexión con la maquinita";
            }
            final boolean fOk = ok;
            final String fMensaje = mensaje;
            ui.post(() -> {
                actualizarConexion(fOk || conectado, fOk ? null : fMensaje);
                mostrarEstado(fMensaje, fOk ? VERDE : ROJO);
            });
        });
    }

    void enviarTexto() {
        String texto = campoTexto.getText().toString();
        if (texto.isEmpty()) {
            return;
        }
        ejecutar("input text " + Utiles.escaparTextoInput(texto), false);
        campoTexto.setText("");
    }

    // ----- IP -----

    void pedirIp() {
        final EditText campo = new EditText(this);
        campo.setSingleLine(true);
        campo.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        campo.setHint("192.168.18.26");
        campo.setTextColor(TEXTO);
        campo.setHintTextColor(GRIS);
        if (ip != null) {
            campo.setText(ip);
        }
        final AlertDialog dialogo = new AlertDialog.Builder(this)
                .setTitle("IP de la maquinita")
                .setMessage("El puerto ADB es 5555 (fijo).")
                .setView(campo)
                .setPositiveButton("Guardar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dialogo.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                dialogo.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    String texto = campo.getText().toString().trim();
                    if (!Utiles.ipValida(texto)) {
                        campo.setError("Formato inválido, por ejemplo 192.168.18.26");
                        return;
                    }
                    dialogo.dismiss();
                    guardarIp(texto);
                });
            }
        });
        dialogo.show();
    }

    void guardarIp(String nueva) {
        prefs.edit().putString(CLAVE_IP, nueva).apply();
        final AdbConexion viejo = conexion;
        ip = nueva;
        conexion = new AdbConexion(nueva);
        if (viejo != null) {
            adb.execute(viejo::cerrar);
        }
        conectar();
    }

    /** Escanea la /24 de la red privada del celular buscando el puerto 5555 abierto. */
    void buscarEnRed() {
        final String base = baseRedLocal();
        if (base == null) {
            Toast.makeText(this, "No hay red privada (Wi-Fi) activa", Toast.LENGTH_LONG).show();
            return;
        }
        mostrarEstado("Buscando en " + base + ".0/24 (puerto 5555)...", GRIS);
        new Thread(() -> {
            final List<String> encontradas = Collections.synchronizedList(new ArrayList<String>());
            ExecutorService pool = Executors.newFixedThreadPool(40);
            for (int h = 1; h <= 254; h++) {
                final String candidata = base + "." + h;
                pool.execute(() -> {
                    Socket s = new Socket();
                    try {
                        s.connect(new InetSocketAddress(candidata, AdbConexion.PUERTO), 300);
                        encontradas.add(candidata);
                    } catch (IOException e) {
                        // no responde: no es una maquinita
                    } finally {
                        try {
                            s.close();
                        } catch (IOException ignorado) {
                            // nada que hacer
                        }
                    }
                });
            }
            pool.shutdown();
            try {
                pool.awaitTermination(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            final List<String> resultado = new ArrayList<>(encontradas);
            Collections.sort(resultado);
            ui.post(() -> mostrarEncontradas(resultado));
        }).start();
    }

    void mostrarEncontradas(final List<String> lista) {
        if (lista.isEmpty()) {
            mostrarEstado("No se encontró ninguna IP con el puerto 5555 abierto", ROJO);
            return;
        }
        mostrarEstado("Encontradas " + lista.size() + " IP con el puerto 5555", VERDE);
        new AlertDialog.Builder(this)
                .setTitle("Elegí la maquinita")
                .setItems(lista.toArray(new String[0]), (d, posicion) -> guardarIp(lista.get(posicion)))
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Prefijo a.b.c de la IP privada del celular (Wi-Fi), o null. No requiere permisos especiales. */
    String baseRedLocal() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                for (InetAddress direccion : Collections.list(ni.getInetAddresses())) {
                    if (direccion instanceof Inet4Address && !direccion.isLoopbackAddress()) {
                        String texto = direccion.getHostAddress();
                        if (texto.startsWith("192.168.") || texto.startsWith("10.") || texto.startsWith("172.")) {
                            return texto.substring(0, texto.lastIndexOf('.'));
                        }
                    }
                }
            }
        } catch (SocketException e) {
            return null;
        }
        return null;
    }

    // ----- construcción de la interfaz (en código, sin XML) -----

    int dp(int valor) {
        return (int) (valor * getResources().getDisplayMetrics().density + 0.5f);
    }

    Button crearBoton(String texto, int color, float tamanoSp) {
        Button b = new Button(this);
        b.setText(texto);
        b.setAllCaps(false);
        b.setTextColor(color);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, tamanoSp);
        GradientDrawable fondo = new GradientDrawable();
        fondo.setColor(BOTON);
        fondo.setCornerRadius(dp(22));
        fondo.setStroke(dp(2), color);
        b.setBackground(fondo);
        return b;
    }

    /** Botón que manda una tecla al tocarlo, con vibración corta. */
    Button botonTecla(String texto, final int codigo, int color, float tamanoSp) {
        Button b = crearBoton(texto, color, tamanoSp);
        b.setOnClickListener(v -> {
            vibrar();
            tecla(codigo);
        });
        return b;
    }

    /** Flecha que repite cada 150 ms mientras se mantiene apretada. */
    Button botonRepetible(String texto, final int codigo, int color) {
        final Button b = crearBoton(texto, color, 26);
        final Runnable repetir = new Runnable() {
            @Override
            public void run() {
                tecla(codigo);
                ui.postDelayed(this, 150);
            }
        };
        b.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setAlpha(0.6f);
                    vibrar();
                    tecla(codigo);
                    ui.postDelayed(repetir, 350);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setAlpha(1f);
                    ui.removeCallbacks(repetir);
                    return true;
                default:
                    return true;
            }
        });
        return b;
    }

    LinearLayout fila() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setGravity(android.view.Gravity.CENTER);
        return f;
    }

    /** Agrega una celda con peso a la fila, separada con margen. */
    void agregar(LinearLayout fila, View v, float peso, int altoDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(altoDp), peso);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        fila.addView(v, lp);
    }

    TextView titulo(String texto) {
        TextView t = new TextView(this);
        t.setText(texto.toUpperCase());
        t.setTextColor(GRIS);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setPadding(dp(4), dp(14), 0, dp(2));
        return t;
    }

    View construirInterfaz() {
        LinearLayout raiz = new LinearLayout(this);
        raiz.setOrientation(LinearLayout.VERTICAL);
        raiz.setPadding(dp(12), dp(8), dp(12), dp(16));

        // Indicador de conexión + Reconectar
        LinearLayout barra = fila();
        indicador = new TextView(this);
        indicador.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        indicador.setText("● Desconectado");
        indicador.setTextColor(ROJO);
        LinearLayout.LayoutParams lpInd = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        barra.addView(indicador, lpInd);
        Button reconectar = crearBoton("Reconectar", CIAN, 14);
        reconectar.setOnClickListener(v -> conectar());
        agregar(barra, reconectar, 0f, 44);
        raiz.addView(barra);

        estado = new TextView(this);
        estado.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        estado.setTextColor(GRIS);
        estado.setPadding(dp(4), dp(2), dp(4), 0);
        raiz.addView(estado);

        // Cruz direccional
        raiz.addView(titulo("Navegación"));
        LinearLayout f1 = fila();
        f1.addView(new View(this), celda(1f, 84));
        agregar(f1, botonRepetible("↑", KEY_ARRIBA, CIAN), 1f, 84);
        f1.addView(new View(this), celda(1f, 84));
        raiz.addView(f1);
        LinearLayout f2 = fila();
        agregar(f2, botonRepetible("←", KEY_IZQUIERDA, CIAN), 1f, 84);
        agregar(f2, botonTecla("OK", KEY_OK, ROSA, 20), 1f, 84);
        agregar(f2, botonRepetible("→", KEY_DERECHA, CIAN), 1f, 84);
        raiz.addView(f2);
        LinearLayout f3 = fila();
        f3.addView(new View(this), celda(1f, 84));
        agregar(f3, botonRepetible("↓", KEY_ABAJO, CIAN), 1f, 84);
        f3.addView(new View(this), celda(1f, 84));
        raiz.addView(f3);

        // Atrás, Inicio, Menú
        raiz.addView(titulo("Teclas"));
        LinearLayout teclas = fila();
        agregar(teclas, botonTecla("Atrás", KEY_BACK, CIAN, 15), 1f, 60);
        agregar(teclas, botonTecla("Inicio", KEY_HOME, CIAN, 15), 1f, 60);
        agregar(teclas, botonTecla("Menú", KEY_MENU, CIAN, 15), 1f, 60);
        raiz.addView(teclas);

        // Volumen
        raiz.addView(titulo("Volumen"));
        LinearLayout vol = fila();
        agregar(vol, botonTecla("Vol +", KEY_VOL_UP, CIAN, 15), 1f, 60);
        agregar(vol, botonTecla("Vol −", KEY_VOL_DOWN, CIAN, 15), 1f, 60);
        agregar(vol, botonTecla("Silencio", KEY_MUTE, ROSA, 14), 1f, 60);
        raiz.addView(vol);

        // Multimedia
        raiz.addView(titulo("Multimedia"));
        LinearLayout m1 = fila();
        agregar(m1, botonTecla("Anterior", KEY_MEDIA_ANTERIOR, CIAN, 14), 1f, 56);
        agregar(m1, botonTecla("Play/Pausa", KEY_PLAY_PAUSA, ROSA, 14), 1f, 56);
        agregar(m1, botonTecla("Siguiente", KEY_MEDIA_SIGUIENTE, CIAN, 14), 1f, 56);
        raiz.addView(m1);
        LinearLayout m2 = fila();
        agregar(m2, botonTecla("« Retroceder", KEY_RETROCEDER, CIAN, 14), 1f, 56);
        agregar(m2, botonTecla("Adelantar »", KEY_ADELANTAR, CIAN, 14), 1f, 56);
        raiz.addView(m2);

        // Panel táctil
        raiz.addView(titulo("Panel táctil"));
        raiz.addView(construirTouchpad());

        // Escribir texto
        raiz.addView(titulo("Escribir texto"));
        LinearLayout escribir = fila();
        campoTexto = new EditText(this);
        campoTexto.setSingleLine(true);
        campoTexto.setHint("Texto para el aparato");
        campoTexto.setTextColor(TEXTO);
        campoTexto.setHintTextColor(GRIS);
        campoTexto.setBackgroundColor(BOTON);
        campoTexto.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lpCampo = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 2f);
        lpCampo.setMargins(dp(4), dp(4), dp(4), dp(4));
        escribir.addView(campoTexto, lpCampo);
        Button enviar = crearBoton("Enviar", CIAN, 14);
        enviar.setOnClickListener(v -> enviarTexto());
        agregar(escribir, enviar, 1f, 52);
        Button borrar = botonTecla("Borrar", KEY_DEL, ROSA, 14);
        agregar(escribir, borrar, 1f, 52);
        raiz.addView(escribir);

        // Accesos rápidos
        raiz.addView(titulo("Accesos"));
        LinearLayout accesos = fila();
        agregar(accesos, crearAcceso("YouTube", CIAN, () -> abrirApp(PAQUETE_YOUTUBE, "YouTube")), 1f, 56);
        agregar(accesos, botonTecla("Inicio", KEY_HOME, CIAN, 14), 1f, 56);
        agregar(accesos, crearAcceso("Ajustes", CIAN, () -> abrirApp(PAQUETE_AJUSTES, "Ajustes")), 1f, 56);
        raiz.addView(accesos);
        LinearLayout energia = fila();
        agregar(energia, botonTecla("Encender / apagar pantalla", KEY_ENERGIA, ROSA, 14), 1f, 56);
        raiz.addView(energia);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(raiz);
        return scroll;
    }

    LinearLayout.LayoutParams celda(float peso, int altoDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(altoDp), peso);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        return lp;
    }

    Button crearAcceso(String texto, int color, final Runnable accion) {
        Button b = crearBoton(texto, color, 14);
        b.setOnClickListener(v -> {
            vibrar();
            accion.run();
        });
        return b;
    }

    /** Área de deslizamiento: el dedo manda flechas; un toque manda OK. */
    View construirTouchpad() {
        final TextView pad = new TextView(this);
        pad.setText("Deslizá para mover  ·  tocá para OK");
        pad.setTextColor(GRIS);
        pad.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        pad.setGravity(android.view.Gravity.CENTER);
        GradientDrawable fondo = new GradientDrawable();
        fondo.setColor(PANEL);
        fondo.setCornerRadius(dp(22));
        fondo.setStroke(dp(2), CIAN);
        pad.setBackground(fondo);
        final float umbral = dp(40);
        pad.setOnTouchListener(new View.OnTouchListener() {
            float x0, y0, ultX, ultY;
            long t0;
            boolean movio;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x0 = ultX = e.getX();
                        y0 = ultY = e.getY();
                        t0 = e.getEventTime();
                        movio = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getX() - ultX;
                        float dy = e.getY() - ultY;
                        if (Math.abs(dx) >= umbral || Math.abs(dy) >= umbral) {
                            movio = true;
                            if (Math.abs(dx) >= Math.abs(dy)) {
                                tecla(dx > 0 ? KEY_DERECHA : KEY_IZQUIERDA);
                            } else {
                                tecla(dy > 0 ? KEY_ABAJO : KEY_ARRIBA);
                            }
                            ultX = e.getX();
                            ultY = e.getY();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        boolean toque = !movio && e.getEventTime() - t0 < 400;
                        if (toque) {
                            vibrar();
                            tecla(KEY_OK);
                        }
                        return true;
                    default:
                        return true;
                }
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(200));
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        pad.setLayoutParams(lp);
        return pad;
    }

    void vibrar() {
        if (vibrador != null) {
            vibrador.vibrate(15);
        }
    }
}
