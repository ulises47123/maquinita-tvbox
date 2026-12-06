package com.maquinita.espejo;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Control remoto de la Maquinita desde el celular. Manda las teclas al "ayudante" que corre
 * en la maquinita (TCP 47002), que las aprieta como si vinieran del mando.
 */
public class Control extends Activity {

    static final int PUERTO = 47002;
    static final int CIAN = Inicio.CIAN, ROSA = Inicio.ROSA, FONDO = Inicio.FONDO, GRIS = 0xFF241C38;

    final Handler h = new Handler();
    final LinkedBlockingQueue<String> cola = new LinkedBlockingQueue<>();
    volatile boolean vivo = true;
    volatile Socket socket;
    String ip;
    TextView estado;
    EditText campo;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(FONDO);
        getWindow().setNavigationBarColor(FONDO);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SharedPreferences sp = getSharedPreferences("espejo", MODE_PRIVATE);
        ip = sp.getString("ip", "");

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(28), dp(20), dp(20));
        col.setBackgroundColor(FONDO);

        TextView titulo = new TextView(this);
        titulo.setText("Control");
        titulo.setTextColor(Color.WHITE);
        titulo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        titulo.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        titulo.setShadowLayer(dp(10), 0, 0, CIAN);
        col.addView(titulo);
        estado = new TextView(this);
        estado.setTextColor(0xAAFFFFFF);
        estado.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        estado.setText(ip.isEmpty() ? "Elegí la Maquinita en la pantalla anterior" : "Conectando con " + ip + "…");
        col.addView(estado);

        // Cruceta
        col.addView(fila(vacio(), repetir("▲", KeyEvent.KEYCODE_DPAD_UP), vacio()), lp(dp(18)));
        Button ok = tecla("OK", KeyEvent.KEYCODE_DPAD_CENTER, ROSA);
        ok.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                mandar("L " + KeyEvent.KEYCODE_DPAD_CENTER);
                return true;
            }
        });
        col.addView(fila(repetir("◀", KeyEvent.KEYCODE_DPAD_LEFT), ok, repetir("▶", KeyEvent.KEYCODE_DPAD_RIGHT)), lp(dp(8)));
        col.addView(fila(vacio(), repetir("▼", KeyEvent.KEYCODE_DPAD_DOWN), vacio()), lp(dp(8)));

        col.addView(fila(tecla("↩ Atrás", KeyEvent.KEYCODE_BACK, GRIS), tecla("⌂ Inicio", KeyEvent.KEYCODE_HOME, GRIS),
                tecla("☰ Menú", KeyEvent.KEYCODE_MENU, GRIS)), lp(dp(22)));
        col.addView(fila(repetir("Vol −", KeyEvent.KEYCODE_VOLUME_DOWN), tecla("Silencio", KeyEvent.KEYCODE_VOLUME_MUTE, GRIS),
                repetir("Vol +", KeyEvent.KEYCODE_VOLUME_UP)), lp(dp(8)));
        col.addView(fila(repetir("⏪", KeyEvent.KEYCODE_MEDIA_REWIND), tecla("⏯", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, GRIS),
                repetir("⏩", KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)), lp(dp(8)));

        // Teclado: escribir en la tele (buscar en YouTube, nombres de archivos…)
        campo = new EditText(this);
        campo.setHint("Escribir en la tele…");
        campo.setHintTextColor(0x55FFFFFF);
        campo.setTextColor(Color.WHITE);
        campo.setSingleLine(true);
        campo.setInputType(InputType.TYPE_CLASS_TEXT);
        campo.setImeOptions(EditorInfo.IME_ACTION_SEND);
        campo.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int accion, KeyEvent e) { enviarTexto(); return true; }
        });
        col.addView(campo, lp(dp(22)));
        Button enviar = boton("Enviar", ROSA);
        enviar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { enviarTexto(); } });
        col.addView(fila(repetir("⌫ Borrar", KeyEvent.KEYCODE_DEL), enviar, tecla("↵ Enter", KeyEvent.KEYCODE_ENTER, GRIS)), lp(dp(8)));

        TextView ayuda = new TextView(this);
        ayuda.setTextColor(0x66FFFFFF);
        ayuda.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ayuda.setText("\nMantené apretadas las flechas para que se repitan. OK largo = pulsación larga.\n"
                + "Las teclas de volumen del celular manejan el volumen de la tele mientras esta pantalla está abierta.");
        col.addView(ayuda);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(FONDO);
        sv.addView(col);
        setContentView(sv);

        new Thread(new Runnable() { @Override public void run() { enviarCola(); } }, "control").start();
        mandar("P");
    }

    // ------------------------------------------------------------------ red

    void mandar(String orden) { if (!ip.isEmpty()) cola.offer(orden); }

    void enviarTexto() {
        String t = campo.getText().toString();
        if (t.isEmpty()) return;
        mandar("T " + t.replace('\n', ' '));
        campo.setText("");
    }

    void enviarCola() {
        while (vivo) {
            String orden;
            try { orden = cola.poll(3, TimeUnit.SECONDS); } catch (InterruptedException e) { return; }
            if (orden == null) orden = "P";   // cada tanto, ver si sigue conectado
            for (int intento = 0; intento < 2; intento++) {
                try {
                    if (socket == null) conectar();
                    OutputStream o = socket.getOutputStream();
                    o.write((orden + "\n").getBytes("UTF-8"));
                    o.flush();
                    if (orden.equals("P")) {
                        socket.setSoTimeout(2000);
                        String r = new BufferedReader(new InputStreamReader(socket.getInputStream())).readLine();
                        if (!"OK".equals(r)) throw new Exception("sin respuesta");
                    }
                    mostrar("Conectado a la Maquinita (" + ip + ")", CIAN);
                    break;
                } catch (Exception e) {
                    cerrar();
                    if (intento == 1) mostrar("Sin conexión con " + ip + ". ¿Está prendida y en la misma red?", 0xFFFF6B6B);
                }
            }
        }
    }

    void conectar() throws Exception {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(ip, PUERTO), 2500);
        s.setTcpNoDelay(true);
        socket = s;
    }

    void cerrar() {
        Socket s = socket;
        socket = null;
        if (s != null) try { s.close(); } catch (Exception ignored) {}
    }

    void mostrar(final String txt, final int color) {
        h.post(new Runnable() { @Override public void run() { estado.setText(txt); estado.setTextColor(color); } });
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        vivo = false;
        cola.offer("P");
        cerrar();
    }

    /** Las teclas de volumen del celular manejan la tele. */
    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN) { mandar("K " + k); return true; }
        return super.onKeyDown(k, e);
    }

    @Override public boolean onKeyUp(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN) return true;
        return super.onKeyUp(k, e);
    }

    // ------------------------------------------------------------------ botones

    Button tecla(String txt, final int codigo, int color) {
        Button b = boton(txt, color);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                mandar("K " + codigo);
            }
        });
        return b;
    }

    /** Botón que repite la tecla mientras se mantiene apretado. */
    Button repetir(String txt, final int codigo) {
        final Button b = boton(txt, GRIS);
        final Runnable repite = new Runnable() {
            @Override public void run() { mandar("K " + codigo); h.postDelayed(this, 110); }
        };
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        mandar("K " + codigo);
                        h.postDelayed(repite, 450);
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        h.removeCallbacks(repite);
                        return true;
                }
                return true;
            }
        });
        return b;
    }

    Button boton(String txt, int color) {
        Button b = new Button(this);
        b.setText(txt);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(16));
        b.setBackground(g);
        b.setPadding(dp(4), dp(18), dp(4), dp(18));
        b.setGravity(Gravity.CENTER);
        return b;
    }

    View vacio() { return new View(this); }

    LinearLayout fila(View... vistas) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < vistas.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(70), 1);
            if (i > 0) p.leftMargin = dp(8);
            f.addView(vistas[i], p);
        }
        return f;
    }

    LinearLayout.LayoutParams lp(int arriba) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = arriba;
        return p;
    }

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
