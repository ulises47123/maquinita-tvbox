package com.maquinita.launcher;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/**
 * Servicio en primer plano que vive solo mientras el explorador copia o mueve archivos.
 * Así, si el usuario se va a YouTube a mitad de una copia, Android no mata el proceso ":video"
 * para recuperar memoria y la copia termina igual.
 */
public class Copiando extends Service {

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String txt = i != null && i.getStringExtra("texto") != null ? i.getStringExtra("texto") : "Copiando archivos…";
        Notification n = new Notification.Builder(this)
                .setSmallIcon(R.drawable.icono)
                .setContentTitle("Maquinita")
                .setContentText(txt)
                .setOngoing(true)
                .build();
        startForeground(1, n);
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
