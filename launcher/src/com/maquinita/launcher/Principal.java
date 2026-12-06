package com.maquinita.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Launcher liviano para el TV box: temas, disposiciones, fondos anime, íconos neón vectorizados. Sin librerías. */
public class Principal extends Activity {

    static final Locale ES = new Locale("es", "AR");
    static final String RAIZ = "/sdcard/Maquinita";
    static final String DIR_FONDOS_PROPIOS = RAIZ + "/fondos";

    // ------------------------------------------------------------------ temas

    static final int ARRIBA_IZQ = 0, ARRIBA_DER = 1, CENTRO = 2, ARRIBA_CENTRO = 3, ABAJO_IZQ = 4;
    // Disposiciones de los íconos
    static final int FILA = 0, CARRUSEL = 1, CATEGORIAS = 2, LATERAL = 3, DOS_FILAS = 4;
    static final String[] DISPOSICIONES = {"Fila", "Carrusel (estilo PS5)", "Categorías (Ver / Apps / Maquinita)",
            "Barra lateral (estilo Steam Big Picture)", "Dos filas (estilo Switch)"};

    static final class Tema {
        String id, nombre, fuente;
        int foco, hover, relleno, rellenoFoco, borde, texto, textoFecha, textoMosaico, sombraReloj, capa;
        int[] gradArriba, gradAbajo;
        int pos, estiloFuente, disposicion;
        boolean claro;
        Neon.Estilo estilo;
    }

    static Tema tema(String id, String nombre, int pos, Neon.Estilo estilo) {
        Tema t = new Tema();
        t.id = id; t.nombre = nombre; t.pos = pos; t.estilo = estilo;
        t.fuente = "sans-serif-thin"; t.estiloFuente = Typeface.NORMAL;
        t.texto = Color.WHITE; t.textoMosaico = Color.WHITE;
        t.borde = 0x55FFFFFF;
        t.gradArriba = new int[]{0xB0000008, 0x00000000};
        t.gradAbajo = new int[]{0x00000000, 0xD8000010};
        t.capa = 0xEE07030F;
        return t;
    }

    /** Tema oscuro a partir de una paleta (base, foco, secundario, relleno, texto, fecha). */
    static Tema paleta(String id, String nombre, int pos, int dispo, Neon.Estilo estilo, int base,
                       int foco, int secundario, int relleno, int texto, int fecha, String fuente) {
        Tema t = tema(id, nombre, pos, estilo);
        t.disposicion = dispo;
        t.foco = foco; t.hover = secundario;
        t.relleno = (relleno & 0xFFFFFF) | 0xB0000000;
        t.rellenoFoco = (relleno & 0xFFFFFF) | 0xF0000000;
        t.borde = (texto & 0xFFFFFF) | 0x30000000;
        t.texto = texto; t.textoMosaico = texto; t.textoFecha = fecha; t.sombraReloj = foco;
        t.fuente = fuente;
        t.capa = (base & 0xFFFFFF) | 0xF2000000;
        t.gradArriba = new int[]{(base & 0xFFFFFF) | 0xC0000000, base & 0xFFFFFF};
        t.gradAbajo = new int[]{base & 0xFFFFFF, (base & 0xFFFFFF) | 0xE6000000};
        return t;
    }

    static final Tema[] TEMAS;
    static {
        Tema s = tema("synthwave", "Neón Synthwave (cian y rosa)", ARRIBA_IZQ,
                Neon.paleta("synthwave", 1f, 0xB8100620, 0xFFE8FDFF, 0xFF2BF3FF, 0xFFFF2BD6, 0xFF9B5CFF));
        s.foco = 0xFF2BF3FF; s.hover = 0xFFFF2BD6; s.relleno = 0x9910061E; s.rellenoFoco = 0xDD1A0B2E;
        s.textoFecha = 0xFFFFC8F4; s.sombraReloj = 0xFF2BF3FF;

        Tema c = tema("cyberpunk", "Neón Cyberpunk (amarillo y cian)", ARRIBA_DER,
                Neon.paleta("cyberpunk", 1f, 0xB8101008, 0xFFFFFBD0, 0xFFFCEE0A, 0xFF2BF3FF, 0xFFFF2B4E));
        c.foco = 0xFFFCEE0A; c.hover = 0xFF2BF3FF; c.relleno = 0x99101008; c.rellenoFoco = 0xDD1C1A00;
        c.borde = 0x55FCEE0A; c.texto = 0xFFFCEE0A; c.textoFecha = 0xFFB8FBFF; c.sombraReloj = 0xFFFF2B4E;
        c.fuente = "sans-serif-condensed"; c.estiloFuente = Typeface.BOLD;

        Tema k = tema("tokio", "Neón Tokio (rosa y violeta)", CENTRO,
                Neon.paleta("tokio", 1f, 0xB8200018, 0xFFFFE3F8, 0xFFFF2BD6, 0xFF9B5CFF, 0xFF7FDBFF));
        k.foco = 0xFFFF2BD6; k.hover = 0xFF9B5CFF; k.relleno = 0x99200018; k.rellenoFoco = 0xDD2E0B26;
        k.borde = 0x55FF9BEA; k.textoFecha = 0xFFE3C8FF; k.sombraReloj = 0xFFFF2BD6;
        k.gradArriba = new int[]{0x70000008, 0x00000000};

        // pastel: líneas más oscuras, si no se pierden sobre las tarjetas blancas
        Tema p = tema("pastel", "Pastel", ARRIBA_CENTRO, Neon.paleta("pastel3", 0.3f, 0xE6FFFFFF, 0xFF5A4A80,
                0xFFD04A88, 0xFF3F88D0, 0xFF7A5AC0, 0xFF3F9F7A, 0xFFD08A30));
        p.foco = 0xFFFF8FC0; p.hover = 0xFF8FD3FF; p.relleno = 0xB0FFFFFF; p.rellenoFoco = 0xF0FFFFFF;
        p.borde = 0x88FFFFFF; p.texto = 0xFF5A4E7A; p.textoFecha = 0xFF8A6FA8; p.textoMosaico = 0xFF5A4E7A;
        p.sombraReloj = 0xFFFFFFFF; p.fuente = "sans-serif-light"; p.claro = true; p.capa = 0xF2FFF6FB;
        p.gradArriba = new int[]{0x99FFF5FA, 0x00FFFFFF};
        p.gradAbajo = new int[]{0x00FFFFFF, 0xB0FFF0F7};

        // oscuro: monocromo blanco suave, elegante
        Tema o = tema("oscuro", "Oscuro", ABAJO_IZQ,
                new Neon.Estilo("oscuro3", 1f, 1f, 0.45f, 0xE0060608, 0xFF9A9AAE, 0xFFF0F0F6).tinte(0xFFD8D8EA));
        o.foco = 0xFFE6E6F0; o.hover = 0xFF7C7CFF; o.relleno = 0xB0000000; o.rellenoFoco = 0xE6141418;
        o.borde = 0x33FFFFFF; o.texto = 0xFFF0F0F4; o.textoFecha = 0xFF9A9AAE; o.sombraReloj = 0x00000000;
        o.gradArriba = new int[]{0xA0000000, 0x00000000};
        o.gradAbajo = new int[]{0x00000000, 0xF0000000}; o.capa = 0xF4050507;

        // Temas inspirados en paletas populares de r/unixporn y GitHub
        Tema dr = paleta("dracula", "Dracula", ARRIBA_IZQ, CARRUSEL, Neon.paleta("dracula", 0.9f, 0xB8282A36, 0xFFF8F8F2,
                0xFFBD93F9, 0xFFFF79C6, 0xFF8BE9FD, 0xFF50FA7B, 0xFFFFB86C, 0xFFFF5555, 0xFFF1FA8C), 0xFF282A36,
                0xFFBD93F9, 0xFFFF79C6, 0xFF343746, 0xFFF8F8F2, 0xFFFF79C6, "sans-serif-medium");
        Tema no = paleta("nord", "Nord (azul hielo)", ARRIBA_DER, CATEGORIAS, Neon.paleta("nord2", 0.45f, 0xC02E3440, 0xFFECEFF4,
                0xFF88C0D0, 0xFF81A1C1, 0xFF8FBCBB, 0xFFA3BE8C, 0xFFEBCB8B, 0xFFD08770, 0xFFBF616A, 0xFFB48EAD), 0xFF2E3440,
                0xFF88C0D0, 0xFF81A1C1, 0xFF3B4252, 0xFFECEFF4, 0xFF88C0D0, "sans-serif-light");
        Tema tn = paleta("tokyonight", "Tokyo Night", ARRIBA_DER, LATERAL, Neon.paleta("tokyonight", 0.9f, 0xB81A1B26, 0xFFC0CAF5,
                0xFF2AC3DE, 0xFF7AA2F7, 0xFFBB9AF7, 0xFF9ECE6A, 0xFFE0AF68, 0xFFF7768E), 0xFF1A1B26,
                0xFF2AC3DE, 0xFF7AA2F7, 0xFF24283B, 0xFFC0CAF5, 0xFFBB9AF7, "sans-serif-condensed");
        Tema rp = paleta("rosepine", "Rosé Pine", ARRIBA_IZQ, DOS_FILAS, Neon.paleta("rosepine", 0.6f, 0xB8191724, 0xFFE0DEF4,
                0xFFC4A7E7, 0xFFEBBCBA, 0xFF9CCFD8, 0xFFF6C177, 0xFFEB6F92), 0xFF191724,
                0xFFC4A7E7, 0xFFEBBCBA, 0xFF1F1D2E, 0xFFE0DEF4, 0xFFEBBCBA, "serif");
        Tema gb = paleta("gruvbox", "Gruvbox (cálido retro)", ARRIBA_IZQ, CATEGORIAS, Neon.paleta("gruvbox2", 0.45f, 0xC0282828, 0xFFFBF1C7,
                0xFFFABD2F, 0xFF83A598, 0xFFFE8019, 0xFFB8BB26, 0xFFFB4934, 0xFFD3869B, 0xFF8EC07C), 0xFF282828,
                0xFFFABD2F, 0xFF83A598, 0xFF3C3836, 0xFFFBF1C7, 0xFFFE8019, "monospace");
        Tema cm = paleta("catppuccin", "Catppuccin Mocha", ARRIBA_CENTRO, CARRUSEL, Neon.paleta("catppuccin", 0.8f, 0xB81E1E2E, 0xFFCDD6F4,
                0xFFCBA6F7, 0xFF89B4FA, 0xFFF5C2E7, 0xFFA6E3A1, 0xFFF9E2AF, 0xFFFAB387, 0xFF94E2D5, 0xFFF38BA8), 0xFF1E1E2E,
                0xFFCBA6F7, 0xFF89B4FA, 0xFF313244, 0xFFCDD6F4, 0xFFF5C2E7, "sans-serif-thin");
        Tema crt = paleta("crt", "CRT retro (verde fósforo)", ARRIBA_DER, LATERAL, Neon.CRT, 0xFF0A0F0A,
                0xFF33FF66, 0xFF1B8A3A, 0xFF0F1A0F, 0xFFB6FFC8, 0xFF33FF66, "monospace");
        crt.texto = 0xFF33FF66;

        TEMAS = new Tema[]{s, c, k, p, o, dr, no, tn, rp, gb, cm, crt};
    }

    static final String APPS = "_apps", FONDOS = "_fondos", LIBERAR = "_liberar", AJUSTES = "_ajustes",
            VIDEOS = "_videos", ARCHIVOS = "_archivos", MUSICA = "_musica";
    static final String[] UTILES = {VIDEOS, MUSICA, ARCHIVOS, APPS, FONDOS, LIBERAR, AJUSTES};
    static final String[] CATEGORIAS_NOMBRES = {"Ver", "Apps", "Maquinita"};

    // Accesos de la portada: nombre, acción (paquete o botón propio), categoría. Se omiten apps no instaladas.
    static final String[][] ACCESOS = {
            {"YouTube", "org.smarttube.stable", "0"},
            {"Videos", VIDEOS, "0"},
            {"Música", MUSICA, "0"},
            {"Archivos", ARCHIVOS, "1"},
            {"LocalSend", "org.localsend.localsend_app", "1"},
            {"Tienda", "com.aurora.store", "1"},
            {"Todas", APPS, "1"},
            {"Fondos", FONDOS, "2"},
            {"Liberar RAM", LIBERAR, "2"},
            {"Ajustes", AJUSTES, "2"},
    };

    // ------------------------------------------------------------------ estado

    Tema t;
    SharedPreferences sp;
    float u;
    int anchoPx, altoPx;
    FrameLayout raiz, capaApps, capaFondos;
    FrameLayout zona;
    View primero;
    TextView etiquetaGrande;
    TextView reloj, fecha, info;
    GridView grilla, grillaFondos;
    final Handler h = new Handler();
    final HashMap<String, Drawable> iconos = new HashMap<>();
    final List<App> apps = new ArrayList<>();
    volatile boolean procesando, otraVez;

    final BroadcastReceiver tic = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { actualizarReloj(); actualizarInfo(); }
    };
    final BroadcastReceiver paquetes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            iconos.clear();
            construirFila();
            if (grilla != null) cargarApps();
            if (Intent.ACTION_PACKAGE_ADDED.equals(i.getAction())) procesarIconos(false, false);
        }
    };

    // ------------------------------------------------------------------ ciclo de vida

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("m", MODE_PRIVATE);
        t = TEMAS[Math.max(0, Math.min(TEMAS.length - 1, sp.getInt("tema", 0)))];
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        anchoPx = dm.widthPixels;
        altoPx = dm.heightPixels;
        u = anchoPx / 1280f;

        construirPortada();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(paquetes, f);

        if (!sp.getBoolean("fondo_inicial", false)) {
            sp.edit().putBoolean("fondo_inicial", true).apply();
            aplicarFondo("a:" + t.id + "/1.jpg", false);
        }
        procesarIconos(false, false);   // solo los que falten
        // receptor de la pantalla del celular (siempre escuchando, proceso aparte y liviano)
        try { startService(new Intent(this, EspejoServicio.class)); } catch (Exception ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        ocultarBarras();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(tic, f);
        actualizarReloj();
        actualizarInfo();
        if (!capaVisible()) enfocarPrimero();
    }

    @Override protected void onPause() {
        super.onPause();
        try { unregisterReceiver(tic); } catch (Exception ignored) {}
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(paquetes); } catch (Exception ignored) {}
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        cerrarCapas();
    }

    @Override public void onBackPressed() { cerrarCapas(); }

    @Override public void onWindowFocusChanged(boolean foco) {
        super.onWindowFocusChanged(foco);
        if (foco) ocultarBarras();
    }

    @Override public void onTrimMemory(int nivel) {
        super.onTrimMemory(nivel);
        iconos.clear();
        if (capaFondos != null && capaFondos.getVisibility() != View.VISIBLE) { raiz.removeView(capaFondos); capaFondos = null; grillaFondos = null; }
        if (capaApps != null && capaApps.getVisibility() != View.VISIBLE) { raiz.removeView(capaApps); capaApps = null; grilla = null; }
    }

    // ------------------------------------------------------------------ portada

    int disposicion() {
        int d = sp.getInt("dispo", -1);
        return d >= 0 && d < DISPOSICIONES.length ? d : t.disposicion;
    }

    /** Posición efectiva del reloj: algunas disposiciones ocupan su lugar habitual. */
    int posReloj() {
        int d = disposicion(), p = t.pos;
        if (d == LATERAL) return ARRIBA_DER;
        if (d != FILA && p == ABAJO_IZQ) return ARRIBA_IZQ;
        if ((d == CATEGORIAS || d == DOS_FILAS) && p == CENTRO) return ARRIBA_CENTRO;
        return p;
    }

    void construirPortada() {
        int dispo = disposicion(), pos = posReloj();
        raiz = new FrameLayout(this);
        raiz.setClipChildren(false);
        int abajo = dispo == CATEGORIAS ? 580 : dispo == DOS_FILAS ? 400 : pos == ABAJO_IZQ ? 460 : 330;
        raiz.addView(degrade(t.gradArriba), new FrameLayout.LayoutParams(-1, px(pos == CENTRO ? 200 : 250), Gravity.TOP));
        raiz.addView(degrade(t.gradAbajo), new FrameLayout.LayoutParams(-1, px(abajo), Gravity.BOTTOM));

        // Reloj y fecha
        LinearLayout bloque = new LinearLayout(this);
        bloque.setOrientation(LinearLayout.VERTICAL);
        float tam = pos == CENTRO ? 170 : (pos == ARRIBA_CENTRO ? 96 : 104);
        if (dispo == CATEGORIAS) tam *= 0.8f;
        reloj = texto(tam, t.texto, t.fuente, t.estiloFuente);
        if (t.sombraReloj != 0) reloj.setShadowLayer(px(t.claro ? 10 : 22), 0, 0, t.sombraReloj);
        fecha = texto(pos == CENTRO ? 34 : 28, t.textoFecha, "sans-serif-light", Typeface.NORMAL);
        if (!t.claro && t.sombraReloj != 0) fecha.setShadowLayer(px(12), 0, 0, t.hover);
        bloque.addView(reloj);
        bloque.addView(fecha);
        FrameLayout.LayoutParams lb;
        switch (pos) {
            case ARRIBA_DER:
                bloque.setGravity(Gravity.END);
                lb = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
                lb.setMargins(0, px(28), px(56), 0);
                break;
            case CENTRO:
                bloque.setGravity(Gravity.CENTER_HORIZONTAL);
                lb = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
                lb.setMargins(0, 0, 0, px(dispo == CARRUSEL ? 210 : 150));
                break;
            case ARRIBA_CENTRO:
                bloque.setGravity(Gravity.CENTER_HORIZONTAL);
                lb = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                lb.setMargins(0, px(30), 0, 0);
                break;
            case ABAJO_IZQ:
                lb = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
                lb.setMargins(px(62), 0, 0, px(230));
                break;
            default:
                lb = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
                lb.setMargins(px(56), px(28), 0, 0);
        }
        raiz.addView(bloque, lb);

        // RAM e IP en la esquina libre
        info = texto(18, t.claro ? 0xCC5A4E7A : 0xDDFFFFFF, "sans-serif-light", Typeface.NORMAL);
        if (!t.claro) info.setShadowLayer(px(6), 0, 0, 0xFF000000);
        FrameLayout.LayoutParams li;
        if (dispo == LATERAL) {
            info.setGravity(Gravity.END);
            li = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            li.setMargins(0, 0, px(56), px(36));
        } else {
            boolean infoIzq = pos == ARRIBA_DER;
            info.setGravity(infoIzq ? Gravity.START : Gravity.END);
            li = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | (infoIzq ? Gravity.START : Gravity.END));
            li.setMargins(px(56), px(36), px(56), 0);
        }
        raiz.addView(info, li);

        // Zona de accesos (la arma cada disposición)
        zona = new FrameLayout(this);
        zona.setClipChildren(false);
        zona.setClipToPadding(false);
        raiz.addView(zona, new FrameLayout.LayoutParams(-1, -1));

        setContentView(raiz);
        construirFila();
    }

    void construirFila() {
        if (zona == null) return;
        zona.removeAllViews();
        primero = null;
        etiquetaGrande = null;
        switch (disposicion()) {
            case CARRUSEL: armarCarrusel(); break;
            case CATEGORIAS: armarCategorias(); break;
            case LATERAL: armarLateral(); break;
            case DOS_FILAS: armarDosFilas(); break;
            default: armarFila();
        }
        enfocarPrimero();
    }

    /** Accesos de una categoría (-1 = todos), sin las apps que no estén instaladas. */
    List<String[]> accesos(int cat) {
        ArrayList<String[]> l = new ArrayList<>();
        for (String[] a : ACCESOS) {
            if (cat >= 0 && Integer.parseInt(a[2]) != cat) continue;
            if (a[1].startsWith("_") || instalada(a[1])) l.add(a);
        }
        return l;
    }

    Drawable icono(String accion) { return accion.startsWith("_") ? iconoUtil(accion) : iconoApp(accion, null); }

    LinearLayout lineal(int orientacion) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(orientacion);
        l.setClipChildren(false);
        l.setClipToPadding(false);
        return l;
    }

    /** Una fila centrada abajo (la clásica). */
    void armarFila() {
        LinearLayout f = lineal(LinearLayout.HORIZONTAL);
        f.setGravity(Gravity.CENTER);
        f.setPadding(px(20), px(20), px(20), px(20));
        List<String[]> l = accesos(-1);
        // que entren todos en 1280: con muchos accesos las tarjetas se achican un poco
        int w = Math.min(122, 1240 / Math.max(1, l.size()) - 16), ic = Math.min(76, w - 34);
        for (String[] a : l) f.addView(mosaico(a[0], icono(a[1]), a[1], w, 138, ic, w < 115 ? 16 : 17, false, 1.12f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(0, 0, 0, px(34));
        zona.addView(f, lp);
    }

    /** Carrusel estilo PS5: íconos grandes sin texto, el enfocado crece, se centra y muestra su nombre grande. */
    void armarCarrusel() {
        etiquetaGrande = texto(40, t.claro ? t.texto : Color.WHITE, t.fuente, t.estiloFuente);
        if (!t.claro) etiquetaGrande.setShadowLayer(px(16), 0, 0, t.foco);
        FrameLayout.LayoutParams le = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        le.setMargins(0, 0, 0, px(262));
        zona.addView(etiquetaGrande, le);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        LinearLayout f = lineal(LinearLayout.HORIZONTAL);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setPadding(px(560), px(44), px(560), px(44));
        for (String[] a : accesos(-1)) f.addView(mosaico(a[0], icono(a[1]), a[1], 150, 150, 104, 0, false, 1.3f));
        hs.addView(f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(0, 0, 0, px(30));
        zona.addView(hs, lp);
    }

    /** Filas por categoría, estilo FLauncher. */
    void armarCategorias() {
        LinearLayout col = lineal(LinearLayout.VERTICAL);
        col.setPadding(px(44), 0, px(44), 0);
        for (int c = 0; c < CATEGORIAS_NOMBRES.length; c++) {
            List<String[]> l = accesos(c);
            if (l.isEmpty()) continue;
            TextView tit = texto(22, t.claro ? t.textoFecha : t.foco, t.fuente, t.estiloFuente);
            tit.setText(CATEGORIAS_NOMBRES[c]);
            if (!t.claro) tit.setShadowLayer(px(8), 0, 0, t.foco);
            LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2);
            lt.setMargins(px(10), px(6), 0, px(4));
            col.addView(tit, lt);
            LinearLayout f = lineal(LinearLayout.HORIZONTAL);
            f.setPadding(0, px(8), 0, px(8));
            for (String[] a : l) f.addView(mosaico(a[0], icono(a[1]), a[1], 112, 120, 66, 15, false, 1.1f));
            col.addView(f);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.START);
        lp.setMargins(0, 0, 0, px(14));
        zona.addView(col, lp);
    }

    /** Barra lateral con lista de texto grande, estilo Steam Big Picture. */
    void armarLateral() {
        LinearLayout panel = lineal(LinearLayout.VERTICAL);
        panel.setPadding(px(26), px(34), px(30), px(20));
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{(t.relleno & 0xFFFFFF) | 0xF0000000, (t.relleno & 0xFFFFFF) | 0xC0000000, t.relleno & 0xFFFFFF}));
        TextView tit = texto(30, t.claro ? t.texto : Color.WHITE, t.fuente, t.estiloFuente);
        tit.setText("Maquinita");
        if (!t.claro) tit.setShadowLayer(px(12), 0, 0, t.foco);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-2, -2);
        lt.setMargins(px(12), 0, 0, px(16));
        panel.addView(tit, lt);
        for (String[] a : accesos(-1)) {
            View m = mosaico(a[0], icono(a[1]), a[1], -1, 58, 44, 24, true, 1.04f);
            LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(-1, px(58));
            lm.setMargins(0, px(3), px(20), px(3));
            m.setLayoutParams(lm);
            panel.addView(m);
        }
        zona.addView(panel, new FrameLayout.LayoutParams(px(430), -1, Gravity.START));
    }

    /** Dos filas de mosaicos anchos, estilo Switch. */
    void armarDosFilas() {
        List<String[]> l = accesos(-1);
        int mitad = (l.size() + 1) / 2;
        LinearLayout col = lineal(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        for (int r = 0; r < 2; r++) {
            LinearLayout f = lineal(LinearLayout.HORIZONTAL);
            f.setGravity(Gravity.CENTER);
            f.setPadding(0, px(8), 0, px(8));
            for (String[] a : (r == 0 ? l.subList(0, mitad) : l.subList(mitad, l.size())))
                f.addView(mosaico(a[0], icono(a[1]), a[1], 214, 100, 60, 20, true, 1.08f));
            col.addView(f);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        lp.setMargins(0, 0, 0, px(28));
        zona.addView(col, lp);
    }

    /**
     * Mosaico enfocable. w = -1 ocupa todo el ancho. textoTam = 0: sin nombre (el carrusel lo muestra aparte).
     * horizontal: ícono a la izquierda y nombre a la derecha.
     */
    View mosaico(final String nombre, Drawable ic, final String accion, int w, int h, int tamIcono,
                 float textoTam, boolean horizontal, final float escala) {
        LinearLayout m = new LinearLayout(this);
        m.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        m.setGravity(horizontal ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
        m.setFocusable(true);
        m.setClickable(true);
        m.setBackground(fondoMosaico());
        if (horizontal) m.setPadding(px(14), px(6), px(14), px(6));
        else m.setPadding(px(6), px(10), px(6), px(8));

        ImageView iv = new ImageView(this);
        iv.setImageDrawable(ic);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        m.addView(iv, new LinearLayout.LayoutParams(px(tamIcono), px(tamIcono)));

        if (textoTam > 0) {
            String fuenteNombre = horizontal && !t.fuente.equals("sans-serif-thin") ? t.fuente : "sans-serif-light";
            TextView tx = texto(textoTam, t.textoMosaico, fuenteNombre, Typeface.NORMAL);
            tx.setText(nombre);
            tx.setSingleLine(true);
            tx.setGravity(horizontal ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
            LinearLayout.LayoutParams lt = horizontal ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-1, -2);
            if (horizontal) lt.leftMargin = px(16); else lt.topMargin = px(4);
            m.addView(tx, lt);
        }
        m.setContentDescription(nombre);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w < 0 ? -1 : px(w), px(h));
        lp.setMargins(px(7), 0, px(7), 0);
        m.setLayoutParams(lp);
        if (primero == null) primero = m;

        m.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ejecutar(accion); }
        });
        m.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean foco) {
                escalar(v, foco || v.isHovered(), escala);
                if (foco) alEnfocar(v, nombre);
            }
        });
        m.setOnHoverListener(new View.OnHoverListener() {
            @Override public boolean onHover(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_HOVER_ENTER) { escalar(v, true, escala); alEnfocar(v, nombre); }
                else if (e.getAction() == MotionEvent.ACTION_HOVER_EXIT) escalar(v, v.isFocused(), escala);
                return false;
            }
        });
        return m;
    }

    void alEnfocar(View v, String nombre) {
        if (etiquetaGrande != null) etiquetaGrande.setText(nombre);
        if (v.getParent() != null && v.getParent().getParent() instanceof HorizontalScrollView) {
            HorizontalScrollView hs = (HorizontalScrollView) v.getParent().getParent();
            hs.smoothScrollTo(v.getLeft() + v.getWidth() / 2 - hs.getWidth() / 2, 0);
        }
    }

    void escalar(View v, boolean grande, float escala) {
        float s = grande ? escala : 1f;
        v.animate().scaleX(s).scaleY(s).setDuration(110).start();
        v.setElevation(grande ? px(10) : 0);
    }

    void ejecutar(String accion) {
        switch (accion) {
            case APPS: abrirApps(); break;
            case VIDEOS: startActivity(new Intent(this, Videoteca.class)); break;
            case MUSICA: startActivity(new Intent(this, Musica.class)); break;
            case ARCHIVOS: startActivity(new Intent(this, Explorador.class).putExtra("modo", "archivos")); break;
            case FONDOS: abrirFondos(); break;
            case LIBERAR: liberarRam(); break;
            case AJUSTES: menuAjustes(); break;
            default: if (!abrir(accion)) aviso("No está instalada");
        }
    }

    boolean abrir(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try { startActivity(i); return true; } catch (Exception e) { return false; }
    }

    void enfocarPrimero() {
        h.post(new Runnable() {
            @Override public void run() {
                if (primero != null && zona != null && zona.findFocus() == null) primero.requestFocus();
            }
        });
    }

    // ------------------------------------------------------------------ menú de ajustes

    void menuAjustes() {
        final boolean originales = sp.getBoolean("originales", false);
        String[] op = {
                "Tema: " + t.nombre,
                "Disposición de íconos: " + DISPOSICIONES[disposicion()] + (sp.getInt("dispo", -1) < 0 ? " (la del tema)" : ""),
                "Íconos: convertir las apps nuevas",
                "Íconos: rehacer todos (SVG → PNG)",
                originales ? "Íconos: usar los " + t.estilo.id + " vectorizados" : "Íconos: usar los originales",
                "Ajustes de Android",
                "Acerca de la Maquinita",
        };
        dialogo().setTitle("Ajustes del launcher").setItems(op, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                switch (w) {
                    case 0: elegirTema(); break;
                    case 1: elegirDisposicion(); break;
                    case 2: procesarIconos(false, true); break;
                    case 3: procesarIconos(true, true); break;
                    case 4:
                        sp.edit().putBoolean("originales", !originales).apply();
                        iconos.clear(); construirFila(); if (grilla != null) cargarApps();
                        break;
                    case 5:
                        if (!abrir("com.android.tv.settings")) {
                            try { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                            catch (Exception e) { aviso("No se pudo abrir Ajustes"); }
                        }
                        break;
                    case 6:
                        dialogo().setTitle("Maquinita").setMessage(
                                "Launcher liviano hecho a medida.\n\n" +
                                "Íconos vectorizados: " + RAIZ + "/svg\n" +
                                "Íconos PNG: " + RAIZ + "/iconos\n" +
                                "Tus fondos propios: " + DIR_FONDOS_PROPIOS + "\n\n" +
                                "Las apps nuevas se convierten solas al instalarlas.")
                                .setPositiveButton("Listo", null).show();
                        break;
                }
            }
        }).show();
    }

    void elegirDisposicion() {
        String[] op = new String[DISPOSICIONES.length + 1];
        op[0] = "Automática (la que trae el tema: " + DISPOSICIONES[t.disposicion] + ")";
        for (int i = 0; i < DISPOSICIONES.length; i++) op[i + 1] = DISPOSICIONES[i];
        dialogo().setTitle("Disposición de los íconos").setSingleChoiceItems(op, sp.getInt("dispo", -1) + 1,
                new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        d.dismiss();
                        sp.edit().putInt("dispo", w - 1).apply();
                        recreate();
                    }
                }).show();
    }

    void elegirTema() {
        String[] nombres = new String[TEMAS.length];
        int actual = 0;
        for (int i = 0; i < TEMAS.length; i++) { nombres[i] = TEMAS[i].nombre; if (TEMAS[i] == t) actual = i; }
        dialogo().setTitle("Elegí un tema").setSingleChoiceItems(nombres, actual, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                d.dismiss();
                if (TEMAS[w] == t) return;
                sp.edit().putInt("tema", w).apply();
                aplicarFondoTema(TEMAS[w]);
                recreate();
            }
        }).show();
    }

    void aplicarFondoTema(Tema nt) {
        // Fondo del tema nuevo, usando la composición del tema (claro u oscuro)
        Tema viejo = t;
        t = nt;
        aplicarFondo("a:" + nt.id + "/1.jpg", false);
        t = viejo;
    }

    AlertDialog.Builder dialogo() { return dialogoGrande(this, t.claro); }

    /** Diálogo con letra grande: en la tele a 107 dpi el tamaño normal no se lee desde el sillón. */
    static AlertDialog.Builder dialogoGrande(Activity a, boolean claro) {
        int estilo = claro ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Dialog_Alert;
        android.view.ContextThemeWrapper ctx = new android.view.ContextThemeWrapper(a, estilo);
        android.content.res.Configuration cfg = new android.content.res.Configuration();
        cfg.fontScale = 1.7f;
        ctx.applyOverrideConfiguration(cfg);
        return new AlertDialog.Builder(ctx, estilo);
    }

    // ------------------------------------------------------------------ íconos

    File dirPng() { return new File(RAIZ + "/iconos/" + t.estilo.id); }
    File dirSvg() { return new File(RAIZ + "/svg/" + t.estilo.id); }

    Drawable iconoApp(String pkg, ResolveInfo ri) {
        Drawable d = iconos.get(pkg);
        if (d != null) return d;
        boolean originales = sp.getBoolean("originales", false);
        if (!originales) d = png(new File(dirPng(), pkg + ".png"));
        if (d == null) {
            Drawable orig = null;
            try { orig = ri != null ? ri.loadIcon(getPackageManager()) : getPackageManager().getApplicationIcon(pkg); }
            catch (Exception ignored) {}
            if (orig == null) orig = emoji("?", px(76));
            d = originales || t.estilo.glow < 0.9f ? orig : resplandor(orig);
        }
        iconos.put(pkg, d);
        return d;
    }

    Drawable iconoUtil(String clave) {
        Drawable d = iconos.get(clave);
        if (d != null) return d;
        if (!sp.getBoolean("originales", false)) d = png(new File(dirPng(), clave + ".png"));
        if (d == null) d = fuenteUtil(clave, px(76));
        iconos.put(clave, d);
        return d;
    }

    /** Dibujo base de los botones propios (también es lo que se vectoriza). Emojis por código para no romper el encoding. */
    Drawable fuenteUtil(String clave, int tam) {
        switch (clave) {
            case APPS: return dibujoApps(tam);
            case VIDEOS: return emoji(cp(0x1F3AC), tam);              // claqueta
            case MUSICA: return emoji(cp(0x1F3A7), tam);              // auriculares
            case ARCHIVOS: return emoji(cp(0x1F4C2), tam);            // carpeta abierta
            case FONDOS: return emoji(cp(0x1F3A8), tam);              // paleta
            case LIBERAR: return emoji(cp(0x26A1), tam);              // rayo
            default: return emoji(cp(0x2699) + cp(0xFE0F), tam);      // engranaje
        }
    }

    static String cp(int codigo) { return new String(Character.toChars(codigo)); }

    Drawable png(File f) {
        if (!f.isFile()) return null;
        Bitmap b = BitmapFactory.decodeFile(f.getPath());
        return b == null ? null : new BitmapDrawable(getResources(), b);
    }

    /** Ícono original con un resplandor neón detrás (mientras no exista el vectorizado). */
    Drawable resplandor(Drawable orig) {
        int s = px(76), m = Math.round(s * 0.14f);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Bitmap solo = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        orig.setBounds(m, m, s - m, s - m);
        orig.draw(new Canvas(solo));
        Canvas c = new Canvas(b);
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setMaskFilter(new BlurMaskFilter(m * 0.9f, BlurMaskFilter.Blur.OUTER));
        glow.setColor(t.foco);
        c.drawBitmap(solo.extractAlpha(glow, new int[2]), 0, 0, glow);
        c.drawBitmap(solo, 0, 0, null);
        solo.recycle();
        return new BitmapDrawable(getResources(), b);
    }

    /**
     * Toma el ícono de cada app (y de los botones propios), lo vectoriza a SVG y lo pinta en PNG
     * con el estilo del tema. todos=false: solo los que falten.
     */
    void procesarIconos(final boolean todos, final boolean avisar) {
        if (procesando) { otraVez = true; return; }
        procesando = true;
        final Neon.Estilo estilo = t.estilo;
        final File png = dirPng(), svg = dirSvg();
        if (avisar) aviso("Convirtiendo íconos a " + estilo.id + "…");
        new Thread(new Runnable() {
            @Override public void run() {
                int hechos = 0, fallas = 0;
                try {
                    PackageManager pm = getPackageManager();
                    LinkedHashMap<String, Drawable> fuentes = new LinkedHashMap<>();
                    for (String k : UTILES) fuentes.put(k, null);
                    HashMap<String, ResolveInfo> ris = new HashMap<>();
                    for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                            String p = ri.activityInfo.packageName;
                            if (!p.equals(getPackageName()) && !ris.containsKey(p)) { ris.put(p, ri); fuentes.put(p, null); }
                        }
                    }
                    for (Map.Entry<String, Drawable> e : fuentes.entrySet()) {
                        String clave = e.getKey();
                        if (!todos && new File(png, clave + ".png").isFile()) continue;
                        try {
                            Drawable d = clave.startsWith("_") ? fuenteUtil(clave, Neon.R) : ris.get(clave).loadIcon(pm);
                            if (Neon.procesar(d, clave, estilo, svg, png)) hechos++; else fallas++;
                        } catch (Throwable ex) { fallas++; }
                    }
                } finally {
                    procesando = false;
                }
                final int n = hechos, f = fallas;
                h.post(new Runnable() {
                    @Override public void run() {
                        if (n > 0) { iconos.clear(); construirFila(); if (grilla != null) cargarApps(); }
                        if (avisar || n > 0) aviso(n == 0 ? "No había íconos nuevos" : "Íconos listos: " + n + (f > 0 ? " (" + f + " sin cambio)" : ""));
                        if (otraVez) { otraVez = false; procesarIconos(false, false); }
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------ todas las apps

    static class App { String nombre, pkg; ResolveInfo ri; }

    FrameLayout capa(String titulo, String ayuda) {
        FrameLayout c = new FrameLayout(this);
        c.setBackgroundColor(t.capa);
        c.setClickable(true);
        TextView ti = texto(34, t.claro ? t.texto : Color.WHITE, t.fuente, t.estiloFuente);
        ti.setText(titulo);
        if (!t.claro) ti.setShadowLayer(px(14), 0, 0, t.foco);
        FrameLayout.LayoutParams lt = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lt.setMargins(px(56), px(30), 0, 0);
        c.addView(ti, lt);
        TextView ay = texto(16, t.claro ? 0xAA5A4E7A : 0xAAFFFFFF, "sans-serif-light", Typeface.NORMAL);
        ay.setText(ayuda);
        FrameLayout.LayoutParams la = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        la.setMargins(0, px(46), px(56), 0);
        c.addView(ay, la);
        return c;
    }

    GridView grilla(int columnas) {
        GridView g = new GridView(this);
        g.setNumColumns(columnas);
        g.setVerticalSpacing(px(14));
        g.setHorizontalSpacing(px(14));
        g.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        g.setSelector(fondoSeleccion());
        g.setDrawSelectorOnTop(false);
        g.setClipToPadding(false);
        g.setPadding(px(48), px(10), px(48), px(30));
        return g;
    }

    void abrirApps() {
        if (capaApps == null) {
            capaApps = capa("Todas las apps", "Mantener apretado: info de la app (borrar caché, desinstalar)  ·  Atrás: volver");
            grilla = grilla(7);
            grilla.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                    if (!abrir(apps.get(pos).pkg)) aviso("No se pudo abrir");
                }
            });
            grilla.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
                @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                    try {
                        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + apps.get(pos).pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e) { aviso("No se pudo abrir la info"); }
                    return true;
                }
            });
            FrameLayout.LayoutParams lg = new FrameLayout.LayoutParams(-1, -1);
            lg.topMargin = px(100);
            capaApps.addView(grilla, lg);
            raiz.addView(capaApps, new FrameLayout.LayoutParams(-1, -1));
            cargarApps();
        }
        capaApps.setVisibility(View.VISIBLE);
        grilla.requestFocus();
        grilla.setSelection(0);
    }

    void cargarApps() {
        PackageManager pm = getPackageManager();
        HashSet<String> vistos = new HashSet<>();
        apps.clear();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String p = ri.activityInfo.packageName;
                if (p.equals(getPackageName()) || !vistos.add(p)) continue;
                App a = new App();
                a.pkg = p; a.ri = ri; a.nombre = String.valueOf(ri.loadLabel(pm));
                apps.add(a);
            }
        }
        Collections.sort(apps, new Comparator<App>() {
            @Override public int compare(App x, App y) { return x.nombre.compareToIgnoreCase(y.nombre); }
        });
        grilla.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return apps.size(); }
            @Override public Object getItem(int i) { return apps.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) {
                LinearLayout c = (LinearLayout) cv;
                if (c == null) {
                    c = new LinearLayout(Principal.this);
                    c.setOrientation(LinearLayout.VERTICAL);
                    c.setGravity(Gravity.CENTER);
                    c.setPadding(px(6), px(12), px(6), px(10));
                    c.addView(new ImageView(Principal.this), new LinearLayout.LayoutParams(px(70), px(70)));
                    TextView tx = texto(16, t.claro ? t.texto : Color.WHITE, "sans-serif-light", Typeface.NORMAL);
                    tx.setSingleLine(true);
                    tx.setGravity(Gravity.CENTER);
                    LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-1, -2);
                    lt.topMargin = px(6);
                    c.addView(tx, lt);
                }
                App a = apps.get(i);
                ((ImageView) c.getChildAt(0)).setImageDrawable(iconoApp(a.pkg, a.ri));
                ((TextView) c.getChildAt(1)).setText(a.nombre);
                return c;
            }
        });
    }

    // ------------------------------------------------------------------ galería de fondos

    static final class Fondo { String src, tema; Bitmap mini; }
    final List<Fondo> fondos = new ArrayList<>();

    void abrirFondos() {
        if (capaFondos == null) {
            capaFondos = capa("Fondos", "Elegí uno con OK  ·  Tus imágenes: " + DIR_FONDOS_PROPIOS + "  ·  Atrás: volver");
            grillaFondos = grilla(4);
            grillaFondos.setVerticalSpacing(px(18));
            grillaFondos.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                    aplicarFondo(fondos.get(pos).src, true);
                }
            });
            FrameLayout.LayoutParams lg = new FrameLayout.LayoutParams(-1, -1);
            lg.topMargin = px(100);
            capaFondos.addView(grillaFondos, lg);
            raiz.addView(capaFondos, new FrameLayout.LayoutParams(-1, -1));
            cargarFondos();
        }
        capaFondos.setVisibility(View.VISIBLE);
        grillaFondos.requestFocus();
    }

    void cargarFondos() {
        fondos.clear();
        ArrayList<Tema> orden = new ArrayList<>(Arrays.asList(TEMAS));
        orden.remove(t);
        orden.add(0, t);                      // primero los del tema actual
        for (Tema x : orden) {
            try {
                String[] fs = getAssets().list("fondos/" + x.id);
                Arrays.sort(fs);
                for (String f : fs) { Fondo fo = new Fondo(); fo.src = "a:" + x.id + "/" + f; fo.tema = x.nombre; fondos.add(fo); }
            } catch (Exception ignored) {}
        }
        File[] propios = new File(DIR_FONDOS_PROPIOS).listFiles();
        if (propios != null) {
            Arrays.sort(propios);
            for (File f : propios) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) {
                    Fondo fo = new Fondo(); fo.src = "f:" + f.getPath(); fo.tema = "Tus fondos"; fondos.add(fo);
                }
            }
        }
        final BaseAdapter ad = new BaseAdapter() {
            @Override public int getCount() { return fondos.size(); }
            @Override public Object getItem(int i) { return fondos.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) {
                LinearLayout c = (LinearLayout) cv;
                if (c == null) {
                    c = new LinearLayout(Principal.this);
                    c.setOrientation(LinearLayout.VERTICAL);
                    c.setGravity(Gravity.CENTER);
                    c.setPadding(px(8), px(8), px(8), px(6));
                    ImageView iv = new ImageView(Principal.this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    c.addView(iv, new LinearLayout.LayoutParams(-1, px(146)));
                    TextView tx = texto(15, t.claro ? t.texto : 0xDDFFFFFF, "sans-serif-light", Typeface.NORMAL);
                    tx.setSingleLine(true);
                    tx.setGravity(Gravity.CENTER);
                    c.addView(tx, new LinearLayout.LayoutParams(-1, -2));
                }
                Fondo f = fondos.get(i);
                ((ImageView) c.getChildAt(0)).setImageBitmap(f.mini);
                ((TextView) c.getChildAt(1)).setText((i + 1) + " · " + f.tema);
                return c;
            }
        };
        grillaFondos.setAdapter(ad);
        final List<Fondo> lista = new ArrayList<>(fondos);
        // miniaturas en segundo plano (pequeñas, RGB_565)
        new Thread(new Runnable() {
            @Override public void run() {
                for (int i = 0; i < lista.size(); i++) {
                    Fondo f = lista.get(i);
                    if (f.mini != null || capaFondos == null) continue;
                    f.mini = leer(f.src, 320, Bitmap.Config.RGB_565);
                    if (i % 4 == 3 || i == lista.size() - 1) h.post(new Runnable() { @Override public void run() { ad.notifyDataSetChanged(); } });
                }
            }
        }).start();
    }

    Bitmap leer(String src, int anchoMin, Bitmap.Config cfg) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = abrirFuente(src);
            BitmapFactory.decodeStream(in, null, o);
            in.close();
            int s = 1;
            while (o.outWidth / (s * 2) >= anchoMin) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            o.inPreferredConfig = cfg;
            in = abrirFuente(src);
            Bitmap b = BitmapFactory.decodeStream(in, null, o);
            in.close();
            return b;
        } catch (Exception e) { return null; }
    }

    InputStream abrirFuente(String src) throws Exception {
        return src.startsWith("a:") ? getAssets().open("fondos/" + src.substring(2)) : new FileInputStream(src.substring(2));
    }

    /** Pone un fondo: lo encaja a la pantalla y rellena el resto que pide Android con la misma imagen difuminada. */
    void aplicarFondo(final String src, final boolean avisar) {
        if (avisar) aviso("Poniendo fondo…");
        final boolean claro = t.claro;
        new Thread(new Runnable() {
            @Override public void run() {
                Bitmap img = leer(src, anchoPx, Bitmap.Config.ARGB_8888);
                if (img == null) { if (avisar) avisoUi("No se pudo leer la imagen"); return; }
                try {
                    WallpaperManager wm = WallpaperManager.getInstance(Principal.this);
                    int dw = Math.max(anchoPx, wm.getDesiredMinimumWidth());
                    int dh = Math.max(altoPx, wm.getDesiredMinimumHeight());
                    Bitmap out = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(out);
                    Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
                    // relleno difuminado: achicar mucho y volver a agrandar
                    Bitmap chico = Bitmap.createScaledBitmap(img, 24, 14, true);
                    c.drawBitmap(chico, null, new Rect(0, 0, dw, dh), p);
                    chico.recycle();
                    c.drawColor(claro ? 0x88FFFFFF : 0xA6000000);
                    // imagen principal cubriendo la pantalla, centrada
                    float esc = Math.max(anchoPx / (float) img.getWidth(), altoPx / (float) img.getHeight());
                    float w = img.getWidth() * esc, hh = img.getHeight() * esc;
                    float x = (dw - w) / 2f, y = (dh - hh) / 2f;
                    c.drawBitmap(img, null, new RectF(x, y, x + w, y + hh), p);
                    img.recycle();
                    wm.setBitmap(out);
                    out.recycle();
                    sp.edit().putString("fondo", src).apply();
                    if (avisar) avisoUi("Fondo listo");
                } catch (Throwable e) {
                    if (avisar) avisoUi("No se pudo poner el fondo");
                }
            }
        }).start();
    }

    // ------------------------------------------------------------------ capas

    boolean capaVisible() {
        return (capaApps != null && capaApps.getVisibility() == View.VISIBLE)
                || (capaFondos != null && capaFondos.getVisibility() == View.VISIBLE);
    }

    void cerrarCapas() {
        boolean habia = capaVisible();
        if (capaApps != null) capaApps.setVisibility(View.GONE);
        if (capaFondos != null) {
            // las miniaturas ocupan RAM: se liberan al cerrar
            raiz.removeView(capaFondos);
            capaFondos = null;
            grillaFondos = null;
            for (Fondo f : fondos) if (f.mini != null) { f.mini.recycle(); f.mini = null; }
            fondos.clear();
        }
        if (habia) enfocarPrimero();
    }

    // ------------------------------------------------------------------ RAM y textos

    void liberarRam() {
        aviso("Liberando memoria…");
        new Thread(new Runnable() {
            @Override public void run() {
                ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
                long antes = libreMb(am);
                for (ApplicationInfo ai : getPackageManager().getInstalledApplications(0)) {
                    if (ai.packageName.equals(getPackageName())) continue;
                    try { am.killBackgroundProcesses(ai.packageName); } catch (Exception ignored) {}
                }
                System.gc();
                try { Thread.sleep(800); } catch (InterruptedException ignored) {}
                long despues = libreMb(am);
                avisoUi("RAM libre: " + antes + " → " + despues + " MB");
                h.post(new Runnable() { @Override public void run() { actualizarInfo(); } });
            }
        }).start();
    }

    long libreMb(ActivityManager am) {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem / (1024 * 1024);
    }

    void actualizarReloj() {
        Date d = new Date();
        reloj.setText(new SimpleDateFormat("HH:mm", ES).format(d));
        String f = new SimpleDateFormat("EEEE d 'de' MMMM", ES).format(d);
        fecha.setText(f.substring(0, 1).toUpperCase(ES) + f.substring(1));
    }

    void actualizarInfo() {
        String ip = ip();
        info.setText("RAM libre " + libreMb((ActivityManager) getSystemService(ACTIVITY_SERVICE)) + " MB\n" + (ip == null ? "Sin red" : ip));
    }

    static String ip() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) if (a instanceof Inet4Address) return a.getHostAddress();
            }
        } catch (Exception ignored) {}
        return null;
    }

    // ------------------------------------------------------------------ dibujo

    int px(float unidades) { return Math.round(unidades * u); }

    TextView texto(float tam, int color, String fuente, int estilo) {
        TextView tx = new TextView(this);
        tx.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(tam));
        tx.setTextColor(color);
        tx.setTypeface(Typeface.create(fuente, estilo));
        tx.setIncludeFontPadding(false);
        return tx;
    }

    View degrade(int[] colores) {
        View v = new View(this);
        v.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colores));
        return v;
    }

    Drawable fondoMosaico() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, caja(t.rellenoFoco, t.hover, 4));
        s.addState(new int[]{android.R.attr.state_focused}, caja(t.rellenoFoco, t.foco, 4));
        s.addState(new int[]{android.R.attr.state_hovered}, caja(t.rellenoFoco, t.hover, 3));
        s.addState(new int[]{}, caja(t.relleno, t.borde, 1));
        return s;
    }

    Drawable fondoSeleccion() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, caja(t.rellenoFoco, t.hover, 4));
        s.addState(new int[]{}, caja(t.rellenoFoco, t.foco, 4));
        return s;
    }

    GradientDrawable caja(int relleno, int borde, float grosor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(relleno);
        g.setCornerRadius(px(20));
        g.setStroke(Math.max(1, px(grosor)), borde);
        return g;
    }

    boolean instalada(String pkg) {
        try { return getPackageManager().getApplicationInfo(pkg, 0).enabled; } catch (Exception e) { return false; }
    }

    Drawable emoji(String e, int s) {
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(s * 0.74f);
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(Color.WHITE);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(e, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2f, p);
        return new BitmapDrawable(getResources(), b);
    }

    Drawable dibujoApps(int s) {
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float paso = s / 3f, lado = paso * 0.68f, r = lado * 0.28f;
        int[] colores = {0xFF2BF3FF, 0xFF9B5CFF, 0xFFFF2BD6};
        for (int f = 0; f < 3; f++) for (int k = 0; k < 3; k++) {
            p.setColor(colores[(f + k) % 3]);
            float x = k * paso + (paso - lado) / 2f, y = f * paso + (paso - lado) / 2f;
            c.drawRoundRect(new RectF(x, y, x + lado, y + lado), r, r, p);
        }
        return new BitmapDrawable(getResources(), b);
    }

    void ocultarBarras() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    void aviso(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    void avisoUi(final String s) { h.post(new Runnable() { @Override public void run() { aviso(s); } }); }
}
