package com.maquinita.espejo;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pantalla principal: busca la Maquinita en la red (o se escribe la IP), y con "Emitir"
 * pide permiso para capturar la pantalla y arranca la emisión. Recuerda la última IP.
 */
public class Inicio extends Activity {

    static final int PEDIR_CAPTURA = 1, PEDIR_PERMISOS = 2;
    static final int CIAN = 0xFF2BF3FF, ROSA = 0xFFFF2BD6, FONDO = 0xFF0B0716;

    SharedPreferences sp;
    EditText campoIp;
    CheckBox sonido;
    TextView estado;
    Button emitir, detener;
    LinearLayout encontradas;
    final Handler h = new Handler();
    final Runnable refrescar = new Runnable() {
        @Override public void run() { actualizar(); h.postDelayed(this, 1000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("espejo", MODE_PRIVATE);
        getWindow().setStatusBarColor(FONDO);
        getWindow().setNavigationBarColor(FONDO);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24), dp(36), dp(24), dp(24));
        col.setBackgroundColor(FONDO);

        TextView titulo = texto(34, Color.WHITE, Typeface.create("sans-serif-thin", Typeface.NORMAL));
        titulo.setText("Espejo");
        titulo.setShadowLayer(dp(10), 0, 0, CIAN);
        col.addView(titulo);
        TextView sub = texto(15, 0xAAFFFFFF, null);
        sub.setText("Mostrá la pantalla del celular en la Maquinita");
        col.addView(sub);

        estado = texto(16, CIAN, null);
        estado.setPadding(0, dp(22), 0, dp(10));
        col.addView(estado);

        TextView t1 = texto(14, 0x99FFFFFF, null);
        t1.setText("Maquinitas en la red");
        t1.setPadding(0, dp(12), 0, dp(6));
        col.addView(t1);
        encontradas = new LinearLayout(this);
        encontradas.setOrientation(LinearLayout.VERTICAL);
        col.addView(encontradas);
        Button buscar = boton("Buscar de nuevo", 0xFF2A2340);
        buscar.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { buscar(); } });
        col.addView(buscar, lp(dp(6)));

        TextView t2 = texto(14, 0x99FFFFFF, null);
        t2.setText("O escribí la IP de la Maquinita");
        t2.setPadding(0, dp(18), 0, dp(6));
        col.addView(t2);
        campoIp = new EditText(this);
        campoIp.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        campoIp.setTextColor(Color.WHITE);
        campoIp.setHint("192.168.18.26");
        campoIp.setHintTextColor(0x55FFFFFF);
        campoIp.setText(sp.getString("ip", ""));
        col.addView(campoIp);

        sonido = new CheckBox(this);
        sonido.setText("Mandar el sonido a la tele (el celular queda en silencio)");
        sonido.setTextColor(Color.WHITE);
        sonido.setChecked(sp.getBoolean("sonido", true));
        col.addView(sonido, lp(dp(8)));

        if (!Emision.puedeCambiarTamano(this)) {
            TextView nota = new TextView(this);
            nota.setText("Para que la imagen llene la tele, dale una vez este permiso desde la PC:\n" +
                    "adb shell pm grant com.maquinita.espejo android.permission.WRITE_SECURE_SETTINGS");
            nota.setTextColor(0x99FFFFFF);
            nota.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            nota.setTextIsSelectable(true);
            col.addView(nota, lp(dp(8)));
        }

        emitir = boton("Emitir", ROSA);
        emitir.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        emitir.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { empezar(); } });
        col.addView(emitir, lp(dp(18)));
        detener = boton("Detener", 0xFF3A3A48);
        detener.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startService(new Intent(Inicio.this, Emision.class).setAction(Emision.DETENER));
            }
        });
        col.addView(detener, lp(dp(10)));
        Button control = boton("🎮  Control remoto", 0xFF1B4A5A);
        control.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String ip = campoIp.getText().toString().trim();
                if (!ip.isEmpty()) sp.edit().putString("ip", ip).apply();
                startActivity(new Intent(Inicio.this, Control.class));
            }
        });
        col.addView(control, lp(dp(10)));

        TextView ayuda = texto(13, 0x77FFFFFF, null);
        ayuda.setText("\nEl celular y la Maquinita tienen que estar en la misma red (Wi‑Fi de la casa).\n"
                + "Si girás el celular, la tele se acomoda sola. En la tele, Atrás corta la emisión.");
        col.addView(ayuda);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(FONDO);
        sv.addView(col);
        setContentView(sv);

        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 3);
        buscar();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!Emision.emitiendo) { Emision.devolverVolumen(this); Emision.devolverTamano(this); }   // por si la emisión anterior se cortó de golpe
        h.post(refrescar);
    }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(refrescar); }

    void actualizar() {
        estado.setText(Emision.estado);
        emitir.setVisibility(Emision.emitiendo ? View.GONE : View.VISIBLE);
        detener.setVisibility(Emision.emitiendo ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------------ búsqueda en la red

    void buscar() {
        encontradas.removeAllViews();
        final TextView buscando = texto(14, 0x88FFFFFF, null);
        buscando.setText("Buscando…");
        encontradas.addView(buscando);
        new Thread(new Runnable() {
            @Override public void run() {
                final LinkedHashMap<String, String> res = new LinkedHashMap<>();
                try (DatagramSocket ds = new DatagramSocket()) {
                    ds.setBroadcast(true);
                    ds.setSoTimeout(400);
                    byte[] q = "MAQUINITA?".getBytes("UTF-8");
                    for (int intento = 0; intento < 3; intento++) {
                        for (InetAddress dir : difusiones()) {
                            try { ds.send(new DatagramPacket(q, q.length, dir, 47001)); } catch (Exception ignored) {}
                        }
                        long fin = System.currentTimeMillis() + 600;
                        while (System.currentTimeMillis() < fin) {
                            try {
                                byte[] buf = new byte[256];
                                DatagramPacket p = new DatagramPacket(buf, buf.length);
                                ds.receive(p);
                                String r = new String(p.getData(), 0, p.getLength(), "UTF-8");
                                if (r.startsWith("MAQUINITA|")) res.put(p.getAddress().getHostAddress(), r.split("\\|")[1]);
                            } catch (Exception ignored) {}
                        }
                    }
                } catch (Exception ignored) {}
                h.post(new Runnable() {
                    @Override public void run() {
                        encontradas.removeAllViews();
                        if (res.isEmpty()) {
                            TextView n = texto(14, 0x88FFFFFF, null);
                            n.setText("No encontré ninguna. Revisá que estén en la misma red o escribí la IP.");
                            encontradas.addView(n);
                            return;
                        }
                        for (final Map.Entry<String, String> e : res.entrySet()) {
                            Button bt = boton(e.getValue() + "   ·   " + e.getKey(), 0xFF1E2A3A);
                            bt.setOnClickListener(new View.OnClickListener() {
                                @Override public void onClick(View v) { campoIp.setText(e.getKey()); empezar(); }
                            });
                            encontradas.addView(bt, lp(dp(4)));
                        }
                        if (campoIp.getText().length() == 0) campoIp.setText(res.keySet().iterator().next());
                    }
                });
            }
        }).start();
    }

    /** 255.255.255.255 y la dirección de difusión de la red actual (algunos routers solo pasan esta). */
    java.util.List<InetAddress> difusiones() {
        java.util.ArrayList<InetAddress> l = new java.util.ArrayList<>();
        try { l.add(InetAddress.getByName("255.255.255.255")); } catch (Exception ignored) {}
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp != null) for (LinkAddress la : lp.getLinkAddresses()) {
                if (!(la.getAddress() instanceof Inet4Address)) continue;
                byte[] a = la.getAddress().getAddress();
                int pref = la.getPrefixLength();
                int ip = ((a[0] & 255) << 24) | ((a[1] & 255) << 16) | ((a[2] & 255) << 8) | (a[3] & 255);
                int bc = ip | (pref >= 32 ? 0 : (-1 >>> pref));
                l.add(InetAddress.getByAddress(new byte[]{(byte) (bc >>> 24), (byte) (bc >>> 16), (byte) (bc >>> 8), (byte) bc}));
            }
        } catch (Exception ignored) {}
        return l;
    }

    // ------------------------------------------------------------------ emisión

    void empezar() {
        String ip = campoIp.getText().toString().trim();
        if (ip.isEmpty()) { Emision.estado = "Elegí una Maquinita o escribí su IP"; actualizar(); return; }
        sp.edit().putString("ip", ip).putBoolean("sonido", sonido.isChecked()).apply();
        if (sonido.isChecked() && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, PEDIR_PERMISOS);
            return;
        }
        pedirCaptura();
    }

    void pedirCaptura() {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), PEDIR_CAPTURA);
    }

    @Override public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (req == PEDIR_PERMISOS) pedirCaptura();   // con o sin permiso de sonido, se emite igual
    }

    @Override protected void onActivityResult(int req, int res, Intent datos) {
        if (req != PEDIR_CAPTURA) return;
        if (res != RESULT_OK || datos == null) { Emision.estado = "Hace falta aceptar la captura de pantalla"; actualizar(); return; }
        startForegroundService(new Intent(this, Emision.class)
                .putExtra("codigo", res).putExtra("datos", datos)
                .putExtra("ip", sp.getString("ip", ""))
                .putExtra("sonido", sonido.isChecked()));
        Emision.estado = "Conectando…";
        actualizar();
        moveTaskToBack(true);   // ya está emitiendo: volver a lo que se quería mostrar
    }

    // ------------------------------------------------------------------ ayudantes

    int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    TextView texto(float sp, int color, Typeface tf) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (tf != null) t.setTypeface(tf);
        return t;
    }

    Button boton(String txt, int color) {
        Button b = new Button(this);
        b.setText(txt);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(14));
        b.setBackground(g);
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        b.setGravity(Gravity.CENTER);
        return b;
    }

    LinearLayout.LayoutParams lp(int arriba) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
        l.topMargin = arriba;
        return l;
    }
}
