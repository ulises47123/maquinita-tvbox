package com.maquinita.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Muestra la pantalla del celular (app "Espejo") en la tele.
 * Protocolo por TCP: [tipo:1][largo:4][pts:8][datos].
 *   tipo 0 = configuración de video (ancho:4, alto:4, SPS/PPS)   tipo 1 = cuadro H.264
 *   tipo 2 = configuración de audio (frecuencia:4, canales:4)   tipo 3 = audio PCM 16 bits
 * El video se decodifica por hardware (Rockchip) directo a la pantalla.
 */
public class Espejo extends Activity implements SurfaceHolder.Callback {

    static volatile Espejo actual;

    static void cortarActual() {
        Espejo e = actual;
        if (e != null) e.cerrarSocket();
    }

    FrameLayout raiz;
    SurfaceView vista;
    TextView aviso;
    volatile Surface superficie;
    volatile Socket socket;
    volatile boolean vivo = true;
    final Handler h = new Handler();
    int anchoTele, altoTele;

    MediaCodec decodificador;
    volatile int anchoVideo, altoVideo;
    boolean llenar;   // true = ocupa toda la tele recortando bordes; false = se ve todo con barras

    AudioTrack audio;
    final ArrayBlockingQueue<byte[]> colaAudio = new ArrayBlockingQueue<>(12);
    Thread hiloAudio;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        actual = this;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        anchoTele = dm.widthPixels; altoTele = dm.heightPixels;

        llenar = getSharedPreferences("espejo", MODE_PRIVATE).getBoolean("llenar", true);
        raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.BLACK);
        vista = new SurfaceView(this);
        vista.getHolder().addCallback(this);
        raiz.addView(vista, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        aviso = new TextView(this);
        aviso.setTextColor(0xDDFFFFFF);
        aviso.setTextSize(TypedValue.COMPLEX_UNIT_PX, 24 * anchoTele / 1280f);
        aviso.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        aviso.setGravity(Gravity.CENTER);
        aviso.setText("Conectando con el celular…");
        raiz.addView(aviso, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        setContentView(raiz);
    }

    @Override public void surfaceCreated(SurfaceHolder sh) {
        superficie = sh.getSurface();
        final Socket s = EspejoServicio.pendiente;
        EspejoServicio.pendiente = null;
        if (s == null) { finish(); return; }
        socket = s;
        new Thread(new Runnable() { @Override public void run() { recibir(s); } }, "espejo-video").start();
    }

    @Override public void surfaceChanged(SurfaceHolder sh, int f, int w, int hh) {}

    @Override public void surfaceDestroyed(SurfaceHolder sh) {
        superficie = null;
        cerrarSocket();
    }

    void recibir(Socket s) {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 256 * 1024));
            byte[] buf = new byte[512 * 1024];
            while (vivo) {
                int tipo = in.readUnsignedByte();
                int largo = in.readInt();
                long pts = in.readLong();
                if (largo < 0 || largo > 8 * 1024 * 1024) throw new Exception("paquete inválido");
                if (largo > buf.length) buf = new byte[largo];
                in.readFully(buf, 0, largo);
                switch (tipo) {
                    case 0: configurarVideo(buf, largo); break;
                    case 1: cuadro(buf, largo, pts, 0); break;
                    case 2: configurarAudio(ByteBuffer.wrap(buf, 0, largo).getInt(), ByteBuffer.wrap(buf, 4, largo - 4).getInt()); break;
                    case 3: {
                        byte[] pcm = new byte[largo];
                        System.arraycopy(buf, 0, pcm, 0, largo);
                        if (!colaAudio.offer(pcm)) { colaAudio.poll(); colaAudio.offer(pcm); }   // si se atrasa, se descarta lo viejo
                        break;
                    }
                }
            }
        } catch (Exception e) {
            // el celular dejó de emitir o se cortó la red
        } finally {
            liberar();
            h.post(new Runnable() { @Override public void run() { if (!isFinishing()) finish(); } });
        }
    }

    void configurarVideo(byte[] buf, int largo) throws Exception {
        ByteBuffer bb = ByteBuffer.wrap(buf, 0, largo);
        final int w = bb.getInt(), hh = bb.getInt();
        if (decodificador != null) { try { decodificador.stop(); } catch (Exception ignored) {} decodificador.release(); decodificador = null; }
        Surface sup = superficie;
        if (sup == null) throw new Exception("sin superficie");
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, hh);
        decodificador = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        decodificador.configure(f, sup, null, 0);
        decodificador.start();
        anchoVideo = w; altoVideo = hh;
        cuadro(buf, largo, 0, 8, MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
        h.post(new Runnable() {
            @Override public void run() {
                aviso.setVisibility(View.GONE);
                acomodar();
            }
        });
    }

    /** Tamaño de la imagen en la tele, siempre con la proporción del celular. */
    void acomodar() {
        int w = anchoVideo, hh = altoVideo;
        if (w <= 0 || hh <= 0) return;
        float ver = Math.min(anchoTele / (float) w, altoTele / (float) hh);
        float esc = ver;
        // "Llenar" solo con el celular acostado: el video de YouTube (16:9) dentro del celular (20:9) ocupa la tele entera.
        // Con el celular parado recortaría casi todo, así que ahí siempre se ve completo.
        if (llenar && w > hh) esc = Math.max(anchoTele / (float) w, altoTele / (float) hh);
        vista.setLayoutParams(new FrameLayout.LayoutParams(Math.round(w * esc), Math.round(hh * esc), Gravity.CENTER));
    }

    final Runnable esconderAviso = new Runnable() { @Override public void run() { aviso.setVisibility(View.GONE); } };

    void cambiarModo() {
        llenar = !llenar;
        getSharedPreferences("espejo", MODE_PRIVATE).edit().putBoolean("llenar", llenar).apply();
        acomodar();
        aviso.setText(llenar ? "Pantalla llena (OK para ver todo)" : "Ver todo (OK para llenar la pantalla)");
        aviso.setBackgroundColor(0xAA000000);
        aviso.setPadding(24, 12, 24, 12);
        aviso.setVisibility(View.VISIBLE);
        h.removeCallbacks(esconderAviso);
        h.postDelayed(esconderAviso, 2500);
    }

    void cuadro(byte[] buf, int largo, long pts, int desde) { cuadro(buf, largo, pts, desde, 0); }

    void cuadro(byte[] buf, int largo, long pts, int desde, int flags) {
        MediaCodec d = decodificador;
        if (d == null) return;
        try {
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            // Primero vaciar lo ya decodificado (si no, el decodificador se llena y no acepta más)
            int i = -1;
            for (int intento = 0; intento < 20 && i < 0; intento++) {
                mostrarListos(d, info);
                i = d.dequeueInputBuffer(5000);
            }
            if (i >= 0) {
                ByteBuffer ib = d.getInputBuffer(i);
                ib.clear();
                ib.put(buf, desde, largo - desde);
                d.queueInputBuffer(i, 0, largo - desde, pts, flags);
            }
            mostrarListos(d, info);
        } catch (Exception ignored) {}
    }

    static void mostrarListos(MediaCodec d, MediaCodec.BufferInfo info) {
        int o;
        while ((o = d.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
            if (o >= 0) d.releaseOutputBuffer(o, true);   // mostrar enseguida: prioridad a la latencia
        }
    }

    void configurarAudio(int frecuencia, int canales) {
        if (audio != null) return;
        int cfg = canales == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int min = AudioTrack.getMinBufferSize(frecuencia, cfg, AudioFormat.ENCODING_PCM_16BIT);
        audio = new AudioTrack(AudioManager.STREAM_MUSIC, frecuencia, cfg, AudioFormat.ENCODING_PCM_16BIT, min * 2, AudioTrack.MODE_STREAM);
        audio.play();
        hiloAudio = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    while (vivo) {
                        byte[] pcm = colaAudio.take();
                        if (pcm.length == 0) break;
                        audio.write(pcm, 0, pcm.length);
                    }
                } catch (Exception ignored) {}
            }
        }, "espejo-audio");
        hiloAudio.start();
    }

    void cerrarSocket() {
        vivo = false;
        Socket s = socket;
        if (s != null) try { s.close(); } catch (Exception ignored) {}
    }

    synchronized void liberar() {
        vivo = false;
        colaAudio.clear();
        colaAudio.offer(new byte[0]);
        if (decodificador != null) {
            try { decodificador.stop(); } catch (Exception ignored) {}
            try { decodificador.release(); } catch (Exception ignored) {}
            decodificador = null;
        }
        if (audio != null) {
            try { audio.stop(); } catch (Exception ignored) {}
            audio.release();
            audio = null;
        }
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_BACK) { cerrarSocket(); finish(); return true; }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (e.getRepeatCount() == 0) cambiarModo();
            return true;
        }
        return super.onKeyDown(k, e);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        cerrarSocket();
        if (actual == this) actual = null;
    }
}
