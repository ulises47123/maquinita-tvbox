package com.maquinita.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Videoteca: los videos de la maquinita, del pendrive y de la tarjeta como en un centro multimedia.
 * Filas de portadas (sacadas de un cuadro del propio video), "Seguir viendo" con barra de avance,
 * carpetas con varios videos como series. Todo local, sin servidor ni internet.
 * Las portadas se guardan chicas (256×144, RGB_565) en la caché para no gastar RAM.
 */
public class Videoteca extends Activity {

    static final int VIDEO = 0, AUDIO = 1, CARPETA = 2, VER_TODO = 3, EXPLORAR = 4;
    static final int MAX_FILA = 24;
    static final int MINI_W = 256, MINI_H = 144;

    static final class Item {
        int clase;
        String ruta, titulo, detalle = "";
        long fecha, tam;
        int temporada = -1, capitulo = -1, anio = -1;
        List<Item> hijos;   // carpeta o "ver todo"
    }

    Principal.Tema t;
    SharedPreferences sp, durs;
    float u;
    int fondoColor;
    final Handler h = new Handler();
    final ExecutorService disco = Executors.newSingleThreadExecutor();
    final ExecutorService generar = Executors.newSingleThreadExecutor();
    final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    File dirMinis;

    FrameLayout raiz;
    ImageView fondo;
    TextView tTitulo, tInfo, tReloj, tVacio;
    ScrollView scroll;
    LinearLayout filas;
    GridView grilla;
    TextView tGrilla;
    LinearLayout panelGrilla;

    List<Item> videos = new ArrayList<>(), audios = new ArrayList<>();
    Item enFoco;
    String focoGuardado;
    boolean buscando;

    // ------------------------------------------------------------------ armado

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("m", MODE_PRIVATE);
        durs = getSharedPreferences("videoteca", MODE_PRIVATE);
        t = Principal.TEMAS[Math.max(0, Math.min(Principal.TEMAS.length - 1, sp.getInt("tema", 0)))];
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        u = dm.widthPixels / 1280f;
        fondoColor = t.claro ? 0xFFF2F0F7 : (t.capa | 0xFF000000);
        dirMinis = new File(getCacheDir(), "portadas");
        dirMinis.mkdirs();

        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(fondoColor);

        // Fondo grande: la portada del video elegido, oscurecida
        fondo = new ImageView(this);
        fondo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        fondo.setAlpha(0.45f);
        raiz.addView(fondo, new FrameLayout.LayoutParams(-1, -1));
        View velo = new View(this);
        velo.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{fondoColor, (fondoColor & 0x00FFFFFF) | 0xB0000000, (fondoColor & 0x00FFFFFF) | 0x40000000}));
        raiz.addView(velo, new FrameLayout.LayoutParams(-1, -1));
        View velo2 = new View(this);
        velo2.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{fondoColor, fondoColor, (fondoColor & 0x00FFFFFF)}));
        FrameLayout.LayoutParams lv = new FrameLayout.LayoutParams(-1, px(470), Gravity.BOTTOM);
        raiz.addView(velo2, lv);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(col, new FrameLayout.LayoutParams(-1, -1));

        // Cabecera: datos de lo que está elegido
        FrameLayout cab = new FrameLayout(this);
        cab.setPadding(px(56), px(34), px(56), px(10));
        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        TextView etiqueta = texto(18, t.foco, "sans-serif");
        etiqueta.setText("VIDEOS");
        etiqueta.setLetterSpacing(0.3f);
        textos.addView(etiqueta);
        tTitulo = texto(44, t.claro ? 0xFF15121F : Color.WHITE, t.fuente);
        tTitulo.setMaxLines(2);
        tTitulo.setShadowLayer(px(12), 0, 0, t.claro ? 0 : 0xAA000000);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(px(860), -2);
        lt.topMargin = px(10);
        textos.addView(tTitulo, lt);
        tInfo = texto(19, t.claro ? 0xAA15121F : 0xCCFFFFFF, "sans-serif-light");
        tInfo.setMaxLines(2);
        LinearLayout.LayoutParams li = new LinearLayout.LayoutParams(px(860), -2);
        li.topMargin = px(10);
        textos.addView(tInfo, li);
        cab.addView(textos);
        tReloj = texto(26, t.claro ? 0xFF15121F : Color.WHITE, "sans-serif-thin");
        cab.addView(tReloj, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
        col.addView(cab, new LinearLayout.LayoutParams(-1, px(200)));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setPadding(0, 0, 0, px(60));
        filas = new LinearLayout(this);
        filas.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(filas);
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        // Pantalla de grilla (una carpeta o "ver todo")
        panelGrilla = new LinearLayout(this);
        panelGrilla.setOrientation(LinearLayout.VERTICAL);
        panelGrilla.setVisibility(View.GONE);
        tGrilla = texto(24, t.foco, "sans-serif-light");
        tGrilla.setPadding(px(56), 0, px(56), px(8));
        panelGrilla.addView(tGrilla);
        grilla = new GridView(this);
        grilla.setNumColumns(4);
        grilla.setVerticalSpacing(px(14));
        grilla.setHorizontalSpacing(px(20));
        grilla.setPadding(px(50), px(12), px(50), px(40));
        grilla.setClipToPadding(false);
        grilla.setVerticalScrollBarEnabled(false);
        grilla.setDrawSelectorOnTop(true);
        GradientDrawable sel = new GradientDrawable();
        sel.setColor(0);
        sel.setStroke(px(4), t.foco);
        sel.setCornerRadius(px(12));
        grilla.setSelector(sel);
        panelGrilla.addView(grilla, new LinearLayout.LayoutParams(-1, -1));
        col.addView(panelGrilla, new LinearLayout.LayoutParams(-1, 0, 1));

        tVacio = texto(24, t.claro ? 0x9915121F : 0xAAFFFFFF, "sans-serif-light");
        tVacio.setGravity(Gravity.CENTER);
        tVacio.setVisibility(View.GONE);
        raiz.addView(tVacio, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

        setContentView(raiz);
        tTitulo.setText("Buscando videos…");

        IntentFilter fu = new IntentFilter();
        fu.addAction(Intent.ACTION_MEDIA_MOUNTED);
        fu.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        fu.addAction(Intent.ACTION_MEDIA_REMOVED);
        fu.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        fu.addDataScheme("file");
        registerReceiver(unidades, fu);
        buscar();
    }

    final BroadcastReceiver unidades = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { h.postDelayed(new Runnable() { @Override public void run() { buscar(); } }, 1500); }
    };

    final Runnable reloj = new Runnable() {
        @Override public void run() {
            tReloj.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
            h.postDelayed(this, 20000);
        }
    };

    @Override protected void onResume() {
        super.onResume();
        h.post(reloj);
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(reloj);
    }

    @Override protected void onRestart() {
        super.onRestart();
        // al volver del reproductor: actualizar "Seguir viendo" sin volver a recorrer las carpetas
        if (!buscando && panelGrilla.getVisibility() != View.VISIBLE) {
            focoGuardado = enFoco != null ? clave(enFoco) : null;
            armarFilas();
        } else if (panelGrilla.getVisibility() == View.VISIBLE) {
            ((BaseAdapter) grilla.getAdapter()).notifyDataSetChanged();
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(unidades); } catch (Exception ignored) {}
        h.removeCallbacksAndMessages(null);
        disco.shutdownNow();
        generar.shutdownNow();
        cache.evictAll();
    }

    // ------------------------------------------------------------------ búsqueda de archivos

    void buscar() {
        if (buscando) return;
        buscando = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Item> vs = new ArrayList<>(), as = new ArrayList<>();
                for (File r : raices()) recorrer(r, 0, vs, as);
                h.post(new Runnable() {
                    @Override public void run() {
                        buscando = false;
                        videos = vs; audios = as;
                        armarFilas();
                    }
                });
            }
        }, "videoteca").start();
    }

    static List<File> raices() {
        List<File> l = new ArrayList<>();
        l.add(new File("/sdcard"));
        File[] st = new File("/storage").listFiles();
        if (st != null) for (File s : st) {
            String n = s.getName();
            if (!n.equals("emulated") && !n.equals("self") && s.canRead()) l.add(s);
        }
        for (String usb : new String[]{"/mnt/usb_storage", "/mnt/external_sd", "/mnt/usbhost"}) {
            File f = new File(usb);
            File[] hijos = f.listFiles();
            if (hijos != null && hijos.length > 0) l.add(f);
        }
        return l;
    }

    void recorrer(File dir, int nivel, List<Item> vs, List<Item> as) {
        if (nivel > 7 || vs.size() + as.size() > 6000) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (nivel == 0 && (n.equals("Android") || n.equals("Maquinita") || n.equals("LOST.DIR"))) continue;
                recorrer(f, nivel + 1, vs, as);
                continue;
            }
            if (n.endsWith(Explorador.PARCIAL)) continue;
            int tp = Explorador.tipo(n);
            if (tp != Explorador.VIDEO_T && tp != Explorador.AUDIO_T) continue;
            if (tp == Explorador.AUDIO_T && f.length() < 100 * 1024) continue;   // sonidos de notificación y cosas así
            Item it = new Item();
            it.clase = tp == Explorador.VIDEO_T ? VIDEO : AUDIO;
            it.ruta = f.getPath();
            it.fecha = f.lastModified();
            it.tam = f.length();
            nombrar(it, n, f.getParentFile().getName());
            (it.clase == VIDEO ? vs : as).add(it);
        }
    }

    // ------------------------------------------------------------------ nombres lindos

    static final Pattern EPISODIO = Pattern.compile("(?i)\\bs(\\d{1,2})\\s*e(\\d{1,3})\\b|\\b(\\d{1,2})x(\\d{2,3})\\b");
    static final Pattern CAPITULO = Pattern.compile("(?i)\\b(?:cap(?:itulo|ítulo)?|ep(?:isodio)?|episode)\\s*[.#-]?\\s*(\\d{1,3})\\b");
    static final Pattern ANIO = Pattern.compile("(?<![0-9])((?:19|20)\\d\\d)(?![0-9])");
    static final Pattern BASURA = Pattern.compile("(?i)\\b(2160p|1080p|720p|480p|4k|uhd|x264|x265|h\\.?264|h\\.?265|hevc|web-?dl|web-?rip|bluray|blu-ray|brrip|bdrip|dvdrip|hdrip|hdtv|aac|ac3|dts|dual|latino|castellano|spanish|subs?|subtitulado|yts|rarbg)\\b.*");
    static final Pattern CODIGO = Pattern.compile("(?i)^(?:[0-9a-f]{12,}|vid[-_]?\\d{6,}.*|img[-_]?\\d+.*|\\d{8}[-_]\\d{6}.*|wupp_.*|video[-_]?\\d{8,}.*)$");

    static void nombrar(Item it, String archivo, String carpeta) {
        String n = archivo;
        int p = n.lastIndexOf('.');
        if (p > 0) n = n.substring(0, p);
        final String base = n;
        Matcher m = EPISODIO.matcher(n);
        String antes = null;
        if (m.find()) {
            it.temporada = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(3));
            it.capitulo = Integer.parseInt(m.group(2) != null ? m.group(2) : m.group(4));
            antes = n.substring(0, m.start());
        } else {
            m = CAPITULO.matcher(n);
            if (m.find()) { it.capitulo = Integer.parseInt(m.group(1)); antes = n.substring(0, m.start()); }
        }
        Matcher a = ANIO.matcher(n);
        if (a.find() && a.start() > 0) { it.anio = Integer.parseInt(a.group(1)); n = n.substring(0, a.start()); }
        if (antes != null && it.anio < 0) n = antes;
        n = BASURA.matcher(n).replaceAll("");
        n = n.replaceAll("[\\s._(\\[-]+$", "");   // lo que queda colgando: "El_Viaje_("
        n = n.replaceAll("[\\[(][^\\])]*[\\])]", " ").replace('_', ' ').replace('.', ' ')
                .replaceAll("\\s+-\\s*$", "").replaceAll("\\s+", " ").trim();
        if (n.isEmpty() || CODIGO.matcher(base).matches()) {
            // nombre que no dice nada (código de WhatsApp, cámara…): usar la fecha
            n = "Video del " + new SimpleDateFormat("d/M/yyyy HH:mm", Locale.getDefault()).format(new Date(new File(it.ruta).lastModified()));
            if (it.clase == AUDIO) n = "Audio del" + n.substring(8);
        }
        if (it.capitulo >= 0 && (antes == null || antes.replaceAll("[\\s._-]", "").isEmpty())) n = carpeta;   // "S01E02.mkv" suelto
        it.titulo = n;
    }

    static String nombreCapitulo(Item it) {
        if (it.capitulo < 0) return null;
        return (it.temporada >= 0 ? "T" + it.temporada + " · " : "") + "Cap. " + it.capitulo;
    }

    // ------------------------------------------------------------------ filas

    void armarFilas() {
        filas.removeAllViews();
        List<Item> seguir = new ArrayList<>(), recientes = new ArrayList<>(videos), sueltos = new ArrayList<>();
        Map<String, List<Item>> porCarpeta = new LinkedHashMap<>();
        for (Item v : videos) {
            if (sp.getInt("pos:" + v.ruta, 0) > 0) seguir.add(v);
            String d = new File(v.ruta).getParent();
            List<Item> l = porCarpeta.get(d);
            if (l == null) porCarpeta.put(d, l = new ArrayList<>());
            l.add(v);
        }
        Collections.sort(seguir, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return Long.compare(sp.getLong("vis:" + b.ruta, 0), sp.getLong("vis:" + a.ruta, 0)); }
        });
        Collections.sort(recientes, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return Long.compare(b.fecha, a.fecha); }
        });
        List<Item> carpetas = new ArrayList<>();
        for (Map.Entry<String, List<Item>> e : porCarpeta.entrySet()) {
            List<Item> l = e.getValue();
            if (l.size() >= 2 && !esCarpetaGeneral(e.getKey())) {
                Collections.sort(l, NATURAL);
                Item c = new Item();
                c.clase = CARPETA;
                c.ruta = e.getKey();
                c.titulo = new File(e.getKey()).getName().replace('_', ' ').replace('.', ' ').trim();
                c.hijos = l;
                long tam = 0, fecha = 0;
                for (Item x : l) { tam += x.tam; fecha = Math.max(fecha, x.fecha); }
                c.tam = tam; c.fecha = fecha;
                carpetas.add(c);
            } else sueltos.addAll(l);
        }
        Collections.sort(carpetas, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return a.titulo.compareToIgnoreCase(b.titulo); }
        });
        Collections.sort(sueltos, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return a.titulo.compareToIgnoreCase(b.titulo); }
        });
        List<Item> musica = new ArrayList<>(audios);
        Collections.sort(musica, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) { return Long.compare(b.fecha, a.fecha); }
        });

        View primero = null;
        if (!seguir.isEmpty()) primero = fila("Seguir viendo", seguir, primero);
        if (recientes.size() > 3 || (seguir.isEmpty() && !recientes.isEmpty()))
            primero = fila("Agregados hace poco", recientes.subList(0, Math.min(12, recientes.size())), primero);
        if (!carpetas.isEmpty()) primero = fila("Series y carpetas", carpetas, primero);
        if (!sueltos.isEmpty()) primero = fila("Películas y videos", sueltos, primero);
        if (!musica.isEmpty()) primero = fila("Música", musica, primero);
        Item ex = new Item();
        ex.clase = EXPLORAR;
        ex.titulo = "Explorar carpetas";
        ex.detalle = "Ver todo como archivos: memoria, pendrive y tarjeta";
        List<Item> mas = new ArrayList<>();
        mas.add(ex);
        primero = fila("Más", mas, primero);

        boolean vacio = videos.isEmpty() && audios.isEmpty();
        tVacio.setVisibility(vacio ? View.VISIBLE : View.GONE);
        tVacio.setText(vacio ? "Todavía no hay videos.\nMandalos con LocalSend o enchufá un pendrive." : "");
        if (vacio) { tTitulo.setText(""); tInfo.setText(""); }

        // devolver el foco a donde estaba
        View foco = focoGuardado != null ? filas.findViewWithTag(focoGuardado) : null;
        if (foco == null) foco = primerTarjeta();
        focoGuardado = null;
        if (foco != null) {
            final View f = foco;
            f.requestFocus();
            h.post(new Runnable() { @Override public void run() { f.requestFocus(); } });
        }
    }

    View primerTarjeta() {
        for (int i = 0; i < filas.getChildCount(); i++) {
            View v = filas.getChildAt(i);
            if (v instanceof LinearLayout && ((LinearLayout) v).getChildCount() > 1) {
                View hs = ((LinearLayout) v).getChildAt(1);
                if (hs instanceof HorizontalScrollView) {
                    ViewGroup cont = (ViewGroup) ((HorizontalScrollView) hs).getChildAt(0);
                    if (cont.getChildCount() > 0) return cont.getChildAt(0);
                }
            }
        }
        return null;
    }

    static boolean esCarpetaGeneral(String d) {
        // Descargas, Películas, la cámara: ahí se juntan videos sueltos, no son una serie
        String n = new File(d).getName().toLowerCase(Locale.ROOT);
        return n.equals("download") || n.equals("movies") || n.equals("camera") || n.equals("dcim") || n.equals("sdcard")
                || n.equals("0") || n.equals("whatsapp video") || n.equals("video") || n.equals("videos") || n.equals("music")
                || n.equals("pictures") || n.equals("localsend");
    }

    View fila(String nombre, List<Item> items, View primero) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        TextView tt = texto(22, t.claro ? 0xFF15121F : Color.WHITE, "sans-serif-light");
        tt.setText(nombre + (items.size() > 1 ? "   " : ""));
        tt.setPadding(px(56), px(14), 0, px(6));
        if (items.size() > 1) {
            TextView n = texto(16, t.foco, "sans-serif-light");
            n.setText(items.size() + "");
            LinearLayout cab = new LinearLayout(this);
            cab.setGravity(Gravity.BOTTOM);
            cab.addView(tt);
            n.setPadding(0, 0, 0, px(8));
            cab.addView(n);
            f.addView(cab);
        } else f.addView(tt);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.setClipChildren(false);
        hs.setPadding(px(50), px(10), px(50), px(10));
        LinearLayout cont = new LinearLayout(this);
        cont.setClipChildren(false);
        int n = Math.min(items.size(), MAX_FILA);
        for (int i = 0; i < n; i++) cont.addView(tarjeta(items.get(i), items));
        if (items.size() > MAX_FILA) {
            Item todo = new Item();
            todo.clase = VER_TODO;
            todo.titulo = nombre;
            todo.detalle = "Ver los " + items.size();
            todo.hijos = items;
            cont.addView(tarjeta(todo, items));
        }
        hs.addView(cont);
        f.addView(hs);
        filas.addView(f);
        return primero;
    }

    // ------------------------------------------------------------------ tarjetas

    static final class Vista {
        Item it;
        ImageView img;
        TextView letra, nombre, sub, insignia;
        ProgressBar barra;
        FrameLayout marco;
        boolean enGrilla;
    }

    View tarjeta(final Item it, final List<Item> contexto) {
        final Vista v = crearVista(true);
        llenar(v, it);
        final View raizT = (View) v.marco.getParent();
        raizT.setTag(clave(it));
        raizT.setFocusable(true);
        raizT.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View x, boolean tiene) {
                ((GradientDrawable) v.marco.getForeground()).setStroke(px(4), tiene ? t.foco : 0);
                x.animate().scaleX(tiene ? 1.07f : 1f).scaleY(tiene ? 1.07f : 1f).setDuration(120).start();
                v.nombre.setTextColor(tiene ? (t.claro ? 0xFF15121F : Color.WHITE) : (t.claro ? 0x9915121F : 0x99FFFFFF));
                if (tiene) elegir(it);
            }
        });
        raizT.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View x) { abrir(it); } });
        raizT.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View x) { opciones(it); return true; } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(236), -2);
        lp.rightMargin = px(18);
        raizT.setLayoutParams(lp);
        return raizT;
    }

    Vista crearVista(boolean conMargen) {
        Vista v = new Vista();
        v.enGrilla = !conMargen;
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setClipChildren(false);
        v.marco = new FrameLayout(this);
        GradientDrawable base = new GradientDrawable();
        base.setCornerRadius(px(10));
        base.setColor(t.claro ? 0x22000000 : 0x33FFFFFF);
        v.marco.setBackground(base);
        GradientDrawable borde = new GradientDrawable();
        borde.setCornerRadius(px(10));
        borde.setColor(0);
        borde.setStroke(px(4), 0);
        v.marco.setForeground(borde);
        v.marco.setClipToOutline(true);
        v.marco.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View x, android.graphics.Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), px(10)); }
        });
        v.letra = texto(54, 0x66FFFFFF, "sans-serif-thin");
        v.letra.setGravity(Gravity.CENTER);
        v.marco.addView(v.letra, new FrameLayout.LayoutParams(-1, -1));
        v.img = new ImageView(this);
        v.img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.marco.addView(v.img, new FrameLayout.LayoutParams(-1, -1));
        v.insignia = texto(15, Color.WHITE, "sans-serif");
        v.insignia.setPadding(px(8), px(3), px(8), px(3));
        GradientDrawable fi = new GradientDrawable();
        fi.setCornerRadius(px(6));
        fi.setColor(0xCC000000);
        v.insignia.setBackground(fi);
        FrameLayout.LayoutParams li = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        li.setMargins(px(6), px(6), px(6), px(6));
        v.marco.addView(v.insignia, li);
        v.barra = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        v.barra.setMax(1000);
        GradientDrawable pista = new GradientDrawable();
        pista.setColor(0xAA000000);
        pista.setCornerRadius(px(3));
        GradientDrawable lleno = new GradientDrawable();
        lleno.setColor(t.foco);
        lleno.setCornerRadius(px(3));
        android.graphics.drawable.LayerDrawable capas = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                pista, new android.graphics.drawable.ClipDrawable(lleno, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL)});
        capas.setId(0, android.R.id.background);
        capas.setId(1, android.R.id.progress);
        v.barra.setProgressDrawable(capas);
        v.barra.setMinimumHeight(0);
        FrameLayout.LayoutParams lb = new FrameLayout.LayoutParams(-1, px(7), Gravity.BOTTOM);
        lb.setMargins(px(10), 0, px(10), px(10));
        v.marco.addView(v.barra, lb);
        r.addView(v.marco, new LinearLayout.LayoutParams(-1, px(133)));
        v.nombre = texto(17, t.claro ? 0x9915121F : 0x99FFFFFF, "sans-serif");
        v.nombre.setSingleLine(true);
        v.nombre.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(-1, -2);
        ln.topMargin = px(8);
        r.addView(v.nombre, ln);
        v.sub = texto(14, t.claro ? 0x7715121F : 0x77FFFFFF, "sans-serif-light");
        v.sub.setSingleLine(true);
        r.addView(v.sub);
        r.setTag(R.id.vista_tarjeta, v);
        return v;
    }

    void llenar(Vista v, Item it) {
        v.it = it;
        v.nombre.setText(it.titulo);
        String cap = nombreCapitulo(it);
        int pos = it.clase == VIDEO || it.clase == AUDIO ? sp.getInt("pos:" + it.ruta, 0) : 0;
        int dur = duracion(it);
        switch (it.clase) {
            case CARPETA:
                v.sub.setText(it.hijos.size() + " videos");
                break;
            case VER_TODO: case EXPLORAR:
                v.sub.setText(it.detalle);
                break;
            default:
                v.sub.setText(cap != null ? cap : (dur > 0 ? Reproductor.hms(dur) : tamano(it.tam)));
                if (v.enGrilla && cap != null && grillaDe != null && grillaDe.clase == CARPETA) {
                    // dentro de una serie el nombre de la serie sobra: "T1 · Cap. 3"
                    v.nombre.setText(cap);
                    v.sub.setText(dur > 0 ? Reproductor.hms(dur) : tamano(it.tam));
                }
        }
        v.insignia.setVisibility(View.VISIBLE);
        if (it.clase == CARPETA) v.insignia.setText(it.hijos.size() + "");
        else if (sp.getBoolean("visto:" + it.ruta, false) && pos == 0) v.insignia.setText("✓");
        else if (dur > 0 && it.clase == VIDEO) v.insignia.setText(Reproductor.hms(dur));
        else v.insignia.setVisibility(View.GONE);
        v.barra.setVisibility(pos > 0 && dur > 0 ? View.VISIBLE : View.GONE);
        if (pos > 0 && dur > 0) v.barra.setProgress((int) (1000L * pos / dur));

        String sim = it.clase == AUDIO ? "♫" : it.clase == EXPLORAR ? "📁" : it.clase == VER_TODO ? "⋯" :
                it.titulo.isEmpty() ? "" : it.titulo.substring(0, 1).toUpperCase(Locale.getDefault());
        v.letra.setText(sim);
        v.marco.getBackground().mutate();
        ((GradientDrawable) v.marco.getBackground()).setColor(colorDe(it.titulo));
        v.img.setImageBitmap(null);
        Item conImagen = it.clase == CARPETA ? it.hijos.get(0) : it;
        if (conImagen.clase == VIDEO || conImagen.clase == AUDIO) portada(conImagen, v);
    }

    int colorDe(String s) {
        float[] hsv = new float[3];
        Color.colorToHSV(t.foco, hsv);
        hsv[0] = (hsv[0] + (Math.abs(s.hashCode()) % 90) - 45 + 360) % 360;
        hsv[1] = 0.45f;
        hsv[2] = t.claro ? 0.75f : 0.32f;
        return Color.HSVToColor(hsv);
    }

    // ------------------------------------------------------------------ portadas y duración

    File archivoPortada(Item it) {
        return new File(dirMinis, Integer.toHexString((it.ruta + "|" + it.fecha + "|" + it.tam).hashCode()) + ".jpg");
    }

    int duracion(Item it) {
        if (it.clase != VIDEO && it.clase != AUDIO) return 0;
        return durs.getInt(it.ruta + "|" + it.fecha, 0);
    }

    void portada(final Item it, final Vista v) {
        final String k = it.ruta;
        Bitmap b = cache.get(k);
        if (b != null) { v.img.setImageBitmap(b); return; }
        final File f = archivoPortada(it);
        if (f.exists() || durs.contains(it.ruta + "|" + it.fecha)) {
            disco.execute(new Runnable() {
                @Override public void run() {
                    Bitmap b = f.exists() ? leer(f) : null;
                    mostrar(k, b, v);
                }
            });
        } else {
            generar.execute(new Runnable() {
                @Override public void run() {
                    if (v.it == null || (v.it != it && (v.it.hijos == null || v.it.hijos.get(0) != it))) return;   // la tarjeta ya muestra otra cosa
                    Bitmap b = crearPortada(it, f);
                    mostrar(k, b, v);
                }
            });
        }
    }

    void mostrar(final String k, final Bitmap b, final Vista v) {
        if (b != null) cache.put(k, b);
        h.post(new Runnable() {
            @Override public void run() {
                if (v.it == null) return;
                Item con = v.it.clase == CARPETA ? v.it.hijos.get(0) : v.it;
                if (!k.equals(con.ruta)) return;
                if (b != null) v.img.setImageBitmap(b);
                llenarTextosDuracion(v);
                if (enFoco == v.it || (enFoco != null && enFoco.clase == CARPETA && enFoco == v.it)) elegir(enFoco);
            }
        });
    }

    void llenarTextosDuracion(Vista v) {
        Item it = v.it;
        if (it.clase != VIDEO && it.clase != AUDIO) return;
        int dur = duracion(it), pos = sp.getInt("pos:" + it.ruta, 0);
        if (dur <= 0) return;
        if (nombreCapitulo(it) == null || (v.enGrilla && grillaDe != null && grillaDe.clase == CARPETA)) v.sub.setText(Reproductor.hms(dur));
        if (it.clase == VIDEO && !(sp.getBoolean("visto:" + it.ruta, false) && pos == 0)) {
            v.insignia.setText(Reproductor.hms(dur));
            v.insignia.setVisibility(View.VISIBLE);
        }
        if (pos > 0) { v.barra.setVisibility(View.VISIBLE); v.barra.setProgress((int) (1000L * pos / dur)); }
    }

    static Bitmap leer(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        try { return BitmapFactory.decodeFile(f.getPath(), o); } catch (Throwable e) { return null; }
    }

    /** Saca un cuadro del video (o la tapa del disco), lo achica y lo guarda. También guarda la duración. */
    Bitmap crearPortada(Item it, File destino) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        Bitmap chica = null;
        try {
            r.setDataSource(it.ruta);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            int dur = d != null ? (int) Long.parseLong(d) : 0;
            durs.edit().putInt(it.ruta + "|" + it.fecha, Math.max(dur, 1)).apply();
            Bitmap grande = null;
            if (it.clase == AUDIO) {
                byte[] tapa = r.getEmbeddedPicture();
                if (tapa != null) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(tapa, 0, tapa.length, o);
                    o.inSampleSize = Math.max(1, Math.min(o.outWidth / MINI_W, o.outHeight / MINI_H));
                    o.inJustDecodeBounds = false;
                    o.inPreferredConfig = Bitmap.Config.RGB_565;
                    grande = BitmapFactory.decodeByteArray(tapa, 0, tapa.length, o);
                }
            } else {
                long en = dur > 0 ? Math.min(dur / 7, 90000) : 3000;   // un cuadro del principio, salteando la intro negra
                grande = r.getFrameAtTime(en * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (grande == null) grande = r.getFrameAtTime();
            }
            if (grande != null) {
                chica = recortar(grande);
                if (chica != grande) grande.recycle();
                FileOutputStream o = new FileOutputStream(destino);
                chica.compress(Bitmap.CompressFormat.JPEG, 82, o);
                o.close();
            }
        } catch (Throwable e) {
            if (!durs.contains(it.ruta + "|" + it.fecha)) durs.edit().putInt(it.ruta + "|" + it.fecha, -1).apply();
        } finally {
            try { r.release(); } catch (Throwable ignored) {}
        }
        return chica;
    }

    static Bitmap recortar(Bitmap b) {
        // centrado a 16:9 y achicado a 256×144
        int w = b.getWidth(), hh = b.getHeight();
        int cw = w, ch = w * 9 / 16;
        if (ch > hh) { ch = hh; cw = hh * 16 / 9; }
        Bitmap out = Bitmap.createBitmap(MINI_W, MINI_H, Bitmap.Config.RGB_565);
        android.graphics.Canvas c = new android.graphics.Canvas(out);
        android.graphics.Rect src = new android.graphics.Rect((w - cw) / 2, (hh - ch) / 2, (w + cw) / 2, (hh + ch) / 2);
        c.drawBitmap(b, src, new android.graphics.Rect(0, 0, MINI_W, MINI_H), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    // ------------------------------------------------------------------ cabecera

    void elegir(Item it) {
        enFoco = it;
        tTitulo.setText(it.titulo);
        List<String> d = new ArrayList<>();
        switch (it.clase) {
            case CARPETA:
                d.add(it.hijos.size() + " videos");
                d.add(tamano(it.tam));
                d.add(it.ruta);
                break;
            case VER_TODO: case EXPLORAR:
                d.add(it.detalle);
                break;
            default:
                if (it.anio > 0) d.add(it.anio + "");
                String cap = nombreCapitulo(it);
                if (cap != null) d.add(cap);
                int dur = duracion(it), pos = sp.getInt("pos:" + it.ruta, 0);
                if (pos > 0 && dur > 0) d.add("Quedaste en " + Reproductor.hms(pos) + " de " + Reproductor.hms(dur));
                else if (dur > 0) d.add(Reproductor.hms(dur));
                if (sp.getBoolean("visto:" + it.ruta, false) && pos == 0) d.add("✓ Visto");
                d.add(tamano(it.tam));
                d.add(donde(it.ruta));
        }
        StringBuilder sb = new StringBuilder();
        for (String s : d) { if (sb.length() > 0) sb.append("   ·   "); sb.append(s); }
        tInfo.setText(sb.toString());
        Item con = it.clase == CARPETA ? it.hijos.get(0) : it;
        Bitmap b = cache.get(con.ruta != null ? con.ruta : "");
        fondo.setImageBitmap(b);
    }

    static String donde(String ruta) {
        File p = new File(ruta).getParentFile();
        String r = p.getPath();
        if (r.startsWith("/sdcard") || r.startsWith("/storage/emulated")) return "en " + p.getName();
        return "en el pendrive o tarjeta (" + p.getName() + ")";
    }

    static String tamano(long b) {
        if (b >= 1L << 30) return String.format(Locale.getDefault(), "%.1f GB", b / (double) (1L << 30));
        if (b >= 1L << 20) return (b >> 20) + " MB";
        return Math.max(1, b >> 10) + " KB";
    }

    // ------------------------------------------------------------------ acciones

    void abrir(Item it) {
        switch (it.clase) {
            case CARPETA: mostrarGrilla(it.titulo, it.hijos, it); return;
            case VER_TODO: mostrarGrilla(it.titulo, it.hijos, it); return;
            case EXPLORAR: startActivity(new Intent(this, Explorador.class).putExtra("modo", "medios")); return;
            default: reproducir(it, false);
        }
    }

    void reproducir(Item it, boolean desdeCero) {
        // lista: los de la misma carpeta y del mismo tipo, en orden (▼ pasa al siguiente capítulo)
        List<Item> fuente = it.clase == AUDIO ? audios : videos;
        String dir = new File(it.ruta).getParent();
        List<Item> hermanos = new ArrayList<>();
        for (Item x : fuente) if (dir.equals(new File(x.ruta).getParent())) hermanos.add(x);
        Collections.sort(hermanos, NATURAL);
        ArrayList<String> rutas = new ArrayList<>();
        int indice = 0;
        for (Item x : hermanos) { if (x == it) indice = rutas.size(); rutas.add(x.ruta); }
        if (rutas.isEmpty()) rutas.add(it.ruta);
        if (desdeCero) sp.edit().remove("pos:" + it.ruta).apply();
        focoGuardado = clave(it);
        startActivity(new Intent(this, Reproductor.class).putStringArrayListExtra("lista", rutas).putExtra("indice", indice));
    }

    void opciones(final Item it) {
        if (it.clase != VIDEO && it.clase != AUDIO) { abrir(it); return; }
        final boolean empezado = sp.getInt("pos:" + it.ruta, 0) > 0;
        final boolean visto = sp.getBoolean("visto:" + it.ruta, false);
        List<String> ops = new ArrayList<>();
        ops.add(empezado ? "▶  Seguir viendo" : "▶  Reproducir");
        if (empezado) ops.add("⏮  Ver desde el principio");
        ops.add(visto || empezado ? "○  Marcar como no visto" : "✓  Marcar como visto");
        ops.add("↻  Buscar videos nuevos");
        final String[] arr = ops.toArray(new String[0]);
        Principal.dialogoGrande(this, t.claro).setTitle(it.titulo).setItems(arr, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                String o = arr[w];
                if (o.contains("Seguir") || o.contains("Reproducir")) reproducir(it, false);
                else if (o.contains("principio")) reproducir(it, true);
                else if (o.contains("no visto")) { sp.edit().remove("pos:" + it.ruta).remove("visto:" + it.ruta).apply(); refrescar(it); }
                else if (o.contains("visto")) { sp.edit().remove("pos:" + it.ruta).putBoolean("visto:" + it.ruta, true).apply(); refrescar(it); }
                else if (o.contains("Buscar")) { focoGuardado = clave(it); buscar(); }
            }
        }).show();
    }

    void refrescar(Item it) {
        if (panelGrilla.getVisibility() == View.VISIBLE) ((BaseAdapter) grilla.getAdapter()).notifyDataSetChanged();
        else { focoGuardado = clave(it); armarFilas(); }
        elegir(it);
    }

    static String clave(Item it) { return it.clase + ":" + (it.ruta != null ? it.ruta : it.titulo); }

    // ------------------------------------------------------------------ grilla

    Item grillaDe;

    void mostrarGrilla(String titulo, final List<Item> items, Item de) {
        grillaDe = de;
        focoGuardado = clave(de);
        tGrilla.setText(titulo + "   ·   " + items.size());
        scroll.setVisibility(View.GONE);
        panelGrilla.setVisibility(View.VISIBLE);
        grilla.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View conv, ViewGroup padre) {
                Vista v = conv != null ? (Vista) conv.getTag(R.id.vista_tarjeta) : crearVista(false);
                Item it = items.get(i);
                if (de(it, v)) llenar(v, it);
                View r = (View) v.marco.getParent();
                r.setPadding(px(6), px(6), px(6), px(6));
                return r;
            }
            boolean de(Item it, Vista v) { return true; }
        });
        grilla.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int i, long id) { elegir(items.get(i)); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        grilla.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int i, long id) { abrir(items.get(i)); }
        });
        grilla.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int i, long id) { opciones(items.get(i)); return true; }
        });
        // empezar por el primer capítulo empezado o sin ver
        int desde = 0;
        for (int i = 0; i < items.size(); i++) {
            Item x = items.get(i);
            if (sp.getInt("pos:" + x.ruta, 0) > 0) { desde = i; break; }
            if (!sp.getBoolean("visto:" + x.ruta, false)) { desde = i; break; }
        }
        grilla.requestFocus();
        grilla.setSelection(desde);
        if (!items.isEmpty()) elegir(items.get(desde));
    }

    void cerrarGrilla() {
        panelGrilla.setVisibility(View.GONE);
        grilla.setAdapter(null);
        scroll.setVisibility(View.VISIBLE);
        armarFilas();
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_BACK && panelGrilla.getVisibility() == View.VISIBLE) { cerrarGrilla(); return true; }
        if (k == KeyEvent.KEYCODE_MENU && enFoco != null) { opciones(enFoco); return true; }
        return super.onKeyDown(k, e);
    }

    // ------------------------------------------------------------------ utilidades

    /** Orden "natural": Cap 2 antes que Cap 10. */
    static final Comparator<Item> NATURAL = new Comparator<Item>() {
        @Override public int compare(Item a, Item b) {
            if (a.temporada != b.temporada && a.temporada >= 0 && b.temporada >= 0) return a.temporada - b.temporada;
            if (a.capitulo >= 0 && b.capitulo >= 0 && a.capitulo != b.capitulo && a.temporada == b.temporada) return a.capitulo - b.capitulo;
            return natural(new File(a.ruta).getName(), new File(b.ruta).getName());
        }
    };

    static int natural(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i), y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int si = i, sj = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                String na = a.substring(si, i).replaceFirst("^0+(?=.)", ""), nb = b.substring(sj, j).replaceFirst("^0+(?=.)", "");
                if (na.length() != nb.length()) return na.length() - nb.length();
                int c = na.compareTo(nb);
                if (c != 0) return c;
            } else {
                int c = Character.toLowerCase(x) - Character.toLowerCase(y);
                if (c != 0) return c;
                i++; j++;
            }
        }
        return (a.length() - i) - (b.length() - j);
    }

    int px(float v) { return Math.round(v * u); }

    TextView texto(float tam, int color, String fuente) {
        TextView tx = new TextView(this);
        tx.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(tam));
        tx.setTextColor(color);
        tx.setTypeface(Typeface.create(fuente, Typeface.NORMAL));
        tx.setIncludeFontPadding(false);
        return tx;
    }
}
