package com.maquinita.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * "Sonando ahora": tapa grande, fondo con la tapa difuminada y el color más vivo de la tapa
 * para la barra y los botones (como hacen Auxio o Retro Music). Atrás vuelve sin cortar la música.
 */
public class Sonando extends Activity {

    float u;
    final Handler h = new Handler();
    ImageView fondo, tapa;
    TextView titulo, artista, album, tPos, tDur, siguiente, letraTapa;
    Barra barra;
    Icono bAleatorio, bAnterior, bPlay, bSiguiente, bRepetir;
    int acento = 0xFF2BF3FF;
    String rutaMostrada;
    Principal.Tema t;

    final Runnable alCambiar = new Runnable() { @Override public void run() { actualizar(); } };
    final Runnable tic = new Runnable() {
        @Override public void run() { progreso(); h.postDelayed(this, 500); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        t = Principal.TEMAS[Math.max(0, Math.min(Principal.TEMAS.length - 1, getSharedPreferences("m", MODE_PRIVATE).getInt("tema", 0)))];
        acento = t.claro ? 0xFFFF6FAE : t.foco;
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        u = dm.widthPixels / 1280f;

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(0xFF07060C);
        fondo = new ImageView(this);
        fondo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        fondo.setAlpha(0.75f);
        raiz.addView(fondo, new FrameLayout.LayoutParams(-1, -1));
        View velo = new View(this);
        velo.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0x99000000, 0xCC000000, 0xEE000000}));
        raiz.addView(velo, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout fila = new LinearLayout(this);
        fila.setGravity(Gravity.CENTER_VERTICAL);
        fila.setPadding(px(100), 0, px(90), 0);
        raiz.addView(fila, new FrameLayout.LayoutParams(-1, -1));

        // Tapa
        FrameLayout marco = new FrameLayout(this);
        GradientDrawable bm = new GradientDrawable();
        bm.setCornerRadius(px(18));
        bm.setColor(0xFF1E1B2A);
        marco.setBackground(bm);
        marco.setElevation(px(24));
        marco.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), px(18)); }
        });
        marco.setClipToOutline(true);
        letraTapa = texto(150, 0x55FFFFFF, "sans-serif-thin");
        letraTapa.setGravity(Gravity.CENTER);
        letraTapa.setText("♫");
        marco.addView(letraTapa, new FrameLayout.LayoutParams(-1, -1));
        tapa = new ImageView(this);
        tapa.setScaleType(ImageView.ScaleType.CENTER_CROP);
        marco.addView(tapa, new FrameLayout.LayoutParams(-1, -1));
        fila.addView(marco, new LinearLayout.LayoutParams(px(400), px(400)));

        // Datos y controles
        LinearLayout der = new LinearLayout(this);
        der.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ld = new LinearLayout.LayoutParams(0, -2, 1);
        ld.leftMargin = px(64);
        fila.addView(der, ld);

        TextView et = texto(16, 0xAAFFFFFF, "sans-serif");
        et.setText("SONANDO");
        et.setLetterSpacing(0.35f);
        der.addView(et);
        titulo = texto(42, Color.WHITE, "sans-serif-light");
        titulo.setMaxLines(2);
        titulo.setEllipsize(android.text.TextUtils.TruncateAt.END);
        der.addView(titulo, margen(-1, 14));
        artista = texto(24, acento, "sans-serif");
        artista.setSingleLine(true);
        der.addView(artista, margen(-1, 12));
        album = texto(18, 0x99FFFFFF, "sans-serif-light");
        album.setSingleLine(true);
        der.addView(album, margen(-1, 8));

        barra = new Barra(this);
        der.addView(barra, margen(-1, 38));
        ((LinearLayout.LayoutParams) barra.getLayoutParams()).height = px(8);
        FrameLayout tiempos = new FrameLayout(this);
        tPos = texto(16, 0xAAFFFFFF, "sans-serif-light");
        tDur = texto(16, 0xAAFFFFFF, "sans-serif-light");
        tiempos.addView(tPos, new FrameLayout.LayoutParams(-2, -2, Gravity.START));
        tiempos.addView(tDur, new FrameLayout.LayoutParams(-2, -2, Gravity.END));
        der.addView(tiempos, margen(-1, 10));

        LinearLayout botones = new LinearLayout(this);
        botones.setGravity(Gravity.CENTER_VERTICAL);
        bAleatorio = boton(Icono.ALEATORIO, 60);
        bAnterior = boton(Icono.ANTERIOR, 70);
        bPlay = boton(Icono.PAUSA, 92);
        bSiguiente = boton(Icono.SIGUIENTE, 70);
        bRepetir = boton(Icono.REPETIR, 60);
        for (Icono i : new Icono[]{bAleatorio, bAnterior, bPlay, bSiguiente, bRepetir}) {
            LinearLayout.LayoutParams lb = new LinearLayout.LayoutParams(i.lado, i.lado);
            lb.rightMargin = px(22);
            botones.addView(i, lb);
        }
        der.addView(botones, margen(-2, 26));

        siguiente = texto(16, 0x88FFFFFF, "sans-serif-light");
        siguiente.setSingleLine(true);
        siguiente.setEllipsize(android.text.TextUtils.TruncateAt.END);
        der.addView(siguiente, margen(-1, 28));

        TextView ayuda = texto(14, 0x66FFFFFF, "sans-serif-light");
        ayuda.setText("◀ ▶ moverse  ·  OK elegir  ·  ▲ ▼ adelantar / atrasar 10 s  ·  Atrás: la música sigue sonando");
        FrameLayout.LayoutParams la = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        la.bottomMargin = px(26);
        raiz.addView(ayuda, la);

        setContentView(raiz);
        bPlay.requestFocus();

        bAleatorio.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { MusicaServicio s = MusicaServicio.actual; if (s != null) s.cambiarAleatorio(); } });
        bAnterior.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { MusicaServicio s = MusicaServicio.actual; if (s != null) s.anterior(); } });
        bPlay.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { MusicaServicio s = MusicaServicio.actual; if (s != null) s.alternar(); } });
        bSiguiente.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { MusicaServicio s = MusicaServicio.actual; if (s != null) s.siguiente(true); } });
        bRepetir.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { MusicaServicio s = MusicaServicio.actual; if (s != null) s.cambiarRepetir(); } });
    }

    LinearLayout.LayoutParams margen(int ancho, int arriba) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ancho, -2);
        l.topMargin = px(arriba);
        return l;
    }

    Icono boton(int tipo, int lado) {
        Icono i = new Icono(this, tipo, px(lado));
        i.setFocusable(true);
        i.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean f) {
                v.animate().scaleX(f ? 1.12f : 1f).scaleY(f ? 1.12f : 1f).setDuration(120).start();
                v.invalidate();
            }
        });
        return i;
    }

    @Override protected void onResume() {
        super.onResume();
        MusicaServicio.oyentes.add(alCambiar);
        actualizar();
        h.post(tic);
    }

    @Override protected void onPause() {
        super.onPause();
        MusicaServicio.oyentes.remove(alCambiar);
        h.removeCallbacks(tic);
    }

    void actualizar() {
        MusicaServicio s = MusicaServicio.actual;
        if (s == null || s.actualRuta() == null) {
            // todavía arrancando el servicio: esperar un poco antes de rendirse
            h.postDelayed(new Runnable() {
                @Override public void run() { MusicaServicio x = MusicaServicio.actual; if (x == null || x.actualRuta() == null) finish(); else actualizar(); }
            }, 800);
            return;
        }
        String r = s.actualRuta();
        Musica.Pista p = Musica.pista(this, new File(r));
        if (!r.equals(rutaMostrada)) {
            rutaMostrada = r;
            if (!p.completa) Musica.completar(this, p, new File(getCacheDir(), "tapas"));
            titulo.setText(p.titulo);
            artista.setText(p.artista);
            album.setText(p.album);
            Bitmap b = null;
            if (p.tapa) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                b = BitmapFactory.decodeFile(Musica.archivoTapa(new File(getCacheDir(), "tapas"), p).getPath(), o);
            }
            tapa.setAlpha(0f);
            tapa.setImageBitmap(b);
            tapa.animate().alpha(1f).setDuration(350).start();
            letraTapa.setText(b == null ? "♫" : "");
            // fondo difuminado: la tapa reducida a 10×10 y estirada
            fondo.setImageBitmap(b != null ? Bitmap.createScaledBitmap(b, 10, 10, true) : null);
            acento = Musica.colorVivo(b, t.claro ? 0xFFFF6FAE : t.foco);
            if (b == null) fondo.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{(acento & 0x00FFFFFF) | 0x66000000, 0xFF07060C}));
            else fondo.setBackground(null);
            artista.setTextColor(acento);
            barra.color = acento;
            for (Icono i : new Icono[]{bAleatorio, bAnterior, bPlay, bSiguiente, bRepetir}) i.acento = acento;
        }
        bPlay.tipo = s.sonando() || (!s.preparado && s.quiereSonar) ? Icono.PAUSA : Icono.PLAY;
        bAleatorio.activo = s.aleatorio;
        bRepetir.activo = s.repetir > 0;
        bRepetir.tipo = s.repetir == 2 ? Icono.REPETIR_UNA : Icono.REPETIR;
        for (Icono i : new Icono[]{bAleatorio, bAnterior, bPlay, bSiguiente, bRepetir}) i.invalidate();
        StringBuilder sb = new StringBuilder();
        int quedan = s.cola.size() - s.indice - 1;
        if (quedan > 0 || s.repetir == 1) {
            int sig = (s.indice + 1) % s.cola.size();
            Musica.Pista q = Musica.pista(this, new File(s.cola.get(sig)));
            sb.append("A continuación:  ").append(q.titulo).append("  —  ").append(q.artista);
            if (quedan > 1) sb.append("     (y ").append(quedan - 1).append(" más)");
        } else sb.append("Es la última de la lista");
        siguiente.setText(sb.toString());
        progreso();
    }

    void progreso() {
        MusicaServicio s = MusicaServicio.actual;
        if (s == null) return;
        int pos = s.posicion(), dur = s.duracion();
        barra.valor = dur > 0 ? pos / (float) dur : 0;
        barra.invalidate();
        tPos.setText(Musica.tiempo(Math.max(pos, 1)).isEmpty() ? "00:00" : Reproductor.hms(pos));
        tDur.setText(dur > 0 ? Reproductor.hms(dur) : "--:--");
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        MusicaServicio s = MusicaServicio.actual;
        if (s == null) return super.onKeyDown(k, e);
        switch (k) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE: case KeyEvent.KEYCODE_SPACE:
                s.alternar(); return true;
            case KeyEvent.KEYCODE_MEDIA_NEXT: s.siguiente(true); return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: s.anterior(); return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: case KeyEvent.KEYCODE_DPAD_UP: s.saltar(10000 * (1 + e.getRepeatCount() / 4)); progreso(); return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND: case KeyEvent.KEYCODE_DPAD_DOWN: s.saltar(-10000 * (1 + e.getRepeatCount() / 4)); progreso(); return true;
        }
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

    /** Barra de avance redondeada. */
    static final class Barra extends View {
        float valor;
        int color = 0xFF2BF3FF;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF r = new RectF();
        Barra(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth();
            p.setColor(0x33FFFFFF);
            r.set(0, 0, w, h);
            c.drawRoundRect(r, h / 2, h / 2, p);
            p.setColor(color);
            r.set(0, 0, Math.max(h, w * valor), h);
            c.drawRoundRect(r, h / 2, h / 2, p);
            p.setColor(Color.WHITE);
            c.drawCircle(Math.max(h / 2, w * valor), h / 2, h * 0.95f, p);
        }
    }

    /** Botones dibujados (los emoji de Android 7 se ven de colores y desparejos). */
    static final class Icono extends View {
        static final int PLAY = 0, PAUSA = 1, SIGUIENTE = 2, ANTERIOR = 3, ALEATORIO = 4, REPETIR = 5, REPETIR_UNA = 6;
        int tipo, lado, acento = 0xFF2BF3FF;
        boolean activo;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path = new Path();

        Icono(Context c, int tipo, int lado) { super(c); this.tipo = tipo; this.lado = lado; }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), cx = w / 2, cy = getHeight() / 2f;
            boolean grande = tipo == PLAY || tipo == PAUSA;
            boolean foco = isFocused();
            p.setStyle(Paint.Style.FILL);
            if (grande) { p.setColor(foco ? Color.WHITE : acento); c.drawCircle(cx, cy, w / 2, p); }
            else if (foco) { p.setColor(0x33FFFFFF); c.drawCircle(cx, cy, w / 2, p); }
            int tinta = grande ? 0xFF0B0716 : (activo ? acento : (foco ? Color.WHITE : 0xCCFFFFFF));
            p.setColor(tinta);
            float s = w * (grande ? 0.2f : 0.22f);
            path.reset();
            switch (tipo) {
                case PLAY:
                    path.moveTo(cx - s * 0.7f, cy - s); path.lineTo(cx + s * 1.1f, cy); path.lineTo(cx - s * 0.7f, cy + s); path.close();
                    c.drawPath(path, p);
                    break;
                case PAUSA:
                    c.drawRoundRect(new RectF(cx - s * 0.85f, cy - s, cx - s * 0.25f, cy + s), s * 0.15f, s * 0.15f, p);
                    c.drawRoundRect(new RectF(cx + s * 0.25f, cy - s, cx + s * 0.85f, cy + s), s * 0.15f, s * 0.15f, p);
                    break;
                case SIGUIENTE: case ANTERIOR: {
                    float d = tipo == SIGUIENTE ? 1 : -1;
                    path.moveTo(cx - d * s * 0.9f, cy - s); path.lineTo(cx + d * s * 0.6f, cy); path.lineTo(cx - d * s * 0.9f, cy + s); path.close();
                    c.drawPath(path, p);
                    float x = cx + d * s * 0.75f;
                    c.drawRect(Math.min(x, x + d * s * 0.3f), cy - s, Math.max(x, x + d * s * 0.3f), cy + s, p);
                    break;
                }
                case ALEATORIO: {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(w * 0.05f);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    path.moveTo(cx - s, cy - s * 0.6f); path.cubicTo(cx, cy - s * 0.6f, cx, cy + s * 0.6f, cx + s, cy + s * 0.6f);
                    path.moveTo(cx - s, cy + s * 0.6f); path.cubicTo(cx, cy + s * 0.6f, cx, cy - s * 0.6f, cx + s, cy - s * 0.6f);
                    c.drawPath(path, p);
                    flecha(c, cx + s, cy - s * 0.6f);
                    flecha(c, cx + s, cy + s * 0.6f);
                    break;
                }
                case REPETIR: case REPETIR_UNA: {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(w * 0.05f);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    c.drawRoundRect(new RectF(cx - s, cy - s * 0.6f, cx + s, cy + s * 0.6f), s * 0.4f, s * 0.4f, p);
                    flecha(c, cx + s * 0.2f, cy - s * 0.6f);
                    if (tipo == REPETIR_UNA) {
                        p.setStyle(Paint.Style.FILL);
                        p.setTextSize(w * 0.26f);
                        p.setTextAlign(Paint.Align.CENTER);
                        p.setTypeface(Typeface.DEFAULT_BOLD);
                        c.drawText("1", cx, cy + w * 0.09f, p);
                    }
                    break;
                }
            }
            if (activo && !grande) { p.setStyle(Paint.Style.FILL); p.setColor(acento); c.drawCircle(cx, cy + w * 0.4f, w * 0.035f, p); }
        }

        void flecha(Canvas c, float x, float y) {
            float a = getWidth() * 0.08f;
            Path f = new Path();
            f.moveTo(x - a, y - a); f.lineTo(x, y); f.lineTo(x - a, y + a);
            c.drawPath(f, p);
        }
    }
}
