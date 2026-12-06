package com.maquinita.control;

/** Funciones puras (sin Android) para validar IP y preparar comandos de shell. */
public final class Utiles {

    private Utiles() {
    }

    /** True si el texto tiene formato IPv4 a.b.c.d con cada parte entre 0 y 255. */
    public static boolean ipValida(String texto) {
        if (texto == null) {
            return false;
        }
        String[] partes = texto.trim().split("\\.", -1);
        if (partes.length != 4) {
            return false;
        }
        for (String parte : partes) {
            if (!parte.matches("[0-9]{1,3}")) {
                return false;
            }
            if (Integer.parseInt(parte) > 255) {
                return false;
            }
        }
        return true;
    }

    /**
     * Arma el argumento de `input text` para el shell de Android.
     * Los espacios pasan a %s (así los interpreta input) y el texto va entre
     * comillas simples; las comillas simples internas se escapan como '\''.
     * Así $, &, ;, comillas dobles, etc. llegan literales al comando.
     */
    public static String escaparTextoInput(String texto) {
        String sinSaltos = texto.replace("\r", "").replace("\n", "");
        String conEspacios = sinSaltos.replace(" ", "%s");
        return "'" + conEspacios.replace("'", "'\\''") + "'";
    }
}
