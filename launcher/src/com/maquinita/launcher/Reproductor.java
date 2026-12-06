package com.maquinita.launcher;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Reproductor liviano: usa el MediaPlayer del sistema (decodificación por hardware del Rockchip).
 * Corre en un proceso aparte (":video") para que un archivo roto no tumbe el launcher.
 */
public class Reproductor extends Activity {

    VideoView video;
    LinearLayout barra;
    TextView titulo, tiempo, nota, centro;
    ProgressBar progreso;
    ArrayList<String> lista;
    int indice;
    float u;
    Principal.Tema t;
    SharedPreferences sp;
    final Handler h = new Handler();
    boolean esAudio;

    final Runnable ocultar = new Runnable() { @Override public void run() { if (!esAudio) barra.setVisibility(View.GONE); centro.setVisibility(View.GONE); } };
    final Runnable refrescar = new Runnable() {
        @Override public void run() {
            actualizarTiempo();
            h.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("m", MODE_PRIVATE);
        t = Principal.TEMAS[Math.max(0, Math.min(Principal.TEMAS.length - 1, sp.getInt("tema", 0)))];
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        u = dm.widthPixels / 1280f;

        lista = getIntent().getStringArrayListExtra("lista");
        indice = getIntent().getIntExtra("indice", 0);
        if (lista == null || lista.isEmpty()) { finish(); return; }

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.BLACK);
        video = new VideoView(this);
        raiz.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        // Nota grande para música (no hay imagen)
        nota = texto(120, t.foco, "sans-serif-thin");
        nota.setText("♫");
        nota.setShadowLayer(px(30), 0, 0, t.hover);
        nota.setVisibility(View.GONE);
        raiz.addView(nota, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        // Indicador central (⏸ / ⏩ 10 s)
        centro = texto(46, Color.WHITE, "sans-serif-light");
        centro.setShadowLayer(px(16), 0, 0, t.foco);
        centro.setVisibility(View.GONE);
        FrameLayout.LayoutParams lc = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        lc.topMargin = px(180);
        raiz.addView(centro, lc);

        // Barra inferior
        barra = new LinearLayout(this);
        barra.setOrientation(LinearLayout.VERTICAL);
        barra.setPadding(px(48), px(22), px(48), px(26));
        barra.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xE0000000, 0x00000000}));
        titulo = texto(26, Color.WHITE, "sans-serif-light");
        titulo.setSingleLine(true);
        barra.addView(titulo);
        progreso = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progreso.setMax(1000);
        progreso.getProgressDrawable().setColorFilter(t.foco, android.graphics.PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, px(10));
        lp.topMargin = px(12);
        barra.addView(progreso, lp);
        tiempo = texto(18, 0xCCFFFFFF, "sans-serif-light");
        LinearLayout.LayoutParams lt = new LinearLayout.LayoutParams(-1, -2);
        lt.topMargin = px(8);
        barra.addView(tiempo, lt);
        TextView ayuda = texto(15, 0x88FFFFFF, "sans-serif-light");
        ayuda.setText("OK: pausa  ·  ◀ ▶: 10 s (mantener = más)  ·  ▲: ver info  ·  ▼: siguiente  ·  Atrás: salir (recuerda dónde quedaste)");
        LinearLayout.LayoutParams la = new LinearLayout.LayoutParams(-1, -2);
        la.topMargin = px(6);
        barra.addView(ayuda, la);
        raiz.addView(barra, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        raiz.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_UP) alternarPausa();
                return true;
            }
        });

        video.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer mp) {
                int guardado = sp.getInt("pos:" + actual(), 0);
                int dur = mp.getDuration();
                if (guardado > 5000 && dur > 0 && guardado < dur - 10000) {
                    video.seekTo(guardado);
                    aviso("Continuando desde " + hms(guardado));
                }
                video.start();
                mostrarBarra();
            }
        });
        video.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override public void onCompletion(MediaPlayer mp) {
                sp.edit().remove("pos:" + actual()).putBoolean("visto:" + actual(), true).apply();
                siguiente();
            }
        });
        video.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                aviso("No se puede reproducir: formato no compatible");
                if (lista.size() > 1 && indice < lista.size() - 1) siguiente(); else finish();
                return true;
            }
        });

        setContentView(raiz);
        cargar();
    }

    String actual() { return lista.get(indice); }

    void cargar() {
        String p = actual();
        esAudio = Explorador.tipo(p) == 2;
        nota.setVisibility(esAudio ? View.VISIBLE : View.GONE);
        titulo.setText(new File(p).getName() + (lista.size() > 1 ? "   (" + (indice + 1) + " de " + lista.size() + ")" : ""));
        video.setVideoPath(p);
        mostrarBarra();
    }

    void siguiente() {
        guardarPosicion();
        if (indice < lista.size() - 1) { indice++; cargar(); } else finish();
    }

    void anterior() {
        guardarPosicion();
        if (indice > 0) { indice--; cargar(); }
    }

    void alternarPausa() {
        if (video.isPlaying()) { video.pause(); indicar("⏸  Pausa"); }
        else { video.start(); indicar("▶"); }
        mostrarBarra();
    }

    void saltar(int ms) {
        int dur = video.getDuration();
        int pos = Math.max(0, video.getCurrentPosition() + ms);
        if (dur > 0) pos = Math.min(pos, dur - 1000);
        video.seekTo(pos);
        indicar((ms > 0 ? "⏩ +" : "⏪ ") + (ms / 1000) + " s");
        mostrarBarra();
    }

    void indicar(String s) {
        centro.setText(s);
        centro.setVisibility(View.VISIBLE);
    }

    void mostrarBarra() {
        barra.setVisibility(View.VISIBLE);
        actualizarTiempo();
        h.removeCallbacks(ocultar);
        h.postDelayed(ocultar, 3500);
    }

    void actualizarTiempo() {
        int dur = video.getDuration(), pos = video.getCurrentPosition();
        if (dur > 0) progreso.setProgress((int) (1000L * pos / dur));
        tiempo.setText(hms(pos) + " / " + (dur > 0 ? hms(dur) : "--:--"));
    }

    static String hms(int ms) {
        int s = ms / 1000, hh = s / 3600, mm = (s / 60) % 60, ss = s % 60;
        return hh > 0 ? String.format(Locale.US, "%d:%02d:%02d", hh, mm, ss) : String.format(Locale.US, "%02d:%02d", mm, ss);
    }

    void guardarPosicion() {
        if (video == null || lista == null) return;
        int pos = video.getCurrentPosition(), dur = video.getDuration();
        if (dur > 0 && pos > 5000 && pos < dur - 10000)
            sp.edit().putInt("pos:" + actual(), pos).putLong("vis:" + actual(), System.currentTimeMillis()).apply();
        else if (dur > 0 && pos >= dur - 10000)   // lo vio hasta los créditos
            sp.edit().remove("pos:" + actual()).putBoolean("visto:" + actual(), true).apply();
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        int rep = e.getRepeatCount();
        int paso = 10000 * (1 + rep / 4);          // mantener apretado acelera
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: case KeyEvent.KEYCODE_MEDIA_PLAY: case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (rep == 0) alternarPausa();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                saltar(paso); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_MEDIA_REWIND:
                saltar(-paso); return true;
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_INFO: case KeyEvent.KEYCODE_MENU:
                mostrarBarra(); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_MEDIA_NEXT:
                if (rep == 0) siguiente();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (rep == 0) anterior();
                return true;
        }
        return super.onKeyDown(k, e);
    }

    @Override protected void onResume() { super.onResume(); h.post(refrescar); }

    @Override protected void onPause() {
        super.onPause();
        guardarPosicion();
        h.removeCallbacks(refrescar);
        if (video != null) video.pause();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        if (video != null) video.stopPlayback();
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

    void aviso(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
