package com.maquinita.launcher;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.IBinder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Reproduce la música en segundo plano (sigue sonando aunque se salga de la pantalla de Música).
 * Corre en el proceso ":video" junto con las pantallas de Música, que lo usan directamente.
 * Con MediaSession, las teclas ⏯ ⏭ ⏮ del mando funcionan desde cualquier pantalla.
 */
public class MusicaServicio extends Service implements MediaPlayer.OnCompletionListener,
        MediaPlayer.OnPreparedListener, MediaPlayer.OnErrorListener, AudioManager.OnAudioFocusChangeListener {

    static final String ALTERNAR = "alternar", SIGUIENTE = "siguiente", ANTERIOR = "anterior", PARAR = "parar";

    static volatile MusicaServicio actual;
    static final List<Runnable> oyentes = new ArrayList<>();

    final Handler h = new Handler();
    MediaPlayer mp;
    boolean preparado, quiereSonar;
    ArrayList<String> cola = new ArrayList<>(), original = new ArrayList<>();
    int indice;
    boolean aleatorio;
    int repetir;   // 0 no, 1 toda la lista, 2 una canción
    SharedPreferences sp;
    MediaSession sesion;
    AudioManager am;

    /** Empieza a sonar una lista desde una canción. */
    static void reproducir(Context c, ArrayList<String> lista, int indice, boolean mezclar) {
        c.startService(new Intent(c, MusicaServicio.class).putStringArrayListExtra("lista", lista)
                .putExtra("indice", indice).putExtra("mezclar", mezclar));
    }

    static void orden(Context c, String accion) {
        c.startService(new Intent(c, MusicaServicio.class).setAction(accion));
    }

    @Override public void onCreate() {
        super.onCreate();
        actual = this;
        sp = getSharedPreferences("m", MODE_PRIVATE);
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        repetir = sp.getInt("musica_repetir", 0);
        sesion = new MediaSession(this, "Maquinita");
        sesion.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        sesion.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { if (!sonando()) alternar(); }
            @Override public void onPause() { if (sonando()) alternar(); }
            @Override public void onSkipToNext() { siguiente(true); }
            @Override public void onSkipToPrevious() { anterior(); }
            @Override public void onFastForward() { saltar(10000); }
            @Override public void onRewind() { saltar(-10000); }
            @Override public void onStop() { parar(); }
        });
        sesion.setActive(true);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i == null) return START_NOT_STICKY;
        String a = i.getAction();
        if (ALTERNAR.equals(a)) alternar();
        else if (SIGUIENTE.equals(a)) siguiente(true);
        else if (ANTERIOR.equals(a)) anterior();
        else if (PARAR.equals(a)) parar();
        else if (i.hasExtra("lista")) {
            ArrayList<String> l = i.getStringArrayListExtra("lista");
            if (l == null || l.isEmpty()) return START_NOT_STICKY;
            original = new ArrayList<>(l);
            cola = new ArrayList<>(l);
            indice = Math.max(0, Math.min(l.size() - 1, i.getIntExtra("indice", 0)));
            aleatorio = i.getBooleanExtra("mezclar", false);
            if (aleatorio) mezclarDesde(indice);
            cargar(true);
        }
        return START_NOT_STICKY;
    }

    // ------------------------------------------------------------------ control

    String actualRuta() { return cola.isEmpty() ? null : cola.get(indice); }

    boolean sonando() { return mp != null && preparado && mp.isPlaying(); }

    int posicion() { try { return mp != null && preparado ? mp.getCurrentPosition() : 0; } catch (Exception e) { return 0; } }

    int duracion() { try { return mp != null && preparado ? mp.getDuration() : 0; } catch (Exception e) { return 0; } }

    void cargar(boolean sonar) {
        String r = actualRuta();
        if (r == null) return;
        liberarReproductor();
        preparado = false;
        quiereSonar = sonar;
        mp = new MediaPlayer();
        mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
        mp.setOnPreparedListener(this);
        mp.setOnCompletionListener(this);
        mp.setOnErrorListener(this);
        try {
            mp.setDataSource(r);
            mp.prepareAsync();
        } catch (Exception e) {
            h.postDelayed(new Runnable() { @Override public void run() { siguiente(false); } }, 300);
        }
        sp.edit().putLong("mvis:" + r, System.currentTimeMillis()).apply();
        primerPlano();
        avisar();
    }

    @Override public void onPrepared(MediaPlayer m) {
        preparado = true;
        if (quiereSonar && pedirFoco()) m.start();
        estadoSesion();
        primerPlano();
        avisar();
    }

    @Override public void onCompletion(MediaPlayer m) {
        if (repetir == 2) { m.seekTo(0); m.start(); return; }
        siguiente(false);
    }

    @Override public boolean onError(MediaPlayer m, int what, int extra) {
        h.postDelayed(new Runnable() { @Override public void run() { siguiente(false); } }, 500);
        return true;
    }

    void alternar() {
        if (mp == null || !preparado) { if (actualRuta() != null && mp == null) cargar(true); return; }
        if (mp.isPlaying()) mp.pause();
        else if (pedirFoco()) mp.start();
        estadoSesion();
        primerPlano();
        avisar();
    }

    void siguiente(boolean aMano) {
        if (cola.isEmpty()) return;
        if (indice < cola.size() - 1) indice++;
        else if (repetir == 1 || aMano) indice = 0;
        else { // terminó la lista
            if (mp != null) try { mp.seekTo(0); mp.pause(); } catch (Exception ignored) {}
            estadoSesion();
            avisar();
            return;
        }
        cargar(true);
    }

    void anterior() {
        if (cola.isEmpty()) return;
        if (posicion() > 4000) { saltarA(0); return; }   // como en todos los reproductores: primero vuelve al principio
        indice = indice > 0 ? indice - 1 : cola.size() - 1;
        cargar(true);
    }

    void saltar(int ms) { saltarA(Math.max(0, Math.min(duracion() - 1000, posicion() + ms))); }

    void saltarA(int ms) {
        if (mp != null && preparado) { mp.seekTo(ms); avisar(); }
    }

    void irA(int i) {
        if (i < 0 || i >= cola.size()) return;
        indice = i;
        cargar(true);
    }

    void cambiarAleatorio() {
        String r = actualRuta();
        aleatorio = !aleatorio;
        if (aleatorio) mezclarDesde(indice);
        else { cola = new ArrayList<>(original); indice = Math.max(0, cola.indexOf(r)); }
        avisar();
    }

    /** La canción actual queda primera y el resto se mezcla. */
    void mezclarDesde(int i) {
        String r = cola.get(i);
        ArrayList<String> resto = new ArrayList<>(cola);
        resto.remove(i);
        Collections.shuffle(resto, new Random());
        cola = new ArrayList<>();
        cola.add(r);
        cola.addAll(resto);
        indice = 0;
    }

    void cambiarRepetir() {
        repetir = (repetir + 1) % 3;
        sp.edit().putInt("musica_repetir", repetir).apply();
        avisar();
    }

    void parar() {
        liberarReproductor();
        cola.clear();
        am.abandonAudioFocus(this);
        stopForeground(true);
        avisar();
        stopSelf();
    }

    boolean pedirFoco() {
        return am.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    @Override public void onAudioFocusChange(int cambio) {
        // si arranca un video o YouTube, la música se pausa sola
        if (cambio == AudioManager.AUDIOFOCUS_LOSS || cambio == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (sonando()) { mp.pause(); estadoSesion(); primerPlano(); avisar(); }
        }
    }

    // ------------------------------------------------------------------ avisos

    void avisar() {
        h.post(new Runnable() {
            @Override public void run() { for (Runnable r : new ArrayList<>(oyentes)) r.run(); }
        });
    }

    void estadoSesion() {
        PlaybackState.Builder b = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
                        | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_STOP)
                .setState(sonando() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, posicion(), 1f);
        sesion.setPlaybackState(b.build());
    }

    void primerPlano() {
        String r = actualRuta();
        if (r == null) return;
        Musica.Pista p = Musica.pista(this, new java.io.File(r));
        PendingIntent abrir = PendingIntent.getActivity(this, 0, new Intent(this, Sonando.class), PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this)
                .setSmallIcon(R.drawable.icono)
                .setContentTitle(p.titulo)
                .setContentText((sonando() ? "♫ " : "⏸ ") + p.artista)
                .setContentIntent(abrir)
                .setOngoing(true)
                .build();
        startForeground(2, n);
    }

    void liberarReproductor() {
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) {}
            mp.release();
            mp = null;
        }
        preparado = false;
    }

    @Override public void onDestroy() {
        super.onDestroy();
        liberarReproductor();
        sesion.setActive(false);
        sesion.release();
        if (actual == this) actual = null;
        h.removeCallbacksAndMessages(null);
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
