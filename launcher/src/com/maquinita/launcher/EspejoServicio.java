package com.maquinita.launcher;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Escucha siempre (proceso ":espejo", muy liviano) por si el celular quiere mostrar su pantalla:
 *  - UDP 47001: responde "MAQUINITA|Maquinita|47000" a quien pregunte "MAQUINITA?" (para que el celular la encuentre sola).
 *  - TCP 47000: cuando el celular se conecta, abre la pantalla de Espejo con esa conexión.
 */
public class EspejoServicio extends Service {

    static final int PUERTO = 47000, PUERTO_BUSQUEDA = 47001;
    static volatile Socket pendiente;      // la conexión que va a tomar la actividad Espejo
    static volatile boolean corriendo;

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (!corriendo) {
            corriendo = true;
            new Thread(new Runnable() { @Override public void run() { escucharTcp(); } }, "espejo-tcp").start();
            new Thread(new Runnable() { @Override public void run() { responderBusquedas(); } }, "espejo-udp").start();
        }
        return START_STICKY;
    }

    void escucharTcp() {
        while (true) {
            try (ServerSocket ss = new ServerSocket()) {
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(PUERTO));
                while (true) {
                    Socket s = ss.accept();
                    s.setTcpNoDelay(true);
                    Socket viejo = pendiente;
                    pendiente = s;
                    if (viejo != null) try { viejo.close(); } catch (Exception ignored) {}
                    Espejo.cortarActual();       // si ya había alguien emitiendo, lo reemplaza el nuevo
                    startActivity(new Intent(this, Espejo.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                }
            } catch (Exception e) {
                try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
            }
        }
    }

    void responderBusquedas() {
        byte[] buf = new byte[256];
        while (true) {
            try (DatagramSocket ds = new DatagramSocket(null)) {
                ds.setReuseAddress(true);
                ds.bind(new InetSocketAddress(PUERTO_BUSQUEDA));
                while (true) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    ds.receive(p);
                    String msj = new String(p.getData(), 0, p.getLength(), "UTF-8").trim();
                    if (!msj.startsWith("MAQUINITA?")) continue;
                    byte[] r = ("MAQUINITA|Maquinita|" + PUERTO).getBytes("UTF-8");
                    ds.send(new DatagramPacket(r, r.length, p.getAddress(), p.getPort()));
                }
            } catch (Exception e) {
                try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
            }
        }
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
