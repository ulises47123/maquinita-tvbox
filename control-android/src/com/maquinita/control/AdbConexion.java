package com.maquinita.control;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Cliente ADB mínimo sobre TCP, en Java puro (sin librerías).
 * Hace CNXN y abre streams "shell:comando". No implementa RSA: el aparato
 * tiene ro.adb.secure=0; si pide AUTH se avisa con AutorizacionRequerida.
 *
 * Todos los métodos de red deben llamarse desde un hilo aparte, nunca desde la interfaz.
 */
public class AdbConexion {

    // Comandos del protocolo ADB (códigos ASCII little-endian)
    static final int A_CNXN = 0x4e584e43;
    static final int A_AUTH = 0x48545541;
    static final int A_OPEN = 0x4e45504f;
    static final int A_OKAY = 0x59414b4f;
    static final int A_CLSE = 0x45534c43;
    static final int A_WRTE = 0x45545257;

    static final int VERSION = 0x01000000;
    static final int MAXDATA = 4096;
    public static final int PUERTO = 5555;
    public static final int TIMEOUT_MS = 4000;
    static final int MAX_DATOS = 1 << 20; // tope de seguridad para un payload

    /** El aparato exige autorización RSA, que esta app no implementa. */
    public static class AutorizacionRequerida extends IOException {
        public AutorizacionRequerida() {
            super("El aparato pide autorización");
        }
    }

    static final class Mensaje {
        final int comando, arg0, arg1;
        final byte[] datos;

        Mensaje(int comando, int arg0, int arg1, byte[] datos) {
            this.comando = comando;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.datos = datos;
        }
    }

    private final String ip;
    private Socket socket;
    private DataInputStream entrada;
    private OutputStream salida;
    private int proximoLocalId = 1;

    public AdbConexion(String ip) {
        this.ip = ip;
    }

    public synchronized boolean estaConectado() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    /** Abre el socket y hace el saludo CNXN. Cierra lo anterior si existía. */
    public synchronized void conectar() throws IOException {
        cerrar();
        Socket s = new Socket();
        s.connect(new InetSocketAddress(ip, PUERTO), TIMEOUT_MS);
        s.setSoTimeout(TIMEOUT_MS);
        s.setTcpNoDelay(true);
        socket = s;
        entrada = new DataInputStream(new BufferedInputStream(s.getInputStream()));
        salida = s.getOutputStream();
        try {
            enviar(A_CNXN, VERSION, MAXDATA, "host::\0".getBytes("UTF-8"));
            while (true) {
                Mensaje m = leer();
                if (m.comando == A_CNXN) {
                    return;
                }
                if (m.comando == A_AUTH) {
                    throw new AutorizacionRequerida();
                }
            }
        } catch (IOException e) {
            cerrar();
            throw e;
        }
    }

    /** Ejecuta un comando de shell y devuelve su salida. Lanza IOException si falla. */
    public synchronized String ejecutarShell(String comando) throws IOException {
        if (!estaConectado()) {
            conectar();
        }
        int local = proximoLocalId++;
        int remoto = -1;
        StringBuilder salidaTexto = new StringBuilder();
        try {
            enviar(A_OPEN, local, 0, ("shell:" + comando + "\0").getBytes("UTF-8"));
            while (true) {
                Mensaje m = leer();
                if (m.comando == A_AUTH) {
                    throw new AutorizacionRequerida();
                }
                if (m.comando == A_OKAY && m.arg1 == local) {
                    remoto = m.arg0;
                } else if (m.comando == A_WRTE && m.arg1 == local) {
                    salidaTexto.append(new String(m.datos, "UTF-8"));
                    enviar(A_OKAY, local, m.arg0, null);
                } else if (m.comando == A_CLSE && m.arg1 == local) {
                    break;
                }
                // Otros mensajes (de otros streams) se ignoran
            }
            if (remoto != -1) {
                enviar(A_CLSE, local, remoto, null);
            }
        } catch (IOException e) {
            cerrar(); // el stream quedó en un estado desconocido: se rehace la conexión
            throw e;
        }
        return salidaTexto.toString();
    }

    /** Igual que ejecutarShell, pero si la conexión se cayó reconecta una vez y reintenta. */
    public synchronized String ejecutarConReintento(String comando) throws IOException {
        try {
            return ejecutarShell(comando);
        } catch (AutorizacionRequerida e) {
            throw e;
        } catch (IOException e) {
            cerrar();
            return ejecutarShell(comando);
        }
    }

    public synchronized void cerrar() {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignorado) {
                // nada que hacer al cerrar
            }
        }
        socket = null;
        entrada = null;
        salida = null;
    }

    private void enviar(int comando, int arg0, int arg1, byte[] datos) throws IOException {
        int largo = datos == null ? 0 : datos.length;
        int suma = 0;
        if (datos != null) {
            for (byte b : datos) {
                suma += (b & 0xFF);
            }
        }
        ByteBuffer cabecera = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        cabecera.putInt(comando);
        cabecera.putInt(arg0);
        cabecera.putInt(arg1);
        cabecera.putInt(largo);
        cabecera.putInt(suma);
        cabecera.putInt(comando ^ 0xFFFFFFFF);
        salida.write(cabecera.array());
        if (largo > 0) {
            salida.write(datos);
        }
        salida.flush();
    }

    private Mensaje leer() throws IOException {
        byte[] cabecera = new byte[24];
        entrada.readFully(cabecera);
        ByteBuffer b = ByteBuffer.wrap(cabecera).order(ByteOrder.LITTLE_ENDIAN);
        int comando = b.getInt();
        int arg0 = b.getInt();
        int arg1 = b.getInt();
        int largo = b.getInt();
        b.getInt(); // checksum: no se valida
        int magic = b.getInt();
        if (magic != (comando ^ 0xFFFFFFFF) || largo < 0 || largo > MAX_DATOS) {
            throw new IOException("Cabecera ADB inválida");
        }
        byte[] datos = new byte[largo];
        if (largo > 0) {
            entrada.readFully(datos);
        }
        return new Mensaje(comando, arg0, arg1, datos);
    }
}
