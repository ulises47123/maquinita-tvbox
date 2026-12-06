package com.maquinita.ayudante;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Ayudante del control remoto. Corre como root con app_process (lo arranca init al prender la
 * maquinita) y aprieta teclas en el sistema como si fueran del mando.
 *
 * Escucha por TCP 47002 líneas de texto (UTF-8):
 *   K 19        apretar y soltar la tecla 19 (KEYCODE_DPAD_UP)
 *   L 23        mantener apretada (pulsación larga)
 *   T hola      escribir texto en el campo que tenga el foco
 *   P           responde "OK" (para saber si está vivo)
 * Solo acepta conexiones de la red local.
 */
public class Ayudante {

    static final int PUERTO = 47002;
    static Object im;
    static Method inyectar;
    static final KeyCharacterMap mapa = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);

    public static void main(String[] args) throws Exception {
        im = Class.forName("android.hardware.input.InputManager").getMethod("getInstance").invoke(null);
        inyectar = im.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
        ServerSocket ss = new ServerSocket(PUERTO, 8);
        System.out.println("ayudante del control escuchando en " + PUERTO);
        while (true) {
            final Socket s = ss.accept();
            if (!deLaCasa(s.getInetAddress())) { s.close(); continue; }
            new Thread(new Runnable() { @Override public void run() { atender(s); } }, "control").start();
        }
    }

    static boolean deLaCasa(InetAddress a) {
        return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()
                || a.getHostAddress().startsWith("100.");   // Tailscale / CGNAT
    }

    static void atender(Socket s) {
        try {
            s.setTcpNoDelay(true);
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
            String l;
            while ((l = in.readLine()) != null) {
                if (l.isEmpty()) continue;
                char c = l.charAt(0);
                String arg = l.length() > 2 ? l.substring(2) : "";
                try {
                    if (c == 'K') tecla(Integer.parseInt(arg.trim()), false);
                    else if (c == 'L') tecla(Integer.parseInt(arg.trim()), true);
                    else if (c == 'T') texto(arg);
                    else if (c == 'P') { s.getOutputStream().write("OK\n".getBytes()); s.getOutputStream().flush(); }
                } catch (Exception e) {
                    System.err.println("orden mala: " + l + " → " + e);
                }
            }
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    static void mandar(KeyEvent e) throws Exception {
        inyectar.invoke(im, e, 0);   // 0 = asíncrono: no espera a la app
    }

    static void tecla(int codigo, boolean larga) throws Exception {
        long t = SystemClock.uptimeMillis();
        mandar(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, codigo, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD));
        if (larga) {
            Thread.sleep(600);
            mandar(new KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, codigo, 1, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_FROM_SYSTEM | KeyEvent.FLAG_LONG_PRESS, InputDevice.SOURCE_KEYBOARD));
        }
        mandar(new KeyEvent(t, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, codigo, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD));
    }

    static void texto(String s) throws Exception {
        // Letra por letra: lo que el teclado virtual sabe escribir va como teclas;
        // lo demás (ñ, tildes, emoji) como "texto directo", que los campos de texto aceptan.
        StringBuilder raro = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            i += Character.charCount(cp);
            KeyEvent[] ev = mapa.getEvents(ch.toCharArray());
            if (ev == null) { raro.append(ch); continue; }
            if (raro.length() > 0) { directo(raro.toString()); raro.setLength(0); }
            for (KeyEvent e : ev) mandar(KeyEvent.changeFlags(e, KeyEvent.FLAG_FROM_SYSTEM));
        }
        if (raro.length() > 0) directo(raro.toString());
    }

    @SuppressWarnings("deprecation")
    static void directo(String s) throws Exception {
        mandar(new KeyEvent(SystemClock.uptimeMillis(), s, KeyCharacterMap.VIRTUAL_KEYBOARD, KeyEvent.FLAG_FROM_SYSTEM));
    }
}
