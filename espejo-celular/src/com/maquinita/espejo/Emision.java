package com.maquinita.espejo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Surface;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;

/**
 * Captura la pantalla (y el sonido de las apps) y la manda a la Maquinita por la red de la casa.
 * Video: H.264 por hardware, ajustado a 1280x720 como máximo (la tele es 720p). Sonido: PCM 48 kHz.
 * Protocolo: [tipo:1][largo:4][pts:8][datos] (ver Espejo.java en el launcher).
 */
public class Emision extends Service {

    static final String DETENER = "detener";
    static final int PUERTO = 47000;
    static final int MAX_ANCHO = 1280, MAX_ALTO = 720;

    static volatile boolean emitiendo;
    static volatile String estado = "Listo para emitir";
    static volatile long cuadros, ultimoCuadro;

    MediaProjection proyeccion;
    VirtualDisplay pantallaVirtual;
    MediaCodec codificador;
    Socket socket;
    DataOutputStream salida;
    volatile boolean corriendo, reconfigurar, conSonido;
    int ancho, alto, dpi, rotacion;
    HandlerThread hiloEventos;
    Handler eventos;
    String ip;

    final DisplayManager.DisplayListener alGirar = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) {
            if (id != Display.DEFAULT_DISPLAY) return;
            Display d = ((DisplayManager) getSystemService(DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
            if (d == null) return;
            DisplayMetrics dm = new DisplayMetrics();
            d.getRealMetrics(dm);
            // el celular giró o cambió de tamaño (por ejemplo al pasar a 16:9)
            if (d.getRotation() != rotacion || dm.widthPixels != anchoReal || dm.heightPixels != altoReal) reconfigurar = true;
        }
    };

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && DETENER.equals(i.getAction())) { detener("Emisión detenida"); return START_NOT_STICKY; }
        if (i == null || corriendo) return START_NOT_STICKY;

        int codigo = i.getIntExtra("codigo", 0);
        Intent datos = i.getParcelableExtra("datos");
        ip = i.getStringExtra("ip");
        conSonido = i.getBooleanExtra("sonido", true)
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;

        int tipos = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        if (conSonido) tipos |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        startForeground(1, notificacion("Emitiendo a la Maquinita (" + ip + ")"), tipos);

        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        proyeccion = mpm.getMediaProjection(codigo, datos);
        if (proyeccion == null) { detener("No se pudo capturar la pantalla"); return START_NOT_STICKY; }

        hiloEventos = new HandlerThread("espejo-eventos");
        hiloEventos.start();
        eventos = new Handler(hiloEventos.getLooper());
        proyeccion.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { detener("Emisión detenida"); }
        }, eventos);

        corriendo = true;
        emitiendo = true;
        estado = "Conectando con " + ip + "…";
        new Thread(new Runnable() { @Override public void run() { emitir(); } }, "espejo-video").start();
        return START_NOT_STICKY;
    }

    Notification notificacion(String texto) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("espejo", "Emisión", NotificationManager.IMPORTANCE_LOW));
        PendingIntent parar = PendingIntent.getService(this, 1,
                new Intent(this, Emision.class).setAction(DETENER), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent abrir = PendingIntent.getActivity(this, 2,
                new Intent(this, Inicio.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "espejo")
                .setSmallIcon(R.drawable.icono)
                .setContentTitle("Espejo")
                .setContentText(texto)
                .setContentIntent(abrir)
                .addAction(new Notification.Action.Builder(null, "Detener", parar).build())
                .setOngoing(true)
                .build();
    }

    void emitir() {
        try {
            socket = new Socket();
            socket.setTcpNoDelay(true);
            socket.setSendBufferSize(512 * 1024);
            socket.connect(new InetSocketAddress(ip, PUERTO), 5000);
            salida = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 128 * 1024));

            ponerTamanoTele(this);
            Thread.sleep(500);   // que el sistema termine de acomodar las apps al tamaño nuevo
            calcularTamano();
            codificador = crearCodificador(ancho, alto);
            Surface entrada = codificador.createInputSurface();
            codificador.start();
            pantallaVirtual = proyeccion.createVirtualDisplay("Espejo", ancho, alto, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, entrada, null, null);
            ((DisplayManager) getSystemService(DISPLAY_SERVICE)).registerDisplayListener(alGirar, eventos);

            if (conSonido) silenciarCelular();
            if (conSonido) new Thread(new Runnable() { @Override public void run() { emitirSonido(); } }, "espejo-sonido").start();
            estado = "Emitiendo a la Maquinita (" + ip + ")";

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            byte[] buf = new byte[256 * 1024];
            cuadros = 0;
            ultimoCuadro = System.currentTimeMillis();
            long ultimoPedido = 0;
            while (corriendo) {
                long ahora = System.currentTimeMillis();
                // Cada 2 s se pide un cuadro completo: si la tele perdió algo, se recupera sola
                if (ahora - ultimoPedido > 2000) {
                    ultimoPedido = ahora;
                    try {
                        android.os.Bundle p = new android.os.Bundle();
                        p.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                        codificador.setParameters(p);
                    } catch (Exception ignored) {}
                    long quieto = ahora - ultimoCuadro;
                    estado = quieto > 4000
                            ? "Conectado, pero Android no está dando imagen. Si elegiste «una app», detené y volvé a emitir eligiendo «Pantalla completa»."
                            : "Emitiendo a la Maquinita (" + ip + ")  ·  " + cuadros + " cuadros";
                }
                if (reconfigurar) {
                    reconfigurar = false;
                    calcularTamano();
                    MediaCodec nuevo = crearCodificador(ancho, alto);
                    Surface sup = nuevo.createInputSurface();
                    nuevo.start();
                    pantallaVirtual.resize(ancho, alto, dpi);
                    pantallaVirtual.setSurface(sup);
                    MediaCodec viejo = codificador;
                    codificador = nuevo;
                    try { viejo.stop(); } catch (Exception ignored) {}
                    viejo.release();
                }
                int o = codificador.dequeueOutputBuffer(info, 20000);
                if (o < 0) continue;
                ByteBuffer ob = codificador.getOutputBuffer(o);
                int n = info.size;
                if (n > 0 && ob != null) {
                    if (n + 8 > buf.length) buf = new byte[n + 8];
                    ob.position(info.offset);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        ByteBuffer.wrap(buf, 0, 8).putInt(ancho).putInt(alto);
                        ob.get(buf, 8, n);
                        enviar(0, buf, n + 8, 0);
                    } else {
                        ob.get(buf, 0, n);
                        enviar(1, buf, n, info.presentationTimeUs);
                        cuadros++;
                        ultimoCuadro = System.currentTimeMillis();
                    }
                }
                codificador.releaseOutputBuffer(o, false);
            }
        } catch (Exception e) {
            if (corriendo) detener(socket != null && socket.isConnected()
                    ? "Se cortó la conexión con la Maquinita"
                    : "No encontré la Maquinita en " + ip + " (¿están en la misma red?)");
        }
    }

    /** Tamaño del video: la pantalla del celular achicada para entrar en 1280x720, en múltiplos de 16. */
    int anchoReal, altoReal;

    static final String PERMISO_TAMANO = "android.permission.WRITE_SECURE_SETTINGS";

    static boolean puedeCambiarTamano(Context c) {
        return c.checkSelfPermission(PERMISO_TAMANO) == PackageManager.PERMISSION_GRANTED;
    }

    static Object servicioVentanas() throws Exception {
        return Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null);
    }

    /**
     * Pone la pantalla del celular en 16:9 (la forma de la tele) mientras emite, como hace "wm size":
     * así la imagen llena la tele sin barras ni recortes. Necesita el permiso dado una vez por adb.
     */
    static void ponerTamanoTele(Context c) {
        if (!puedeCambiarTamano(c)) return;
        try {
            Display d = ((DisplayManager) c.getSystemService(DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
            int w = d.getMode().getPhysicalWidth(), h = d.getMode().getPhysicalHeight();   // orientación natural
            int corto = Math.min(w, h), largo = Math.max(w, h);
            int nuevo = corto * 16 / 9;
            if (nuevo >= largo) return;   // ya es 16:9 o más cuadrado
            int fw = w < h ? corto : nuevo, fh = w < h ? nuevo : corto;
            c.getSharedPreferences("espejo", MODE_PRIVATE).edit().putBoolean("tamano_forzado", true).commit();
            Object wm = servicioVentanas();
            wm.getClass().getMethod("setForcedDisplaySize", int.class, int.class, int.class).invoke(wm, Display.DEFAULT_DISPLAY, fw, fh);
        } catch (Throwable ignored) {}
    }

    static void devolverTamano(Context c) {
        android.content.SharedPreferences sp = c.getSharedPreferences("espejo", MODE_PRIVATE);
        if (!sp.getBoolean("tamano_forzado", false)) return;
        try {
            Object wm = servicioVentanas();
            wm.getClass().getMethod("clearForcedDisplaySize", int.class).invoke(wm, Display.DEFAULT_DISPLAY);
        } catch (Throwable ignored) {}
        sp.edit().remove("tamano_forzado").apply();
    }

    void calcularTamano() {
        Display d = ((DisplayManager) getSystemService(DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
        DisplayMetrics dm = new DisplayMetrics();
        d.getRealMetrics(dm);
        rotacion = d.getRotation();
        anchoReal = dm.widthPixels; altoReal = dm.heightPixels;
        float esc = Math.min(1f, Math.min(MAX_ANCHO / (float) dm.widthPixels, MAX_ALTO / (float) dm.heightPixels));
        ancho = Math.max(16, (int) (dm.widthPixels * esc) / 16 * 16);
        alto = Math.max(16, (int) (dm.heightPixels * esc) / 16 * 16);
        dpi = dm.densityDpi;
    }

    MediaCodec crearCodificador(int w, int h) throws Exception {
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        f.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100_000);   // pantalla quieta: igual manda cuadros
        f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
        f.setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel31);
        try { f.setInteger(MediaFormat.KEY_LATENCY, 1); } catch (Throwable ignored) {}
        MediaCodec c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        try {
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        } catch (Exception e) {
            // algunos codificadores no aceptan perfil/nivel fijos: se prueba sin ellos
            f.removeKey(MediaFormat.KEY_PROFILE);
            f.removeKey(MediaFormat.KEY_LEVEL);
            c.release();
            c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        }
        return c;
    }

    /** Sonido de las apps (YouTube, música, juegos). Las apps que lo prohíben quedan mudas. */
    void emitirSonido() {
        AudioRecord ar = null;
        try {
            AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(proyeccion)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build();
            int frec = 48000;
            AudioFormat fmt = new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(frec).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build();
            int min = AudioRecord.getMinBufferSize(frec, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            ar = new AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(Math.max(min, 3840) * 4)
                    .setAudioPlaybackCaptureConfig(cfg).build();
            byte[] c = new byte[8];
            ByteBuffer.wrap(c).putInt(frec).putInt(2);
            enviar(2, c, 8, 0);
            ar.startRecording();
            byte[] pcm = new byte[3840];   // 20 ms
            while (corriendo) {
                int n = ar.read(pcm, 0, pcm.length);
                if (n > 0) enviar(3, pcm, n, 0);
            }
        } catch (Exception ignored) {
        } finally {
            if (ar != null) { try { ar.stop(); } catch (Exception ignored) {} ar.release(); }
        }
    }

    void enviar(int tipo, byte[] datos, int n, long pts) throws Exception {
        DataOutputStream o = salida;
        if (o == null) return;
        synchronized (o) {
            o.writeByte(tipo);
            o.writeInt(n);
            o.writeLong(pts);
            o.write(datos, 0, n);
            o.flush();
        }
    }

    /**
     * El sonido capturado no depende del volumen del parlante: se baja a cero para que suene
     * solo en la tele, y se guarda el volumen anterior para devolverlo al cortar (aunque la app se cierre de golpe).
     */
    void silenciarCelular() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        android.content.SharedPreferences sp = getSharedPreferences("espejo", MODE_PRIVATE);
        if (!sp.contains("volumen_previo"))
            sp.edit().putInt("volumen_previo", am.getStreamVolume(AudioManager.STREAM_MUSIC)).commit();
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0); } catch (Exception ignored) {}
    }

    static void devolverVolumen(Context c) {
        android.content.SharedPreferences sp = c.getSharedPreferences("espejo", MODE_PRIVATE);
        if (!sp.contains("volumen_previo")) return;
        AudioManager am = (AudioManager) c.getSystemService(AUDIO_SERVICE);
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, sp.getInt("volumen_previo", 5), 0); } catch (Exception ignored) {}
        sp.edit().remove("volumen_previo").apply();
    }

    synchronized void detener(String motivo) {
        devolverVolumen(this);
        devolverTamano(this);
        estado = motivo;
        emitiendo = false;
        boolean estaba = corriendo;
        corriendo = false;
        try { ((DisplayManager) getSystemService(DISPLAY_SERVICE)).unregisterDisplayListener(alGirar); } catch (Exception ignored) {}
        if (socket != null) try { socket.close(); } catch (Exception ignored) {}
        if (pantallaVirtual != null) { pantallaVirtual.release(); pantallaVirtual = null; }
        if (codificador != null) {
            try { codificador.stop(); } catch (Exception ignored) {}
            try { codificador.release(); } catch (Exception ignored) {}
            codificador = null;
        }
        if (proyeccion != null) { MediaProjection p = proyeccion; proyeccion = null; try { p.stop(); } catch (Exception ignored) {} }
        if (hiloEventos != null) hiloEventos.quitSafely();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        super.onDestroy();
        if (corriendo) detener("Emisión detenida");
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
