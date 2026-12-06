package com.maquinita.launcher;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Convierte un ícono en una versión neón:
 * ícono → zonas de color → contornos vectoriales (SVG) → PNG con trazo neón y resplandor.
 */
final class Neon {

    static final int R = 128;          // resolución de trabajo y de salida
    static final int K = 4;            // cantidad de zonas de color
    static final float MARGEN = 12f;   // lugar para el resplandor
    static final int CIAN = 0xFF2BF3FF;

    /** Cómo se colorean los íconos según el tema. */
    static final class Estilo {
        final String id; final float sat, val, glow; final int relleno, gris, blanco;
        int tinte;   // != 0: todo el ícono en un solo tono (estilo monitor CRT)
        int[] paleta;   // != null: cada color del ícono se lleva al más parecido de la paleta del tema
        Estilo(String id, float sat, float val, float glow, int relleno, int gris, int blanco) {
            this.id = id; this.sat = sat; this.val = val; this.glow = glow;
            this.relleno = relleno; this.gris = gris; this.blanco = blanco;
        }
        Estilo tinte(int c) { tinte = c; return this; }
    }
    /**
     * Estilo con la paleta del tema (idea de ImageGoNord y similares: recolorear a una paleta fija).
     * El ícono conserva sus zonas, pero cada una toma el color de la paleta de tono más cercano.
     */
    static Estilo paleta(String id, float glow, int relleno, int blanco, int... colores) {
        Estilo e = new Estilo(id, 1f, 1f, glow, relleno, colores[0], blanco);
        e.paleta = colores;
        return e;
    }

    static int cercano(Estilo e, float tono) {
        int mejor = e.paleta[0];
        float md = 999;
        float[] hsv = new float[3];
        for (int c : e.paleta) {
            Color.colorToHSV(c, hsv);
            float d = Math.abs(hsv[0] - tono);
            d = Math.min(d, 360 - d);
            if (d < md) { md = d; mejor = c; }
        }
        return mejor;
    }

    static final Estilo NEON = new Estilo("neon", 0.80f, 1f, 1f, 0xB8100620, CIAN, 0xFFE8FDFF);
    static final Estilo PASTEL = new Estilo("pastel", 0.55f, 0.78f, 0.35f, 0xE6FFFFFF, 0xFF8A7BB8, 0xFF8F80C0);
    static final Estilo OSCURO = new Estilo("oscuro", 0.35f, 0.90f, 0.55f, 0xE0060608, 0xFF9A9AAE, 0xFFEDEDF2);
    static final Estilo CRT = new Estilo("crt", 1f, 1f, 1f, 0xE6050A05, 0xFF33FF66, 0xFFB6FFC8).tinte(0xFF33FF66);

    /** Un contorno cerrado (x,y,x,y,...) con su color neón. */
    static final class Trazo {
        final float[] p; final int color; final boolean silueta;
        Trazo(float[] p, int color, boolean silueta) { this.p = p; this.color = color; this.silueta = silueta; }
    }

    /** Procesa un ícono y escribe clave.svg y clave.png. Devuelve false si no sale nada útil. */
    static boolean procesar(Drawable icono, String clave, Estilo e, File dirSvg, File dirPng) throws Exception {
        Bitmap b = Bitmap.createBitmap(R, R, Bitmap.Config.ARGB_8888);
        icono.setBounds(0, 0, R, R);
        icono.draw(new Canvas(b));
        int[] px = new int[R * R];
        b.getPixels(px, 0, R, 0, 0, R, R);
        b.recycle();

        List<Trazo> trazos = vectorizar(px, e);
        if (trazos.isEmpty()) return false;

        dirSvg.mkdirs();
        dirPng.mkdirs();
        try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(dirSvg, clave + ".svg")), "UTF-8")) {
            w.write(svg(trazos, e));
        }
        Bitmap out = pintar(trazos, e);
        try (FileOutputStream o = new FileOutputStream(new File(dirPng, clave + ".png"))) {
            out.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
        out.recycle();
        return true;
    }

    // ------------------------------------------------------------------ vectorizar

    static List<Trazo> vectorizar(int[] px, Estilo e) {
        int n = R * R;
        boolean[] opaco = new boolean[n];
        int cuantos = 0;
        for (int i = 0; i < n; i++) if (Color.alpha(px[i]) >= 128) { opaco[i] = true; cuantos++; }
        List<Trazo> res = new ArrayList<>();
        if (cuantos < 30) return res;

        // k-means simple sobre RGB de los píxeles opacos
        float[][] c = new float[K][3];
        int[] orden = new int[cuantos];
        int j = 0;
        for (int i = 0; i < n; i++) if (opaco[i]) orden[j++] = i;
        // semillas repartidas por luminancia
        Integer[] idx = new Integer[cuantos];
        for (int i = 0; i < cuantos; i++) idx[i] = orden[i];
        final int[] pxf = px;
        java.util.Arrays.sort(idx, new java.util.Comparator<Integer>() {
            @Override public int compare(Integer a, Integer bb) { return Float.compare(lum(pxf[a]), lum(pxf[bb])); }
        });
        for (int k = 0; k < K; k++) {
            int p = px[idx[(int) ((k + 0.5f) * cuantos / K)]];
            c[k][0] = Color.red(p); c[k][1] = Color.green(p); c[k][2] = Color.blue(p);
        }
        int[] lab = new int[n];
        for (int it = 0; it < 8; it++) {
            float[][] suma = new float[K][3];
            int[] cnt = new int[K];
            for (int i = 0; i < n; i++) {
                if (!opaco[i]) { lab[i] = -1; continue; }
                int p = px[i], mejor = 0;
                float md = Float.MAX_VALUE;
                for (int k = 0; k < K; k++) {
                    float dr = Color.red(p) - c[k][0], dg = Color.green(p) - c[k][1], db = Color.blue(p) - c[k][2];
                    float d = dr * dr + dg * dg + db * db;
                    if (d < md) { md = d; mejor = k; }
                }
                lab[i] = mejor;
                suma[mejor][0] += Color.red(p); suma[mejor][1] += Color.green(p); suma[mejor][2] += Color.blue(p);
                cnt[mejor]++;
            }
            for (int k = 0; k < K; k++) if (cnt[k] > 0) {
                c[k][0] = suma[k][0] / cnt[k]; c[k][1] = suma[k][1] / cnt[k]; c[k][2] = suma[k][2] / cnt[k];
            }
        }
        // limpiar bordes con un filtro de mayoría 3x3 (quita el ruido del antialias)
        lab = mayoria(lab);

        int acento = acento(px, opaco, e);
        int[] colK = new int[K];
        for (int k = 0; k < K; k++) colK[k] = neonizar(Color.rgb((int) c[k][0], (int) c[k][1], (int) c[k][2]), acento, e);

        // silueta completa
        for (float[] t : contornos(opaco, 40f)) res.add(new Trazo(t, acento, true));
        // contornos de cada zona de color
        for (int k = 0; k < K; k++) {
            boolean[] m = new boolean[n];
            int tot = 0;
            for (int i = 0; i < n; i++) if (lab[i] == k) { m[i] = true; tot++; }
            if (tot < 25) continue;
            for (float[] t : contornos(m, 22f)) res.add(new Trazo(t, colK[k], false));
        }
        return res;
    }

    static int[] mayoria(int[] lab) {
        int[] o = lab.clone();
        int[] cnt = new int[K];
        for (int y = 1; y < R - 1; y++) for (int x = 1; x < R - 1; x++) {
            int i = y * R + x;
            if (lab[i] < 0) continue;
            java.util.Arrays.fill(cnt, 0);
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int l = lab[i + dy * R + dx];
                if (l >= 0) cnt[l]++;
            }
            int mejor = lab[i];
            for (int k = 0; k < K; k++) if (cnt[k] > cnt[mejor]) mejor = k;
            if (cnt[mejor] >= 5) o[i] = mejor;
        }
        return o;
    }

    /** Contornos cerrados de una máscara (marching squares + Douglas-Peucker). */
    static List<float[]> contornos(boolean[] m, float areaMin) {
        // Puntos medios en coordenadas x2 (enteros). Rango: -1 .. 2R+1
        final int G = 2 * R + 6;
        int[] v1 = new int[G * G], v2 = new int[G * G];
        java.util.Arrays.fill(v1, -1);
        java.util.Arrays.fill(v2, -1);
        for (int j = -1; j < R; j++) for (int i = -1; i < R; i++) {
            int tl = s(m, i, j), tr = s(m, i + 1, j), br = s(m, i + 1, j + 1), bl = s(m, i, j + 1);
            int caso = tl * 8 + tr * 4 + br * 2 + bl;
            if (caso == 0 || caso == 15) continue;
            // puntos medios x2: arriba, derecha, abajo, izquierda
            int T = id(2 * i + 2, 2 * j + 1, G), Rr = id(2 * i + 3, 2 * j + 2, G);
            int B = id(2 * i + 2, 2 * j + 3, G), L = id(2 * i + 1, 2 * j + 2, G);
            switch (caso) {
                case 1: case 14: unir(L, B, v1, v2); break;
                case 2: case 13: unir(B, Rr, v1, v2); break;
                case 3: case 12: unir(L, Rr, v1, v2); break;
                case 4: case 11: unir(T, Rr, v1, v2); break;
                case 6: case 9: unir(T, B, v1, v2); break;
                case 7: case 8: unir(T, L, v1, v2); break;
                case 5: unir(T, Rr, v1, v2); unir(L, B, v1, v2); break;
                case 10: unir(L, T, v1, v2); unir(B, Rr, v1, v2); break;
            }
        }
        List<float[]> res = new ArrayList<>();
        boolean[] visto = new boolean[G * G];
        for (int a = 0; a < G * G; a++) {
            if (v1[a] < 0 || visto[a]) continue;
            ArrayList<Integer> cadena = new ArrayList<>();
            int prev = -1, cur = a;
            while (cur >= 0 && !visto[cur]) {
                visto[cur] = true;
                cadena.add(cur);
                int sig = v1[cur] != prev ? v1[cur] : v2[cur];
                if (sig == prev && v2[cur] != prev) sig = v2[cur];
                prev = cur;
                cur = sig;
            }
            if (cadena.size() < 8) continue;
            float[] pts = new float[cadena.size() * 2];
            for (int q = 0; q < cadena.size(); q++) {
                int k = cadena.get(q);
                pts[2 * q] = (k / G - 2) / 2f;     // x2 → píxeles (el píxel i tiene centro en 2i+1)
                pts[2 * q + 1] = (k % G - 2) / 2f;
            }
            if (Math.abs(area(pts)) < areaMin) continue;
            res.add(simplificar(pts, 0.9f));
        }
        return res;
    }

    static int s(boolean[] m, int x, int y) { return x < 0 || y < 0 || x >= R || y >= R ? 0 : (m[y * R + x] ? 1 : 0); }
    static int id(int x2, int y2, int G) { return (x2 + 2) * G + (y2 + 2); }
    static void unir(int a, int b, int[] v1, int[] v2) {
        if (v1[a] < 0) v1[a] = b; else v2[a] = b;
        if (v1[b] < 0) v1[b] = a; else v2[b] = a;
    }

    static float area(float[] p) {
        float s = 0;
        int n = p.length / 2;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            s += p[2 * i] * p[2 * j + 1] - p[2 * j] * p[2 * i + 1];
        }
        return s / 2f;
    }

    static float[] simplificar(float[] p, float eps) {
        int n = p.length / 2;
        boolean[] queda = new boolean[n];
        // cerrar: partir en el punto 0 y el más lejano a él
        int lejos = 0;
        float md = -1;
        for (int i = 1; i < n; i++) {
            float dx = p[2 * i] - p[0], dy = p[2 * i + 1] - p[1], d = dx * dx + dy * dy;
            if (d > md) { md = d; lejos = i; }
        }
        queda[0] = queda[lejos] = true;
        dp(p, 0, lejos, eps, queda);
        dp2(p, lejos, n, eps, queda);
        int c = 0;
        for (boolean q : queda) if (q) c++;
        float[] o = new float[c * 2];
        int k = 0;
        for (int i = 0; i < n; i++) if (queda[i]) { o[k++] = p[2 * i]; o[k++] = p[2 * i + 1]; }
        return o;
    }

    static void dp(float[] p, int a, int b, float eps, boolean[] queda) {
        if (b <= a + 1) return;
        float ax = p[2 * a], ay = p[2 * a + 1], bx = p[2 * b], by = p[2 * b + 1];
        float dx = bx - ax, dy = by - ay, len = (float) Math.sqrt(dx * dx + dy * dy);
        int mejor = -1;
        float md = eps;
        for (int i = a + 1; i < b; i++) {
            float d = len < 1e-3f ? (float) Math.hypot(p[2 * i] - ax, p[2 * i + 1] - ay)
                    : Math.abs(dy * p[2 * i] - dx * p[2 * i + 1] + bx * ay - by * ax) / len;
            if (d > md) { md = d; mejor = i; }
        }
        if (mejor < 0) return;
        queda[mejor] = true;
        dp(p, a, mejor, eps, queda);
        dp(p, mejor, b, eps, queda);
    }

    /** Tramo final (lejos → vuelta al 0) con índices que dan la vuelta. */
    static void dp2(float[] p, int a, int n, float eps, boolean[] queda) {
        float[] q = new float[(n - a + 1) * 2];
        for (int i = a; i <= n; i++) { int s = i % n; q[2 * (i - a)] = p[2 * s]; q[2 * (i - a) + 1] = p[2 * s + 1]; }
        boolean[] qq = new boolean[n - a + 1];
        dp(q, 0, n - a, eps, qq);
        for (int i = 1; i < n - a; i++) if (qq[i]) queda[a + i] = true;
    }

    // ------------------------------------------------------------------ colores

    static float lum(int p) { return 0.299f * Color.red(p) + 0.587f * Color.green(p) + 0.114f * Color.blue(p); }

    /** Color dominante saturado del ícono (para la silueta y zonas grises). */
    static int acento(int[] px, boolean[] opaco, Estilo e) {
        if (e.tinte != 0) return e.tinte;
        float[] hsv = new float[3];
        float sx = 0, sy = 0, peso = 0;
        for (int i = 0; i < px.length; i++) {
            if (!opaco[i]) continue;
            Color.colorToHSV(px[i], hsv);
            float w = hsv[1] * hsv[2];
            if (w < 0.25f) continue;
            double r = Math.toRadians(hsv[0]);
            sx += Math.cos(r) * w; sy += Math.sin(r) * w; peso += w;
        }
        if (peso < 40) return e.gris;
        float h = (float) Math.toDegrees(Math.atan2(sy, sx));
        if (h < 0) h += 360;
        if (e.paleta != null) return cercano(e, h);
        return Color.HSVToColor(new float[]{h, Math.min(1f, e.sat + 0.05f), e.val});
    }

    static int neonizar(int c, int acento, Estilo e) {
        float[] hsv = new float[3];
        if (e.tinte != 0) {
            // un solo tono; las zonas claras brillan más que las oscuras
            Color.colorToHSV(e.tinte, hsv);
            hsv[2] = 0.55f + 0.45f * lum(c) / 255f;
            if (lum(c) > 200) hsv[1] *= 0.35f;
            return Color.HSVToColor(hsv);
        }
        Color.colorToHSV(c, hsv);
        if (hsv[1] < 0.22f || hsv[2] < 0.2f) {
            // blancos y grises: el "blanco" del estilo; negros: el acento
            return hsv[2] > 0.6f ? e.blanco : acento;
        }
        if (e.paleta != null) return cercano(e, hsv[0]);
        hsv[1] = e == NEON ? Math.max(hsv[1], e.sat) : e.sat;
        hsv[2] = e.val;
        return Color.HSVToColor(hsv);
    }

    // ------------------------------------------------------------------ salida

    static float escala() { return (R - 2 * MARGEN) / R; }

    static Path camino(float[] p) {
        float e = escala();
        Path path = new Path();
        int n = p.length / 2;
        if (n < 3) return path;
        float[] x = new float[n], y = new float[n];
        for (int i = 0; i < n; i++) { x[i] = MARGEN + p[2 * i] * e; y[i] = MARGEN + p[2 * i + 1] * e; }
        path.moveTo((x[0] + x[1]) / 2, (y[0] + y[1]) / 2);
        for (int i = 1; i <= n; i++) {
            int a = i % n, b = (i + 1) % n;
            path.quadTo(x[a], y[a], (x[a] + x[b]) / 2, (y[a] + y[b]) / 2);
        }
        path.close();
        return path;
    }

    static String caminoSvg(float[] p) {
        float e = escala();
        int n = p.length / 2;
        StringBuilder sb = new StringBuilder();
        float[] x = new float[n], y = new float[n];
        for (int i = 0; i < n; i++) { x[i] = MARGEN + p[2 * i] * e; y[i] = MARGEN + p[2 * i + 1] * e; }
        sb.append(String.format(Locale.US, "M%.1f %.1f", (x[0] + x[1]) / 2, (y[0] + y[1]) / 2));
        for (int i = 1; i <= n; i++) {
            int a = i % n, b = (i + 1) % n;
            sb.append(String.format(Locale.US, "Q%.1f %.1f %.1f %.1f", x[a], y[a], (x[a] + x[b]) / 2, (y[a] + y[b]) / 2));
        }
        return sb.append('Z').toString();
    }

    static String hex(int c) { return String.format("#%06X", c & 0xFFFFFF); }

    static String svg(List<Trazo> t, Estilo e) {
        StringBuilder sb = new StringBuilder();
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ").append(R).append(' ').append(R)
                .append("\" width=\"").append(R).append("\" height=\"").append(R).append("\">\n")
                .append("<defs><filter id=\"neon\" x=\"-30%\" y=\"-30%\" width=\"160%\" height=\"160%\">")
                .append("<feGaussianBlur stdDeviation=\"2.6\" result=\"b\"/><feMerge><feMergeNode in=\"b\"/>")
                .append("<feMergeNode in=\"b\"/><feMergeNode in=\"SourceGraphic\"/></feMerge></filter></defs>\n");
        StringBuilder sil = new StringBuilder();
        for (Trazo x : t) if (x.silueta) sil.append(caminoSvg(x.p));
        sb.append("<path d=\"").append(sil).append("\" fill=\"").append(hex(e.relleno)).append("\" fill-opacity=\"")
                .append(String.format(Locale.US, "%.2f", Color.alpha(e.relleno) / 255f)).append("\" fill-rule=\"evenodd\"/>\n");
        sb.append("<g filter=\"url(#neon)\" fill=\"none\" stroke-linejoin=\"round\">\n");
        for (Trazo x : t) {
            sb.append("<path d=\"").append(caminoSvg(x.p)).append("\" stroke=\"").append(hex(x.color))
                    .append("\" stroke-width=\"").append(x.silueta ? "2.4" : "1.8").append("\"/>\n");
        }
        sb.append("</g>\n</svg>\n");
        return sb.toString();
    }

    static Bitmap pintar(List<Trazo> t, Estilo e) {
        Bitmap b = Bitmap.createBitmap(R, R, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Path sil = new Path();
        sil.setFillType(Path.FillType.EVEN_ODD);
        int acento = CIAN;
        for (Trazo x : t) if (x.silueta) { sil.addPath(camino(x.p)); acento = x.color; }
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setStyle(Paint.Style.FILL);
        f.setColor(e.relleno);
        c.drawPath(sil, f);
        f.setColor((acento & 0xFFFFFF) | 0x22000000);
        c.drawPath(sil, f);

        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeJoin(Paint.Join.ROUND);
        glow.setMaskFilter(new BlurMaskFilter(5f, BlurMaskFilter.Blur.NORMAL));
        Paint linea = new Paint(Paint.ANTI_ALIAS_FLAG);
        linea.setStyle(Paint.Style.STROKE);
        linea.setStrokeJoin(Paint.Join.ROUND);
        Paint brillo = new Paint(linea);
        brillo.setColor(e.glow >= 0.9f ? 0xCCFFFFFF : 0x00000000);
        brillo.setStrokeWidth(0.7f);

        for (Trazo x : t) {
            Path p = camino(x.p);
            glow.setColor((x.color & 0xFFFFFF) | ((int) (0xD0 * e.glow) << 24));
            glow.setStrokeWidth(x.silueta ? 6f : 4.5f);
            c.drawPath(p, glow);
        }
        float grosor = e.glow < 0.5f ? 1.5f : 1f;   // sin resplandor la línea tiene que hacerse ver sola
        for (Trazo x : t) {
            Path p = camino(x.p);
            linea.setColor(x.color);
            linea.setStrokeWidth((x.silueta ? 2.4f : 1.8f) * grosor);
            c.drawPath(p, linea);
            c.drawPath(p, brillo);
        }
        return b;
    }
}
