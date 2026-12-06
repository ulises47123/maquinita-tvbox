package com.maquinita.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.IntentFilter;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Explorador de archivos pensado para el control remoto: una lista grande, OK abre, Atrás sube,
 * MENÚ (o mantener OK) muestra las opciones. Modo "medios" muestra solo videos y música.
 */
public class Explorador extends Activity {

    static final String[] VIDEO = {".mp4", ".mkv", ".avi", ".mov", ".webm", ".ts", ".m4v", ".3gp", ".flv", ".mpg", ".mpeg", ".wmv"};
    static final String[] AUDIO = {".mp3", ".m4a", ".aac", ".flac", ".ogg", ".wav", ".opus", ".wma"};
    static final String[] IMAGEN = {".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp"};
    static final int CARPETA = 0, VIDEO_T = 1, AUDIO_T = 2, IMAGEN_T = 3, APK_T = 4, OTRO_T = 5, DOC_T = 6;

    static final class Item { String nombre, detalle; File f; int tipo; }

    // Portapapeles compartido entre aperturas (copiar / mover)
    static File portapapeles;
    static boolean cortar;

    Principal.Tema t;
    float u;
    boolean soloMedios;
    File actual, raizLugar;          // actual == null: lista de lugares
    final List<Item> items = new ArrayList<>();
    ListView lista;
    TextView ruta, titulo, vacio, progreso;
    volatile boolean trabajando;
    BaseAdapter adaptador;
    SharedPreferences sp;
    final Handler h = new Handler();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("m", MODE_PRIVATE);
        t = Principal.TEMAS[Math.max(0, Math.min(Principal.TEMAS.length - 1, sp.getInt("tema", 0)))];
        soloMedios = "medios".equals(getIntent().getStringExtra("modo"));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        u = dm.widthPixels / 1280f;

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(t.claro ? 0xFFFFF6FB : (t.capa | 0xFF000000));

        titulo = texto(34, t.claro ? t.texto : Color.WHITE, t.fuente, t.estiloFuente);
        titulo.setText(soloMedios ? "Videos y música" : "Archivos");
        if (!t.claro) titulo.setShadowLayer(px(14), 0, 0, t.foco);
        FrameLayout.LayoutParams lt = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        lt.setMargins(px(56), px(26), 0, 0);
        raiz.addView(titulo, lt);

        ruta = texto(19, t.claro ? 0xAA5A4E7A : 0xAAFFFFFF, "sans-serif-light", Typeface.NORMAL);
        ruta.setSingleLine(true);
        FrameLayout.LayoutParams lr = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.START);
        lr.setMargins(px(58), px(78), px(56), 0);
        raiz.addView(ruta, lr);

        TextView ayuda = texto(17, t.claro ? 0x995A4E7A : 0x99FFFFFF, "sans-serif-light", Typeface.NORMAL);
        ayuda.setText("OK: abrir   ·   MENÚ o mantener OK: opciones   ·   Atrás: subir");
        FrameLayout.LayoutParams la = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        la.setMargins(0, 0, 0, px(16));
        raiz.addView(ayuda, la);

        lista = new ListView(this);
        lista.setDivider(null);
        lista.setDividerHeight(px(6));
        lista.setSelector(seleccion());
        lista.setDrawSelectorOnTop(false);
        lista.setClipToPadding(false);
        lista.setPadding(px(48), px(6), px(48), px(6));
        lista.setFastScrollEnabled(true);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-1, -1);
        ll.setMargins(0, px(116), 0, px(50));
        raiz.addView(lista, ll);

        // Aviso fijo cuando la carpeta está vacía (un Toast se pierde a los 2 segundos)
        vacio = texto(26, t.claro ? 0xAA5A4E7A : 0xAAFFFFFF, "sans-serif-light", Typeface.NORMAL);
        vacio.setGravity(Gravity.CENTER);
        vacio.setVisibility(View.GONE);
        raiz.addView(vacio, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        // Avance de copias largas (abajo a la derecha)
        progreso = texto(22, Color.WHITE, "sans-serif-light", Typeface.NORMAL);
        progreso.setPadding(px(22), px(12), px(22), px(12));
        GradientDrawable fp = new GradientDrawable();
        fp.setColor(0xE0000000);
        fp.setCornerRadius(px(12));
        fp.setStroke(Math.max(1, px(2)), t.foco);
        progreso.setBackground(fp);
        progreso.setVisibility(View.GONE);
        FrameLayout.LayoutParams lpg = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        lpg.setMargins(0, 0, px(40), px(56));
        raiz.addView(progreso, lpg);

        // Pendrive, disco o SD conectados/quitados: refrescar al instante
        IntentFilter fu = new IntentFilter();
        fu.addAction(Intent.ACTION_MEDIA_MOUNTED);
        fu.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        fu.addAction(Intent.ACTION_MEDIA_REMOVED);
        fu.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        fu.addAction(Intent.ACTION_MEDIA_EJECT);
        fu.addDataScheme("file");
        registerReceiver(unidades, fu);

        adaptador = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup p) {
                LinearLayout fila = (LinearLayout) cv;
                if (fila == null) {
                    fila = new LinearLayout(Explorador.this);
                    fila.setOrientation(LinearLayout.HORIZONTAL);
                    fila.setGravity(Gravity.CENTER_VERTICAL);
                    fila.setPadding(px(18), px(12), px(22), px(12));
                    TextView ic = texto(30, Color.WHITE, "sans-serif", Typeface.NORMAL);
                    ic.setGravity(Gravity.CENTER);
                    fila.addView(ic, new LinearLayout.LayoutParams(px(56), -2));
                    TextView n = texto(25, t.claro ? t.texto : Color.WHITE, "sans-serif-light", Typeface.NORMAL);
                    n.setSingleLine(true);
                    n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                    LinearLayout.LayoutParams ln = new LinearLayout.LayoutParams(0, -2, 1f);
                    ln.leftMargin = px(14);
                    fila.addView(n, ln);
                    TextView d = texto(18, t.claro ? 0xAA5A4E7A : 0x99FFFFFF, "sans-serif-light", Typeface.NORMAL);
                    LinearLayout.LayoutParams ld = new LinearLayout.LayoutParams(-2, -2);
                    ld.leftMargin = px(16);
                    fila.addView(d, ld);
                }
                Item it = items.get(i);
                ((TextView) fila.getChildAt(0)).setText(icono(it.tipo));
                ((TextView) fila.getChildAt(1)).setText(it.nombre);
                ((TextView) fila.getChildAt(2)).setText(it.detalle == null ? "" : it.detalle);
                return fila;
            }
        };
        lista.setAdapter(adaptador);
        lista.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { abrir(items.get(pos)); }
        });
        lista.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) { opciones(items.get(pos)); return true; }
        });

        setContentView(raiz);
        String ultima = sp.getString(clave("carpeta"), null);
        String lugar = sp.getString(clave("lugar"), null);
        if (ultima != null && lugar != null && new File(ultima).isDirectory()) { raizLugar = new File(lugar); mostrar(new File(ultima), null); }
        else mostrar(null, null);
    }

    final BroadcastReceiver unidades = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            final boolean conectado = Intent.ACTION_MEDIA_MOUNTED.equals(i.getAction());
            h.postDelayed(new Runnable() {
                @Override public void run() {
                    aviso(conectado ? "Unidad conectada" : "Unidad quitada");
                    if (actual == null) mostrar(null, null);
                    else if (!actual.isDirectory()) mostrar(null, null);   // se desconectó la que estaba mirando
                }
            }, 600);
        }
    };

    @Override protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(unidades); } catch (Exception ignored) {}
    }

    String clave(String k) { return (soloMedios ? "medios_" : "archivos_") + k; }

    // ------------------------------------------------------------------ listar

    void mostrar(File dir, File enfocar) {
        actual = dir;
        items.clear();
        if (dir == null) {
            ruta.setText("Elegí un lugar");
            sp.edit().remove(clave("carpeta")).remove(clave("lugar")).apply();
            lugar("Descargas (documentos de LocalSend)", "/sdcard/Download");
            lugar("Películas (videos de LocalSend)", "/sdcard/Movies");
            lugar("Música", "/sdcard/Music");
            if (!soloMedios) lugar("Imágenes (fotos de LocalSend)", "/sdcard/Pictures");
            if (!soloMedios) lugar("Cámara (DCIM)", "/sdcard/DCIM");
            if (!soloMedios) lugar("Fondos de la Maquinita", Principal.DIR_FONDOS_PROPIOS);
            lugar("Memoria interna (todo)", "/sdcard");
            File[] st = new File("/storage").listFiles();
            if (st != null) for (File s : st) {
                String n = s.getName();
                if (!n.equals("emulated") && !n.equals("self") && s.canRead()) lugar("Pendrive / tarjeta (" + n + ")", s.getPath());
            }
            for (String usb : new String[]{"/mnt/usb_storage", "/mnt/external_sd", "/mnt/usbhost"}) {
                File[] hijos = new File(usb).listFiles();
                if (hijos != null && hijos.length > 0) lugar("USB (" + usb + ")", usb);
            }
        } else {
            ruta.setText(dir.getPath());
            sp.edit().putString(clave("carpeta"), dir.getPath()).putString(clave("lugar"), raizLugar.getPath()).apply();
            File[] fs = dir.listFiles();
            if (fs == null) fs = new File[0];
            Arrays.sort(fs, new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
            for (File f : fs) {
                if (f.getName().startsWith(".")) continue;
                Item it = new Item();
                it.f = f;
                it.nombre = f.getName();
                if (f.isDirectory()) { it.tipo = CARPETA; it.detalle = "carpeta"; }
                else {
                    it.tipo = tipo(f.getName());
                    if (soloMedios && it.tipo != VIDEO_T && it.tipo != AUDIO_T) continue;
                    it.detalle = f.getName().endsWith(PARCIAL) ? "copia incompleta (se puede borrar)" : tamano(f.length());
                }
                items.add(it);
            }
        }
        if (items.isEmpty() && dir != null) {
            vacio.setText(soloMedios
                    ? "No hay videos ni música en esta carpeta\n\nAtrás: volver   ·   MENÚ: más opciones"
                    : "Carpeta vacía\n\nAtrás: volver   ·   MENÚ: pegar o crear carpeta");
            vacio.setVisibility(View.VISIBLE);
        } else vacio.setVisibility(View.GONE);
        adaptador.notifyDataSetChanged();
        int sel = 0;
        if (enfocar != null) for (int i = 0; i < items.size(); i++) if (items.get(i).f.equals(enfocar)) sel = i;
        lista.setSelection(sel);
        lista.requestFocus();
    }

    void lugar(String nombre, String ruta) {
        File f = new File(ruta);
        if (!f.isDirectory()) return;
        Item it = new Item();
        it.nombre = nombre; it.f = f; it.tipo = CARPETA;
        long total = f.getTotalSpace(), libre = f.getUsableSpace();
        it.detalle = total > 0 ? "libre " + tamano(libre) + " de " + tamano(total) : "lugar";
        items.add(it);
    }

    // ------------------------------------------------------------------ abrir

    void abrir(Item it) {
        if (it.tipo == CARPETA) {
            if (actual == null) raizLugar = it.f;
            mostrar(it.f, null);
            return;
        }
        switch (it.tipo) {
            case AUDIO_T: {
                // las canciones van al reproductor de música (sigue sonando al salir)
                ArrayList<String> canciones = new ArrayList<>();
                int indice = 0;
                for (Item x : items) if (x.tipo == AUDIO_T) { if (x == it) indice = canciones.size(); canciones.add(x.f.getPath()); }
                MusicaServicio.reproducir(this, canciones, indice, false);
                startActivity(new Intent(this, Sonando.class));
                break;
            }
            case VIDEO_T: {
                ArrayList<String> hermanos = new ArrayList<>();
                int indice = 0;
                for (Item x : items) if (x.tipo == VIDEO_T) { if (x == it) indice = hermanos.size(); hermanos.add(x.f.getPath()); }
                startActivity(new Intent(this, Reproductor.class).putStringArrayListExtra("lista", hermanos).putExtra("indice", indice));
                break;
            }
            case IMAGEN_T: {
                ArrayList<String> hermanos = new ArrayList<>();
                int indice = 0;
                for (Item x : items) if (x.tipo == IMAGEN_T) { if (x == it) indice = hermanos.size(); hermanos.add(x.f.getPath()); }
                startActivity(new Intent(this, Visor.class).putStringArrayListExtra("lista", hermanos).putExtra("indice", indice));
                break;
            }
            case DOC_T:
                startActivity(new Intent(this, Lector.class).putExtra("ruta", it.f.getPath()));
                break;
            case APK_T:
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(it.f), "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) { aviso("No se pudo abrir el instalador"); }
                break;
            default:
                String ext = MimeTypeMap.getFileExtensionFromUrl(Uri.fromFile(it.f).toString());
                String mime = ext == null ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(it.f), mime == null ? "*/*" : mime)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) { aviso("No hay ninguna app para abrir este archivo"); }
        }
    }

    // ------------------------------------------------------------------ opciones

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_MENU || k == KeyEvent.KEYCODE_INFO) {
            int pos = lista.getSelectedItemPosition();
            opciones(pos >= 0 && pos < items.size() ? items.get(pos) : null);
            return true;
        }
        return super.onKeyDown(k, e);
    }

    void opciones(final Item it) {
        final ArrayList<String> op = new ArrayList<>();
        final ArrayList<Runnable> acc = new ArrayList<>();
        boolean enLugares = actual == null;
        if (it != null) {
            op.add("Abrir"); acc.add(new Runnable() { @Override public void run() { abrir(it); } });
            if (!enLugares) {
                op.add("Copiar"); acc.add(new Runnable() { @Override public void run() { portapapeles = it.f; cortar = false; aviso("Copiado. Andá a otra carpeta y elegí «Pegar aquí»"); } });
                op.add("Mover (cortar)"); acc.add(new Runnable() { @Override public void run() { portapapeles = it.f; cortar = true; aviso("Listo para mover. Andá a otra carpeta y elegí «Pegar aquí»"); } });
                op.add("Renombrar"); acc.add(new Runnable() { @Override public void run() { renombrar(it); } });
                op.add("Borrar"); acc.add(new Runnable() { @Override public void run() { confirmarBorrar(it); } });
            }
            op.add("Detalles"); acc.add(new Runnable() { @Override public void run() { detalles(it); } });
        }
        if (!enLugares && portapapeles != null) {
            op.add((cortar ? "Mover aquí: " : "Pegar aquí: ") + portapapeles.getName());
            acc.add(new Runnable() { @Override public void run() { pegar(); } });
        }
        if (!enLugares) {
            op.add("Nueva carpeta"); acc.add(new Runnable() { @Override public void run() { nuevaCarpeta(); } });
        }
        op.add("Volver a los lugares"); acc.add(new Runnable() { @Override public void run() { mostrar(null, null); } });
        dialogo().setTitle(it != null ? it.nombre : "Opciones")
                .setItems(op.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { acc.get(w).run(); }
                }).show();
    }

    void confirmarBorrar(final Item it) {
        AlertDialog d = dialogo().setTitle("¿Borrar?")
                .setMessage(it.nombre + (it.tipo == CARPETA ? "\n\n(con todo lo que tiene adentro)" : ""))
                .setNegativeButton("No", null)
                .setPositiveButton("Sí, borrar", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        trabajo("Borrando…", new Tarea() { @Override public boolean hacer() { return borrar(it.f); } }, "Borrado");
                    }
                }).show();
        d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();   // por seguridad, el foco arranca en "No"
    }

    void pegar() {
        final File origen = portapapeles;
        final boolean mover = cortar;
        if (origen == null || actual == null) return;
        final File destino = libre(new File(actual, origen.getName()));
        if (origen.isDirectory() && actual.getPath().startsWith(origen.getPath())) { aviso("No se puede pegar una carpeta dentro de sí misma"); return; }
        trabajo(mover ? "Moviendo…" : "Copiando…", new Tarea() {
            @Override public boolean hacer() {
                if (mover && origen.renameTo(destino)) return true;
                aCopiar = medir(origen);
                if (aCopiar > actual.getUsableSpace()) return false;   // no entra: ni empezar
                boolean ok = copiar(origen, destino);
                if (ok && mover) ok = borrar(origen);
                return ok;
            }
        }, mover ? "Movido" : "Copiado");
        if (mover) portapapeles = null;
    }

    void nuevaCarpeta() {
        pedirNombre("Nueva carpeta", "Carpeta nueva", new Nombre() {
            @Override public void listo(String n) {
                File f = libre(new File(actual, n));
                if (f.mkdirs()) { aviso("Creada: " + f.getName()); mostrar(actual, f); }
                else aviso("No se pudo crear la carpeta");
            }
        });
    }

    void renombrar(final Item it) {
        pedirNombre("Renombrar", it.nombre, new Nombre() {
            @Override public void listo(String n) {
                if (n.equals(it.nombre)) return;
                File nuevo = new File(it.f.getParentFile(), n);
                if (nuevo.exists()) { aviso("Ya existe algo con ese nombre"); return; }
                if (it.f.renameTo(nuevo)) { aviso("Renombrado"); mostrar(actual, nuevo); }
                else aviso("No se pudo renombrar");
            }
        });
    }

    interface Nombre { void listo(String n); }

    /** Pide un nombre con el teclado en pantalla. Deja seleccionado el nombre sin la extensión. */
    void pedirNombre(String titulo, String inicial, final Nombre r) {
        final EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(26));
        e.setText(inicial);
        int punto = inicial.lastIndexOf('.');
        e.setSelection(0, punto > 0 ? punto : inicial.length());
        FrameLayout marco = new FrameLayout(this);
        marco.setPadding(px(24), px(10), px(24), 0);
        marco.addView(e);
        final AlertDialog d = dialogo().setTitle(titulo).setView(marco)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Listo", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) {
                        String n = e.getText().toString().trim().replaceAll("[/\\\\:*?\"<>|]", "_");
                        if (n.isEmpty() || n.equals(".") || n.equals("..")) { aviso("Nombre vacío"); return; }
                        r.listo(n);
                    }
                }).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        d.show();
        e.requestFocus();
    }

    void detalles(Item it) {
        String txt = "Ruta: " + it.f.getPath() + "\n"
                + "Modificado: " + new SimpleDateFormat("dd/MM/yyyy HH:mm", Principal.ES).format(new Date(it.f.lastModified())) + "\n";
        if (it.tipo == CARPETA) {
            String[] hijos = it.f.list();
            txt += "Contiene: " + (hijos == null ? 0 : hijos.length) + " elementos";
        } else txt += "Tamaño: " + tamano(it.f.length());
        long libre = (actual != null ? actual : it.f).getUsableSpace();
        txt += "\nEspacio libre: " + tamano(libre);
        dialogo().setTitle(it.nombre).setMessage(txt).setPositiveButton("Listo", null).show();
    }

    // ------------------------------------------------------------------ operaciones de archivos

    interface Tarea { boolean hacer(); }

    void trabajo(final String msj, final Tarea tarea, final String hecho) {
        if (trabajando) { aviso("Esperá a que termine la operación anterior"); return; }
        trabajando = true;
        copiados = 0; aCopiar = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        progreso.setText(msj);
        progreso.setVisibility(View.VISIBLE);
        try { startService(new Intent(this, Copiando.class).putExtra("texto", msj)); } catch (Exception ignored) {}
        final Runnable avance = new Runnable() {
            @Override public void run() {
                if (!trabajando) return;
                if (aCopiar > 0) progreso.setText(msj + "  " + (int) (100 * copiados / aCopiar) + " %   (" + tamano(copiados) + " de " + tamano(aCopiar) + ")");
                h.postDelayed(this, 500);
            }
        };
        h.post(avance);
        new Thread(new Runnable() {
            @Override public void run() {
                // prioridad baja: la copia no le quita CPU al video ni al launcher
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                boolean ok;
                try { ok = tarea.hacer(); } catch (Throwable e) { ok = false; }
                final boolean r = ok;
                h.post(new Runnable() {
                    @Override public void run() {
                        trabajando = false;
                        stopService(new Intent(Explorador.this, Copiando.class));
                        progreso.setVisibility(View.GONE);
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        aviso(r ? hecho : "No se pudo completar (¿sin espacio, unidad quitada o sin permiso?)");
                        if (actual != null) mostrar(actual.isDirectory() ? actual : null, null);
                    }
                });
            }
        }).start();
    }

    static final String PARCIAL = ".parcial";
    static volatile long copiados, aCopiar;

    static long medir(File f) {
        if (!f.isDirectory()) return f.length();
        long s = 0;
        File[] hijos = f.listFiles();
        if (hijos != null) for (File x : hijos) s += medir(x);
        return s;
    }

    static File libre(File f) {
        if (!f.exists()) return f;
        String n = f.getName(), base = n, ext = "";
        int p = n.lastIndexOf('.');
        if (p > 0 && !f.isDirectory()) { base = n.substring(0, p); ext = n.substring(p); }
        for (int i = 2; ; i++) {
            File c = new File(f.getParentFile(), base + " (" + i + ")" + ext);
            if (!c.exists()) return c;
        }
    }

    static boolean copiar(File a, File b) {
        if (a.isDirectory()) {
            if (!b.mkdirs()) return false;
            File[] hijos = a.listFiles();
            if (hijos != null) for (File x : hijos) if (!copiar(x, new File(b, x.getName()))) return false;
            return true;
        }
        // Se escribe a "nombre.parcial" y recién al terminar se renombra: si se corta la luz o se quita
        // el pendrive a mitad de camino, nunca queda un archivo roto con el nombre bueno.
        File tmp = new File(b.getPath() + PARCIAL);
        try (InputStream in = new FileInputStream(a); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[128 * 1024];
            int n;
            long sinBajar = 0;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                copiados += n;
                sinBajar += n;
                // cada 16 MB se baja al disco: así los datos pendientes no se acumulan en la RAM
                if (sinBajar >= 16L * 1024 * 1024) { out.getFD().sync(); sinBajar = 0; }
            }
            out.getFD().sync();
        } catch (Exception e) {
            tmp.delete();
            return false;
        }
        if (tmp.renameTo(b)) return true;
        tmp.delete();
        return false;
    }

    static boolean borrar(File f) {
        if (f.isDirectory()) {
            File[] hijos = f.listFiles();
            if (hijos != null) for (File x : hijos) if (!borrar(x)) return false;
        }
        return f.delete();
    }

    // ------------------------------------------------------------------ navegación hacia atrás

    @Override public void onBackPressed() {
        if (actual == null) { finish(); return; }
        if (raizLugar == null || actual.equals(raizLugar) || actual.getParentFile() == null) mostrar(null, null);
        else mostrar(actual.getParentFile(), actual);
    }

    // ------------------------------------------------------------------ utilidades

    static int tipo(String nombre) {
        String n = nombre.toLowerCase(Locale.ROOT);
        for (String e : VIDEO) if (n.endsWith(e)) return VIDEO_T;
        for (String e : AUDIO) if (n.endsWith(e)) return AUDIO_T;
        for (String e : IMAGEN) if (n.endsWith(e)) return IMAGEN_T;
        if (n.endsWith(".apk")) return APK_T;
        if (Lector.soporta(n)) return DOC_T;
        return OTRO_T;
    }

    static String icono(int tipo) {
        switch (tipo) {
            case CARPETA: return "📁";
            case VIDEO_T: return "🎬";
            case AUDIO_T: return "🎵";
            case IMAGEN_T: return "🖼";
            case APK_T: return "📦";
            case DOC_T: return "📑";
            default: return "📄";
        }
    }

    static String tamano(long b) {
        if (b >= 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f GB", b / 1073741824f);
        if (b >= 1024L * 1024) return String.format(Locale.US, "%.1f MB", b / 1048576f);
        return String.format(Locale.US, "%d KB", Math.max(1, b / 1024));
    }

    AlertDialog.Builder dialogo() { return Principal.dialogoGrande(this, t.claro); }

    int px(float v) { return Math.round(v * u); }

    TextView texto(float tam, int color, String fuente, int estilo) {
        TextView tx = new TextView(this);
        tx.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(tam));
        tx.setTextColor(color);
        tx.setTypeface(Typeface.create(fuente, estilo));
        tx.setIncludeFontPadding(false);
        return tx;
    }

    StateListDrawable seleccion() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(t.rellenoFoco);
        g.setCornerRadius(px(14));
        g.setStroke(Math.max(1, px(3)), t.foco);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{}, g);
        return s;
    }

    void aviso(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
