package com.maquinita.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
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
import android.view.ViewOutlineProvider;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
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

/**
 * Música: biblioteca con álbumes, artistas y canciones, tapas de los discos y "sonando ahora".
 * Idea tomada de reproductores libres de GitHub (Auxio, Retro Music, Gramophone): tapas grandes y
 * colores sacados de la tapa. Los datos salen de las etiquetas del archivo (ID3) y se guardan en caché.
 */
public class Musica extends Activity {

    // ------------------------------------------------------------------ datos de las canciones

    static final class Pista {
        String ruta, titulo, artista, album;
        int dur, numero;
        long fecha;
        boolean completa, tapa;
    }

    static final class Grupo {   // álbum o artista
        String nombre, sub;
        boolean artista;
        List<Pista> pistas = new ArrayList<>();
    }

    static final HashMap<String, Pista> memoria = new HashMap<>();
    static final String SEP = "\u0001";

    /** Datos de una canción: de la caché si ya se leyeron las etiquetas; si no, del nombre del archivo. */
    static synchronized Pista pista(Context c, File f) {
        Pista p = memoria.get(f.getPath());
        if (p != null && p.fecha == f.lastModified()) return p;
        p = new Pista();
        p.ruta = f.getPath();
        p.fecha = f.lastModified();
        String g = c.getSharedPreferences("musica", MODE_PRIVATE).getString(p.ruta, null);
        String[] v = g != null ? g.split(SEP, -1) : null;
        if (v != null && v.length >= 7 && Long.parseLong(v[0]) == p.fecha) {
            p.titulo = v[1]; p.artista = v[2]; p.album = v[3];
            p.dur = Integer.parseInt(v[4]); p.numero = Integer.parseInt(v[5]); p.tapa = "1".equals(v[6]);
            p.completa = true;
        } else porNombre(p, f);
        memoria.put(p.ruta, p);
        return p;
    }

    static void porNombre(Pista p, File f) {
        String n = f.getName();
        int i = n.lastIndexOf('.');
        if (i > 0) n = n.substring(0, i);
        n = limpiar(n);
        int g = n.indexOf(" - ");
        if (g > 0) { p.artista = n.substring(0, g).trim(); p.titulo = n.substring(g + 3).trim(); }
        else { p.artista = "Artista desconocido"; p.titulo = n; }
        p.album = f.getParentFile().getName();
    }

    /** Artistas que en realidad son el canal de YouTube de donde se bajó la canción. */
    static final java.util.regex.Pattern CANAL = java.util.regex.Pattern.compile(
            "(?i).*(lyrics?|letras?|vevo|topic|official|oficial|records|music|channel|\\btv|_)\\s*$");

    static boolean dudosa(Pista p) {
        return p.artista == null || p.artista.equals("Artista desconocido") || CANAL.matcher(p.artista).matches();
    }

    static String[] partes(Pista p) {
        String n = new File(p.ruta).getName();
        int i = n.lastIndexOf('.');
        if (i > 0) n = n.substring(0, i);
        return limpiar(n).split("\\s+-\\s+");
    }

    /**
     * Para las canciones con artista dudoso: "A - B" en el nombre del archivo puede ser "artista - título"
     * o "título - artista". Se elige como artista la parte que más aparece en el resto de la biblioteca.
     */
    static void corregirArtistas(List<Pista> ps) {
        Map<String, Integer> cuenta = new HashMap<>();
        for (Pista p : ps) {
            if (!dudosa(p)) sumar(cuenta, p.artista, 2);
            else for (String x : partes(p)) sumar(cuenta, x, 1);
        }
        for (Pista p : ps) {
            // "Good Kid - From The Start" con artista "Good Kid": el título queda "From The Start"
            String ti = p.titulo, ar = p.artista == null ? "" : p.artista.trim();
            if (!ar.isEmpty() && !dudosa(p)) {
                if (ti.regionMatches(true, 0, ar + " - ", 0, ar.length() + 3)) p.titulo = ti.substring(ar.length() + 3).trim();
                else if (ti.toLowerCase(Locale.ROOT).endsWith((" - " + ar).toLowerCase(Locale.ROOT))) p.titulo = ti.substring(0, ti.length() - ar.length() - 3).trim();
            }
            if (!dudosa(p)) continue;
            String[] v = partes(p);
            if (v.length < 2) continue;
            String a = v[v.length - 2].trim(), b = v[v.length - 1].trim();
            Integer ca = cuenta.get(a.toLowerCase(Locale.ROOT)), cb = cuenta.get(b.toLowerCase(Locale.ROOT));
            if ((cb != null ? cb : 0) > (ca != null ? ca : 0)) { p.artista = b; p.titulo = a; }
            else { p.artista = a; p.titulo = b; }
        }
    }

    static void sumar(Map<String, Integer> m, String k, int n) {
        k = k.trim().toLowerCase(Locale.ROOT);
        m.put(k, (m.containsKey(k) ? m.get(k) : 0) + n);
    }

    static String limpiar(String n) {
        return n.replace('_', ' ').replace("｜", "|").replaceAll("\\s*\\|\\|?\\s*", " - ")
                .replaceAll("(?i)[(\\[](official|oficial|video|audio|lyrics?|letra|visualizer|hd|4k|remaster)[^)\\]]*[)\\]]", "")
                .replaceAll("\\s+", " ").replaceAll("[\\s-]+$", "").trim();
    }

    /** Lee las etiquetas y la tapa (lento: se hace en segundo plano y queda guardado). */
    static Pista completar(Context c, Pista p, File dirTapas) {
        if (p.completa) return p;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(p.ruta);
            String t = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String a = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (a == null) a = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
            String al = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String nu = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER);
            if (t != null && !t.trim().isEmpty()) p.titulo = limpiar(t.trim());
            if (a != null && !a.trim().isEmpty()) p.artista = a.trim();
            if (al != null && !al.trim().isEmpty()) p.album = al.trim();
            if (d != null) p.dur = (int) Long.parseLong(d);
            if (nu != null) try { p.numero = Integer.parseInt(nu.split("/")[0].trim()); } catch (Exception ignored) {}
            byte[] img = r.getEmbeddedPicture();
            if (img != null) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(img, 0, img.length, o);
                o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / TAPA);
                o.inJustDecodeBounds = false;
                Bitmap b = BitmapFactory.decodeByteArray(img, 0, img.length, o);
                if (b != null) {
                    Bitmap cuadrada = cuadrar(b, TAPA);
                    if (cuadrada != b) b.recycle();
                    dirTapas.mkdirs();
                    FileOutputStream out = new FileOutputStream(archivoTapa(dirTapas, p));
                    cuadrada.compress(Bitmap.CompressFormat.JPEG, 88, out);
                    out.close();
                    cuadrada.recycle();
                    p.tapa = true;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try { r.release(); } catch (Throwable ignored) {}
        }
        p.completa = true;
        c.getSharedPreferences("musica", MODE_PRIVATE).edit().putString(p.ruta, p.fecha + SEP + p.titulo + SEP + p.artista
                + SEP + p.album + SEP + p.dur + SEP + p.numero + SEP + (p.tapa ? "1" : "0")).apply();
        return p;
    }

    static final int TAPA = 240;

    static File archivoTapa(File dir, Pista p) {
        return new File(dir, Integer.toHexString((p.ruta + "|" + p.fecha).hashCode()) + ".jpg");
    }

    static Bitmap cuadrar(Bitmap b, int lado) {
        int w = b.getWidth(), h = b.getHeight(), m = Math.min(w, h);
        Bitmap out = Bitmap.createBitmap(lado, lado, Bitmap.Config.RGB_565);
        new android.graphics.Canvas(out).drawBitmap(b, new android.graphics.Rect((w - m) / 2, (h - m) / 2, (w + m) / 2, (h + m) / 2),
                new android.graphics.Rect(0, 0, lado, lado), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    /** Color más vivo de la tapa (como Palette de Android): para pintar la pantalla de "sonando". */
    static int colorVivo(Bitmap b, int porDefecto) {
        if (b == null) return porDefecto;
        Bitmap chica = Bitmap.createScaledBitmap(b, 24, 24, true);
        float[] hsv = new float[3];
        float[] peso = new float[36];
        float[][] suma = new float[36][3];
        for (int y = 0; y < 24; y++) for (int x = 0; x < 24; x++) {
            Color.colorToHSV(chica.getPixel(x, y), hsv);
            if (hsv[1] < 0.25f || hsv[2] < 0.25f) continue;
            int k = Math.min(35, (int) (hsv[0] / 10));
            float w = hsv[1] * hsv[2];
            peso[k] += w; suma[k][0] += hsv[0] * w; suma[k][1] += hsv[1] * w; suma[k][2] += hsv[2] * w;
        }
        if (chica != b) chica.recycle();
        int mejor = -1;
        for (int k = 0; k < 36; k++) if (mejor < 0 || peso[k] > peso[mejor]) mejor = k;
        if (mejor < 0 || peso[mejor] < 3) return porDefecto;
        float h = suma[mejor][0] / peso[mejor];
        return Color.HSVToColor(new float[]{h, Math.max(0.55f, suma[mejor][1] / peso[mejor]), 1f});
    }

    static String tiempo(int ms) { return ms > 0 ? Reproductor.hms(ms) : ""; }

    // ------------------------------------------------------------------ pantalla

    Principal.Tema t;
    SharedPreferences sp;
    float u;
    int fondoColor;
    final Handler h = new Handler();
    final ExecutorService lector = Executors.newSingleThreadExecutor();
    final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    File dirTapas;

    ImageView fondo;
    TextView tTitulo, tInfo, tReloj, tVacio;
    ScrollView scroll;
    LinearLayout filas, panelLista;
    ListView lista;
    ImageView tapaLista;
    TextView tituloLista, infoLista;

    List<Pista> pistas = new ArrayList<>();
    Object enFoco;
    String focoGuardado;
    boolean buscando;
    List<Pista> listaActual;

    final Runnable alCambiar = new Runnable() { @Override public void run() { if (!buscando && panelLista.getVisibility() != View.VISIBLE) { recordarFoco(); armarFilas(); } } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("m", MODE_PRIVATE);
        t = Principal.TEMAS[Math.max(0, Math.min(Principal.TEMAS.length - 1, sp.getInt("tema", 0)))];
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        u = dm.widthPixels / 1280f;
        fondoColor = t.claro ? 0xFFF2F0F7 : (t.capa | 0xFF000000);
        dirTapas = new File(getCacheDir(), "tapas");

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(fondoColor);
        fondo = new ImageView(this);
        fondo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        fondo.setAlpha(0.5f);
        raiz.addView(fondo, new FrameLayout.LayoutParams(-1, -1));
        View velo = new View(this);
        velo.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{fondoColor, (fondoColor & 0x00FFFFFF) | 0xC0000000, (fondoColor & 0x00FFFFFF) | 0x60000000}));
        raiz.addView(velo, new FrameLayout.LayoutParams(-1, -1));
        View velo2 = new View(this);
        velo2.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{fondoColor, fondoColor, fondoColor & 0x00FFFFFF}));
        raiz.addView(velo2, new FrameLayout.LayoutParams(-1, px(480), Gravity.BOTTOM));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(col, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout cab = new FrameLayout(this);
        cab.setPadding(px(56), px(34), px(56), px(8));
        LinearLayout textos = new LinearLayout(this);
        textos.setOrientation(LinearLayout.VERTICAL);
        TextView etiqueta = texto(18, t.foco, "sans-serif");
        etiqueta.setText("MÚSICA");
        etiqueta.setLetterSpacing(0.3f);
        textos.addView(etiqueta);
        tTitulo = texto(44, claroOscuro(), t.fuente);
        tTitulo.setMaxLines(1);
        tTitulo.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(px(900), -2);
        lt.topMargin = px(10);
        textos.addView(tTitulo, lt);
        tInfo = texto(19, t.claro ? 0xAA15121F : 0xCCFFFFFF, "sans-serif-light");
        tInfo.setMaxLines(2);
        LinearLayout.LayoutParams li = new LinearLayout.LayoutParams(px(900), -2);
        li.topMargin = px(10);
        textos.addView(tInfo, li);
        cab.addView(textos);
        tReloj = texto(26, claroOscuro(), "sans-serif-thin");
        cab.addView(tReloj, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END));
        col.addView(cab, new LinearLayout.LayoutParams(-1, px(190)));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setPadding(0, 0, 0, px(60));
        scroll.setClipToPadding(false);
        filas = new LinearLayout(this);
        filas.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(filas);
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        armarPanelLista();
        col.addView(panelLista, new LinearLayout.LayoutParams(-1, 0, 1));

        tVacio = texto(24, t.claro ? 0x9915121F : 0xAAFFFFFF, "sans-serif-light");
        tVacio.setGravity(Gravity.CENTER);
        tVacio.setVisibility(View.GONE);
        raiz.addView(tVacio, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));

        setContentView(raiz);
        tTitulo.setText("Buscando música…");
        buscar();
    }

    int claroOscuro() { return t.claro ? 0xFF15121F : Color.WHITE; }

    final Runnable reloj = new Runnable() {
        @Override public void run() {
            tReloj.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
            h.postDelayed(this, 20000);
        }
    };

    @Override protected void onResume() {
        super.onResume();
        h.post(reloj);
        MusicaServicio.oyentes.add(alCambiar);
        if (!buscando && panelLista.getVisibility() != View.VISIBLE && !pistas.isEmpty()) { recordarFoco(); armarFilas(); }
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(reloj);
        MusicaServicio.oyentes.remove(alCambiar);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        lector.shutdownNow();
        cache.evictAll();
    }

    // ------------------------------------------------------------------ búsqueda

    void buscar() {
        if (buscando) return;
        buscando = true;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Pista> ps = new ArrayList<>();
                for (File r : Videoteca.raices()) recorrer(r, 0, ps);
                boolean faltan = false;
                for (Pista p : ps) if (!p.completa) { faltan = true; break; }
                final boolean leer = faltan;
                corregirArtistas(ps);
                h.post(new Runnable() { @Override public void run() { pistas = ps; buscando = leer; armarFilas(); } });
                if (leer) {
                    // leer etiquetas y tapas de las que falten; al final se rearma una sola vez
                    for (Pista p : ps) if (!p.completa) completar(Musica.this, p, dirTapas);
                    corregirArtistas(ps);
                    h.post(new Runnable() { @Override public void run() { buscando = false; recordarFoco(); armarFilas(); } });
                }
            }
        }, "musica").start();
    }

    void recorrer(File dir, int nivel, List<Pista> ps) {
        if (nivel > 7 || ps.size() > 5000) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (nivel == 0 && (n.equals("Android") || n.equals("Maquinita") || n.equals("LOST.DIR"))) continue;
                recorrer(f, nivel + 1, ps);
            } else if (Explorador.tipo(n) == Explorador.AUDIO_T && !n.endsWith(Explorador.PARCIAL) && f.length() > 300 * 1024) {
                ps.add(pista(this, f));   // < 300 KB: tonos y sonidos de WhatsApp
            }
        }
    }

    // ------------------------------------------------------------------ filas

    void armarFilas() {
        filas.removeAllViews();
        boolean vacio = pistas.isEmpty();
        tVacio.setVisibility(vacio && !buscando ? View.VISIBLE : View.GONE);
        tVacio.setText("Todavía no hay música.\nMandá canciones con LocalSend o enchufá un pendrive.");
        if (vacio) { tTitulo.setText(buscando ? "Buscando música…" : ""); tInfo.setText(""); return; }

        MusicaServicio s = MusicaServicio.actual;
        if (s != null && s.actualRuta() != null) {
            Pista p = pista(this, new File(s.actualRuta()));
            List<Object> uno = new ArrayList<>();
            uno.add(new Object[]{"sonando", p});
            fila("Sonando ahora", uno);
        }

        List<Pista> recientes = new ArrayList<>();
        for (Pista p : pistas) if (sp.getLong("mvis:" + p.ruta, 0) > 0) recientes.add(p);
        Collections.sort(recientes, new Comparator<Pista>() {
            @Override public int compare(Pista a, Pista b) { return Long.compare(sp.getLong("mvis:" + b.ruta, 0), sp.getLong("mvis:" + a.ruta, 0)); }
        });
        if (!recientes.isEmpty()) fila("Escuchadas hace poco", new ArrayList<Object>(recientes.subList(0, Math.min(12, recientes.size()))));

        fila("Álbumes", new ArrayList<Object>(agrupar(false)));
        fila("Artistas", new ArrayList<Object>(agrupar(true)));

        List<Pista> todas = new ArrayList<>(pistas);
        Collections.sort(todas, new Comparator<Pista>() {
            @Override public int compare(Pista a, Pista b) { return a.titulo.compareToIgnoreCase(b.titulo); }
        });
        List<Object> canciones = new ArrayList<>();
        canciones.add(new Object[]{"mezclar", todas});
        canciones.add(new Object[]{"todas", todas});
        canciones.addAll(todas.subList(0, Math.min(20, todas.size())));
        fila("Canciones   " + todas.size(), canciones);

        View f = focoGuardado != null ? filas.findViewWithTag(focoGuardado) : null;
        if (f == null) f = primera();
        focoGuardado = null;
        if (f != null) { final View x = f; x.requestFocus(); h.post(new Runnable() { @Override public void run() { x.requestFocus(); } }); }
    }

    List<Grupo> agrupar(boolean porArtista) {
        Map<String, Grupo> m = new LinkedHashMap<>();
        for (Pista p : pistas) {
            String k = (porArtista ? p.artista : p.album).toLowerCase(Locale.ROOT);
            Grupo g = m.get(k);
            if (g == null) { g = new Grupo(); g.nombre = porArtista ? p.artista : p.album; g.artista = porArtista; m.put(k, g); }
            g.pistas.add(p);
        }
        List<Grupo> l = new ArrayList<>(m.values());
        for (Grupo g : l) {
            Collections.sort(g.pistas, new Comparator<Pista>() {
                @Override public int compare(Pista a, Pista b) {
                    if (a.numero > 0 && b.numero > 0 && a.album.equals(b.album)) return a.numero - b.numero;
                    return a.titulo.compareToIgnoreCase(b.titulo);
                }
            });
            if (porArtista) g.sub = g.pistas.size() + (g.pistas.size() == 1 ? " canción" : " canciones");
            else {
                // artista del álbum: el que más aparece
                Map<String, Integer> c = new HashMap<>();
                String mejor = "";
                int mx = 0;
                for (Pista p : g.pistas) { int n = (c.containsKey(p.artista) ? c.get(p.artista) : 0) + 1; c.put(p.artista, n); if (n > mx) { mx = n; mejor = p.artista; } }
                g.sub = c.size() > 1 ? "Varios artistas" : mejor;
            }
        }
        Collections.sort(l, new Comparator<Grupo>() {
            @Override public int compare(Grupo a, Grupo b) { return a.nombre.compareToIgnoreCase(b.nombre); }
        });
        return l;
    }

    View primera() {
        for (int i = 0; i < filas.getChildCount(); i++) {
            View v = filas.getChildAt(i);
            View hs = ((LinearLayout) v).getChildAt(1);
            if (hs instanceof HorizontalScrollView) {
                ViewGroup c = (ViewGroup) ((HorizontalScrollView) hs).getChildAt(0);
                if (c.getChildCount() > 0) return c.getChildAt(0);
            }
        }
        return null;
    }

    void recordarFoco() { View f = getCurrentFocus(); if (f != null && f.getTag() instanceof String) focoGuardado = (String) f.getTag(); }

    void fila(String nombre, List<Object> items) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        TextView tt = texto(22, claroOscuro(), "sans-serif-light");
        tt.setText(nombre);
        tt.setPadding(px(56), px(14), 0, px(4));
        f.addView(tt);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.setClipChildren(false);
        hs.setPadding(px(50), px(12), px(50), px(12));
        LinearLayout cont = new LinearLayout(this);
        cont.setClipChildren(false);
        int n = Math.min(items.size(), 30);
        for (int i = 0; i < n; i++) cont.addView(tarjeta(items.get(i), items));
        hs.addView(cont);
        f.addView(hs);
        filas.addView(f);
    }

    // ------------------------------------------------------------------ tarjetas

    View tarjeta(final Object o, final List<Object> contexto) {
        boolean redonda = o instanceof Grupo && ((Grupo) o).artista;
        boolean ancha = o instanceof Object[] && "sonando".equals(((Object[]) o)[0]);
        int lado = px(redonda ? 150 : 168);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setGravity(redonda ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        r.setFocusable(true);
        r.setClipChildren(false);
        final FrameLayout marco = new FrameLayout(this);
        GradientDrawable base = new GradientDrawable();
        if (redonda) base.setShape(GradientDrawable.OVAL); else base.setCornerRadius(px(12));
        base.setColor(t.claro ? 0x22000000 : 0x33FFFFFF);
        marco.setBackground(base);
        final GradientDrawable borde = new GradientDrawable();
        if (redonda) borde.setShape(GradientDrawable.OVAL); else borde.setCornerRadius(px(12));
        borde.setColor(0);
        borde.setStroke(px(4), 0);
        marco.setForeground(borde);
        final boolean oval = redonda;
        marco.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline ol) {
                if (oval) ol.setOval(0, 0, v.getWidth(), v.getHeight()); else ol.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(12));
            }
        });
        marco.setClipToOutline(true);
        TextView letra = texto(redonda ? 56 : 64, 0x88FFFFFF, "sans-serif-thin");
        letra.setGravity(Gravity.CENTER);
        marco.addView(letra, new FrameLayout.LayoutParams(-1, -1));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        marco.addView(img, new FrameLayout.LayoutParams(-1, -1));
        r.addView(marco, new LinearLayout.LayoutParams(ancha ? px(300) : lado, lado));
        final TextView nombre = texto(17, t.claro ? 0x9915121F : 0xAAFFFFFF, "sans-serif");
        nombre.setSingleLine(true);
        nombre.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(ancha ? px(300) : lado, -2);
        ln.topMargin = px(8);
        r.addView(nombre, ln);
        TextView sub = texto(14, t.claro ? 0x7715121F : 0x77FFFFFF, "sans-serif-light");
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(sub, new LinearLayout.LayoutParams(ancha ? px(300) : lado, -2));
        if (redonda) { nombre.setGravity(Gravity.CENTER); sub.setGravity(Gravity.CENTER); }

        Pista conTapa = null;
        String clave;
        if (o instanceof Pista) {
            Pista p = (Pista) o;
            nombre.setText(p.titulo);
            sub.setText(p.artista);
            conTapa = p;
            clave = "p:" + p.ruta;
            letra.setText("♫");
        } else if (o instanceof Grupo) {
            Grupo g = (Grupo) o;
            nombre.setText(g.nombre);
            sub.setText(g.sub);
            for (Pista p : g.pistas) if (p.tapa) { conTapa = p; break; }
            if (conTapa == null) conTapa = g.pistas.get(0);
            clave = (g.artista ? "a:" : "al:") + g.nombre;
            letra.setText(g.nombre.isEmpty() ? "?" : g.nombre.substring(0, 1).toUpperCase(Locale.getDefault()));
            ((GradientDrawable) marco.getBackground()).setColor(colorDe(g.nombre));
        } else {
            Object[] a = (Object[]) o;
            String tipo = (String) a[0];
            clave = "x:" + tipo;
            if ("sonando".equals(tipo)) {
                Pista p = (Pista) a[1];
                MusicaServicio s = MusicaServicio.actual;
                nombre.setText((s != null && s.sonando() ? "▶  " : "⏸  ") + p.titulo);
                sub.setText(p.artista);
                conTapa = p;
                letra.setText("♫");
            } else if ("mezclar".equals(tipo)) {
                letra.setText("🔀");
                letra.setTextColor(Color.WHITE);
                ((GradientDrawable) marco.getBackground()).setColor(t.foco & 0x99FFFFFF);
                nombre.setText("Mezclar todo");
                sub.setText(((List<?>) a[1]).size() + " canciones");
            } else {
                letra.setText("☰");
                nombre.setText("Ver todas");
                sub.setText("en una lista");
            }
        }
        r.setTag(clave);
        if (conTapa != null && conTapa.tapa) tapa(conTapa, img);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = px(22);
        r.setLayoutParams(lp);
        r.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean tiene) {
                borde.setStroke(px(4), tiene ? t.foco : 0);
                v.animate().scaleX(tiene ? 1.07f : 1f).scaleY(tiene ? 1.07f : 1f).setDuration(120).start();
                nombre.setTextColor(tiene ? claroOscuro() : (t.claro ? 0x9915121F : 0xAAFFFFFF));
                if (tiene) elegir(o);
            }
        });
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { abrir(o, contexto); } });
        return r;
    }

    int colorDe(String s) {
        float[] hsv = new float[3];
        Color.colorToHSV(t.foco, hsv);
        hsv[0] = (hsv[0] + (Math.abs(s.hashCode()) % 120) - 60 + 360) % 360;
        hsv[1] = 0.5f;
        hsv[2] = t.claro ? 0.75f : 0.35f;
        return Color.HSVToColor(hsv);
    }

    void tapa(final Pista p, final ImageView img) {
        Bitmap b = cache.get(p.ruta);
        if (b != null) { img.setImageBitmap(b); return; }
        lector.execute(new Runnable() {
            @Override public void run() {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                final Bitmap x = BitmapFactory.decodeFile(archivoTapa(dirTapas, p).getPath(), o);
                if (x == null) return;
                cache.put(p.ruta, x);
                h.post(new Runnable() { @Override public void run() { img.setImageBitmap(x); } });
            }
        });
    }

    Bitmap tapaEnCache(Object o) {
        Pista p = null;
        if (o instanceof Pista) {
            p = (Pista) o;
        } else if (o instanceof Grupo) {
            for (Pista x : ((Grupo) o).pistas) if (x.tapa) { p = x; break; }
        } else if (o instanceof Object[] && ((Object[]) o)[1] instanceof Pista) {
            p = (Pista) ((Object[]) o)[1];
        }
        return p != null ? cache.get(p.ruta) : null;
    }

    void elegir(Object o) {
        enFoco = o;
        String ti, in;
        if (o instanceof Pista) {
            Pista p = (Pista) o;
            ti = p.titulo;
            in = p.artista + "   ·   " + p.album + (p.dur > 0 ? "   ·   " + tiempo(p.dur) : "");
        } else if (o instanceof Grupo) {
            Grupo g = (Grupo) o;
            int total = 0;
            for (Pista p : g.pistas) total += p.dur;
            ti = g.nombre;
            in = (g.artista ? "Artista" : "Álbum   ·   " + g.sub) + "   ·   " + g.pistas.size()
                    + (g.pistas.size() == 1 ? " canción" : " canciones") + (total > 0 ? "   ·   " + tiempo(total) : "");
        } else {
            Object[] a = (Object[]) o;
            if ("sonando".equals(a[0])) { Pista p = (Pista) a[1]; ti = p.titulo; in = "Sonando ahora   ·   " + p.artista + "   ·   OK para abrir"; }
            else if ("mezclar".equals(a[0])) { ti = "Mezclar todo"; in = "Todas las canciones en orden aleatorio"; }
            else { ti = "Todas las canciones"; in = pistas.size() + " canciones en una lista"; }
        }
        tTitulo.setText(ti);
        tInfo.setText(in);
        fondo.setImageBitmap(tapaEnCache(o));
    }

    // ------------------------------------------------------------------ acciones

    @SuppressWarnings("unchecked")
    void abrir(Object o, List<Object> contexto) {
        if (o instanceof Grupo) { mostrarLista(((Grupo) o).nombre, ((Grupo) o).artista ? "Artista" : ((Grupo) o).sub, ((Grupo) o).pistas); return; }
        if (o instanceof Pista) {
            // tocar una canción suelta: suena esa y siguen las de la misma fila
            List<Pista> l = new ArrayList<>();
            for (Object x : contexto) if (x instanceof Pista) l.add((Pista) x);
            tocar(l, l.indexOf(o), false);
            return;
        }
        Object[] a = (Object[]) o;
        if ("sonando".equals(a[0])) startActivity(new Intent(this, Sonando.class));
        else if ("mezclar".equals(a[0])) tocar((List<Pista>) a[1], (int) (Math.random() * ((List<Pista>) a[1]).size()), true);
        else mostrarLista("Todas las canciones", pistas.size() + " canciones", (List<Pista>) a[1]);
    }

    void tocar(List<Pista> l, int i, boolean mezclar) {
        ArrayList<String> rutas = new ArrayList<>();
        for (Pista p : l) rutas.add(p.ruta);
        MusicaServicio.reproducir(this, rutas, Math.max(0, i), mezclar);
        startActivity(new Intent(this, Sonando.class));
    }

    // ------------------------------------------------------------------ lista de canciones (álbum, artista, todas)

    void armarPanelLista() {
        panelLista = new LinearLayout(this);
        panelLista.setOrientation(LinearLayout.HORIZONTAL);
        panelLista.setVisibility(View.GONE);
        panelLista.setPadding(px(56), px(6), px(40), px(30));
        LinearLayout izq = new LinearLayout(this);
        izq.setOrientation(LinearLayout.VERTICAL);
        tapaLista = new ImageView(this);
        tapaLista.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable bt = new GradientDrawable();
        bt.setCornerRadius(px(14));
        bt.setColor(0x33FFFFFF);
        tapaLista.setBackground(bt);
        tapaLista.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline ol) { ol.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(14)); }
        });
        tapaLista.setClipToOutline(true);
        izq.addView(tapaLista, new LinearLayout.LayoutParams(px(250), px(250)));
        tituloLista = texto(24, claroOscuro(), "sans-serif");
        tituloLista.setMaxLines(2);
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(px(250), -2);
        l1.topMargin = px(14);
        izq.addView(tituloLista, l1);
        infoLista = texto(16, t.claro ? 0x9915121F : 0x99FFFFFF, "sans-serif-light");
        izq.addView(infoLista, new LinearLayout.LayoutParams(px(250), -2));
        panelLista.addView(izq, new LinearLayout.LayoutParams(px(250), -1));

        lista = new ListView(this);
        lista.setDivider(null);
        lista.setVerticalScrollBarEnabled(false);
        GradientDrawable sel = new GradientDrawable();
        sel.setCornerRadius(px(10));
        sel.setColor((t.foco & 0x00FFFFFF) | 0x33000000);
        sel.setStroke(px(3), t.foco);
        lista.setSelector(sel);
        lista.setDrawSelectorOnTop(false);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, -1, 1);
        ll.leftMargin = px(36);
        panelLista.addView(lista, ll);
    }

    void mostrarLista(String titulo, String info, final List<Pista> l) {
        recordarFoco();
        listaActual = l;
        scroll.setVisibility(View.GONE);
        panelLista.setVisibility(View.VISIBLE);
        tituloLista.setText(titulo);
        int total = 0;
        for (Pista p : l) total += p.dur;
        infoLista.setText(info + "\n" + l.size() + (l.size() == 1 ? " canción" : " canciones") + (total > 0 ? " · " + tiempo(total) : ""));
        Bitmap tb = null;
        for (Pista p : l) if (p.tapa) { tb = cache.get(p.ruta); if (tb == null) { tapa(p, tapaLista); } break; }
        tapaLista.setImageBitmap(tb);
        if (tb != null) fondo.setImageBitmap(tb);
        tTitulo.setText(titulo);
        tInfo.setText("OK: escuchar desde esa canción   ·   ▶ arriba de todo: escuchar o mezclar");
        lista.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return l.size() + 2; }
            @Override public Object getItem(int i) { return i; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View conv, ViewGroup padre) {
                LinearLayout fila = conv != null ? (LinearLayout) conv : nuevaFila();
                TextView n = (TextView) fila.getChildAt(0), ti = (TextView) fila.getChildAt(1), d = (TextView) fila.getChildAt(2);
                if (i == 0) { n.setText("▶"); ti.setText("Escuchar en orden"); d.setText(""); }
                else if (i == 1) { n.setText("🔀"); ti.setText("Mezclar"); d.setText(""); }
                else {
                    Pista p = l.get(i - 2);
                    MusicaServicio s = MusicaServicio.actual;
                    boolean esta = s != null && p.ruta.equals(s.actualRuta());
                    n.setText(esta ? "♫" : String.valueOf(i - 1));
                    n.setTextColor(esta ? t.foco : (t.claro ? 0x7715121F : 0x77FFFFFF));
                    ti.setText(p.titulo + "   —   " + p.artista);
                    d.setText(tiempo(p.dur));
                }
                return fila;
            }
        });
        lista.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int i, long id) {
                if (i == 0) tocar(l, 0, false);
                else if (i == 1) tocar(l, (int) (Math.random() * l.size()), true);
                else tocar(l, i - 2, false);
            }
        });
        lista.requestFocus();
        lista.setSelection(0);
    }

    LinearLayout nuevaFila() {
        LinearLayout f = new LinearLayout(this);
        f.setGravity(Gravity.CENTER_VERTICAL);
        f.setPadding(px(16), px(12), px(20), px(12));
        TextView n = texto(17, t.claro ? 0x7715121F : 0x77FFFFFF, "sans-serif-light");
        n.setGravity(Gravity.CENTER);
        f.addView(n, new LinearLayout.LayoutParams(px(46), -2));
        TextView ti = texto(19, claroOscuro(), "sans-serif");
        ti.setSingleLine(true);
        ti.setEllipsize(android.text.TextUtils.TruncateAt.END);
        f.addView(ti, new LinearLayout.LayoutParams(0, -2, 1));
        TextView d = texto(16, t.claro ? 0x7715121F : 0x88FFFFFF, "sans-serif-light");
        f.addView(d);
        return f;
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_BACK && panelLista.getVisibility() == View.VISIBLE) {
            panelLista.setVisibility(View.GONE);
            lista.setAdapter(null);
            scroll.setVisibility(View.VISIBLE);
            armarFilas();
            return true;
        }
        MusicaServicio s = MusicaServicio.actual;
        if (s != null && (k == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || k == KeyEvent.KEYCODE_MEDIA_PLAY || k == KeyEvent.KEYCODE_MEDIA_PAUSE)) { s.alternar(); return true; }
        if (s != null && k == KeyEvent.KEYCODE_MEDIA_NEXT) { s.siguiente(true); return true; }
        if (s != null && k == KeyEvent.KEYCODE_MEDIA_PREVIOUS) { s.anterior(); return true; }
        return super.onKeyDown(k, e);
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
