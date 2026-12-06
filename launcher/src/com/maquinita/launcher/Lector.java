package com.maquinita.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.util.Xml;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.os.Handler;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Lector de documentos liviano, pensado para el mando:
 *  - PDF con el PdfRenderer de Android (una página por vez, ◀ ▶ pasan, OK alterna página entera / ancho).
 *  - Word (.docx): extrae el texto del documento.
 *  - HTML con el WebView del sistema.
 *  - Texto plano (.txt, .md, .csv, .json, .srt, .log...).
 * ▲ ▼ desplazan. Corre en el proceso ":video", así que un archivo raro no tumba el launcher.
 */
public class Lector extends Activity {

    static final String[] TEXTO = {".txt", ".md", ".csv", ".json", ".xml", ".srt", ".log", ".ini", ".cfg", ".conf", ".sh", ".py", ".java"};
    static final String[] HTML = {".html", ".htm"};

    static boolean soporta(String nombre) {
        String n = nombre.toLowerCase(Locale.ROOT);
        if (n.endsWith(".pdf") || n.endsWith(".docx")) return true;
        for (String e : TEXTO) if (n.endsWith(e)) return true;
        for (String e : HTML) if (n.endsWith(e)) return true;
        return false;
    }

    float u;
    int ancho, alto;
    Principal.Tema t;
    FrameLayout raiz;
    TextView estado;
    ScrollView scroll;
    WebView web;
    View pantallaCompleta;
    WebChromeClient.CustomViewCallback salirCompleta;
    final Handler h = new Handler();
    final Runnable esconder = new Runnable() { @Override public void run() { estado.setVisibility(View.GONE); } };

    // PDF
    PdfRenderer pdf;
    ParcelFileDescriptor pfd;
    int pagina;
    boolean ajusteAncho;
    ImageView imagen;
    Bitmap bmp;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        t = Principal.TEMAS[Math.max(0, Math.min(Principal.TEMAS.length - 1,
                getSharedPreferences("m", MODE_PRIVATE).getInt("tema", 0)))];
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        ancho = dm.widthPixels; alto = dm.heightPixels;
        u = ancho / 1280f;

        String ruta = getIntent().getStringExtra("ruta");
        if (ruta == null) { finish(); return; }
        File f = new File(ruta);

        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(0xFF101014);
        setContentView(raiz);

        estado = new TextView(this);
        estado.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(18));
        estado.setTextColor(0xDDFFFFFF);
        estado.setBackgroundColor(0xCC000000);
        estado.setPadding(px(18), px(8), px(18), px(8));
        estado.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));

        String n = f.getName().toLowerCase(Locale.ROOT);
        try {
            if (n.endsWith(".pdf")) abrirPdf(f);
            else if (n.endsWith(".docx")) mostrarTexto(f.getName(), leerDocx(f), false);
            else if (n.endsWith(".html") || n.endsWith(".htm")) abrirHtml(f);
            else mostrarTexto(f.getName(), leerTexto(f), true);
        } catch (Throwable e) {
            mostrarTexto(f.getName(), "No se pudo abrir este archivo.\n\n" + e.getClass().getSimpleName()
                    + (e.getMessage() != null ? ": " + e.getMessage() : ""), false);
        }
        raiz.addView(estado, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END));
        mostrarAyuda();
    }

    /** La barra de ayuda se ve unos segundos y se esconde; cualquier tecla la vuelve a mostrar. */
    void mostrarAyuda() {
        estado.setVisibility(View.VISIBLE);
        h.removeCallbacks(esconder);
        h.postDelayed(esconder, 4000);
    }

    // ------------------------------------------------------------------ texto y Word

    void mostrarTexto(String titulo, String contenido, boolean mono) {
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        TextView tx = new TextView(this);
        tx.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(mono ? 22 : 26));
        tx.setLineSpacing(px(6), 1f);
        tx.setTextColor(0xFFEDEDF2);
        tx.setTypeface(mono ? Typeface.MONOSPACE : Typeface.create("sans-serif-light", Typeface.NORMAL));
        tx.setPadding(px(90), px(40), px(90), px(60));
        tx.setText(contenido);
        scroll.addView(tx);
        raiz.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        estado.setText(titulo + "   ·   ▲ ▼ desplazar   ·   Atrás: salir");
        scroll.requestFocus();
    }

    static String leerTexto(File f) throws Exception {
        if (f.length() > 2 * 1024 * 1024) return "El archivo es muy grande para mostrarlo (" + Explorador.tamano(f.length()) + ").";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
        }
        return sb.toString();
    }

    /** Saca el texto de un .docx: párrafos, tabulaciones y saltos. Sin formato, pero liviano. */
    static String leerDocx(File f) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (ZipFile z = new ZipFile(f)) {
            ZipEntry e = z.getEntry("word/document.xml");
            if (e == null) return "No parece un documento de Word válido.";
            try (InputStream in = z.getInputStream(e)) {
                XmlPullParser p = Xml.newPullParser();
                p.setInput(in, "UTF-8");
                int ev;
                while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        String n = p.getName();
                        if (n.equals("w:t") || n.equals("t")) sb.append(p.nextText());
                        else if (n.equals("w:tab") || n.equals("tab")) sb.append('\t');
                        else if (n.equals("w:br") || n.equals("br")) sb.append('\n');
                    } else if (ev == XmlPullParser.END_TAG) {
                        String n = p.getName();
                        if (n.equals("w:p") || n.equals("p")) sb.append("\n\n");
                        else if (n.equals("w:tc") || n.equals("tc")) sb.append("   |   ");
                    }
                }
            }
        }
        String s = sb.toString().replaceAll("\n{3,}", "\n\n").trim();
        return s.isEmpty() ? "(El documento no tiene texto)" : s;
    }

    // ------------------------------------------------------------------ HTML

    void abrirHtml(File f) {
        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setBuiltInZoomControls(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        web.setBackgroundColor(Color.WHITE);
        // Presentaciones que piden "pantalla completa": se muestra la vista completa encima de todo
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onShowCustomView(View v, CustomViewCallback cb) {
                if (pantallaCompleta != null) { cb.onCustomViewHidden(); return; }
                pantallaCompleta = v;
                salirCompleta = cb;
                raiz.addView(v, new FrameLayout.LayoutParams(-1, -1));
                v.setFocusable(true);
                v.requestFocus();
            }
            @Override public void onHideCustomView() { cerrarCompleta(); }
        });
        raiz.addView(web, new FrameLayout.LayoutParams(-1, -1));
        web.loadUrl(Uri.fromFile(f).toString());
        estado.setText(f.getName() + "   ·   ▲ ▼ desplazar   ·   Atrás: salir");
        web.requestFocus();
    }

    // ------------------------------------------------------------------ PDF

    void abrirPdf(File f) throws Exception {
        pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        pdf = new PdfRenderer(pfd);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        imagen = new ImageView(this);
        imagen.setAdjustViewBounds(true);
        scroll.addView(imagen, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        raiz.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        pagina = 0;
        dibujarPagina();
        scroll.requestFocus();
    }

    void dibujarPagina() {
        PdfRenderer.Page pg = pdf.openPage(pagina);
        // Página entera a la altura de la tele, o al ancho de la tele (para leer letra chica)
        float esc = ajusteAncho ? ancho / (float) pg.getWidth() : alto / (float) pg.getHeight();
        int w = Math.max(1, Math.round(pg.getWidth() * esc)), h = Math.max(1, Math.round(pg.getHeight() * esc));
        Bitmap nuevo = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        nuevo.eraseColor(Color.WHITE);
        pg.render(nuevo, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        pg.close();
        imagen.setImageBitmap(nuevo);
        if (bmp != null) bmp.recycle();
        bmp = nuevo;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ajusteAncho ? -1 : w, -2, Gravity.CENTER_HORIZONTAL);
        imagen.setLayoutParams(lp);
        scroll.scrollTo(0, 0);
        estado.setText("Página " + (pagina + 1) + " de " + pdf.getPageCount()
                + "   ·   ◀ ▶ pasar   ·   OK: " + (ajusteAncho ? "página entera" : "agrandar") + (ajusteAncho ? "   ·   ▲ ▼ desplazar" : ""));
    }

    void cerrarCompleta() {
        if (pantallaCompleta == null) return;
        raiz.removeView(pantallaCompleta);
        pantallaCompleta = null;
        if (salirCompleta != null) salirCompleta.onCustomViewHidden();
        salirCompleta = null;
        if (web != null) web.requestFocus();
    }

    /** El WebView de este box no toma el OK del mando como clic: se hace clic por JavaScript. */
    static final String CLIC_JS = "(function(){"
            + "function ve(e){return e&&e!==document.body&&e.offsetParent!==null;}"
            + "var e=document.activeElement;"
            + "if(!ve(e)){var l=document.querySelectorAll('button,a[href],input[type=button],input[type=submit],[onclick],[role=button]');"
            + "e=null;for(var i=0;i<l.length;i++){if(ve(l[i])){e=l[i];break;}}}"
            + "if(e){e.focus();e.click();}})()";

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (web != null && (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER || e.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
            if (e.getAction() == KeyEvent.ACTION_UP) web.evaluateJavascript(CLIC_JS, null);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onBackPressed() {
        if (pantallaCompleta != null) { cerrarCompleta(); return; }
        super.onBackPressed();
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (pantallaCompleta == null) mostrarAyuda();
        if (pdf != null) {
            switch (k) {
                case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_PAGE_DOWN: case KeyEvent.KEYCODE_MEDIA_NEXT:
                    if (pagina < pdf.getPageCount() - 1) { pagina++; dibujarPagina(); }
                    return true;
                case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_PAGE_UP: case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                    if (pagina > 0) { pagina--; dibujarPagina(); }
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
                    if (e.getRepeatCount() == 0) { ajusteAncho = !ajusteAncho; dibujarPagina(); }
                    return true;
            }
        }
        // Desplazamiento de a media pantalla (más cómodo que línea por línea con el mando)
        if (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_UP) {
            int paso = (k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1) * alto / 2;
            if (scroll != null) { scroll.smoothScrollBy(0, paso); return true; }
            if (web != null && pantallaCompleta == null && super.onKeyDown(k, e)) return true;
            if (web != null) { web.scrollBy(0, paso); return true; }
        }
        return super.onKeyDown(k, e);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        try { if (pdf != null) pdf.close(); } catch (Exception ignored) {}
        try { if (pfd != null) pfd.close(); } catch (Exception ignored) {}
        if (imagen != null) imagen.setImageBitmap(null);
        if (bmp != null) bmp.recycle();
        h.removeCallbacksAndMessages(null);
        if (web != null) { raiz.removeView(web); web.destroy(); }
    }

    int px(float v) { return Math.round(v * u); }
}
