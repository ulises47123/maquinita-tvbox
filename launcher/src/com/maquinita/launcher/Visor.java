package com.maquinita.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;

/** Visor de imágenes: ◀ ▶ para pasar, OK muestra/oculta el nombre. Decodifica al tamaño de la tele para no gastar RAM. */
public class Visor extends Activity {

    ArrayList<String> lista;
    int indice, ancho, alto;
    ImageView img;
    TextView nombre;
    Bitmap actual;
    final Handler h = new Handler();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        DisplayMetrics dm = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(dm);
        ancho = dm.widthPixels; alto = dm.heightPixels;
        lista = getIntent().getStringArrayListExtra("lista");
        indice = getIntent().getIntExtra("indice", 0);
        if (lista == null || lista.isEmpty()) { finish(); return; }

        FrameLayout raiz = new FrameLayout(this);
        raiz.setBackgroundColor(Color.BLACK);
        img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        raiz.addView(img, new FrameLayout.LayoutParams(-1, -1));
        nombre = new TextView(this);
        nombre.setTextSize(TypedValue.COMPLEX_UNIT_PX, 22 * ancho / 1280f);
        nombre.setTextColor(Color.WHITE);
        nombre.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        nombre.setShadowLayer(8, 0, 0, Color.BLACK);
        nombre.setBackgroundColor(0x88000000);
        nombre.setPadding(24, 12, 24, 12);
        raiz.addView(nombre, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        setContentView(raiz);
        cargar();
    }

    void cargar() {
        String p = lista.get(indice);
        nombre.setText(new File(p).getName() + "   (" + (indice + 1) + " de " + lista.size() + ")   ◀ ▶ para pasar");
        nombre.setVisibility(android.view.View.VISIBLE);
        h.removeCallbacksAndMessages(null);
        h.postDelayed(new Runnable() { @Override public void run() { nombre.setVisibility(android.view.View.GONE); } }, 3000);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(p, o);
        int s = 1;
        while (o.outWidth / (s * 2) >= ancho || o.outHeight / (s * 2) >= alto) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap nuevo = BitmapFactory.decodeFile(p, o);
        img.setImageBitmap(nuevo);
        if (actual != null) actual.recycle();
        actual = nuevo;
        if (nuevo == null) nombre.setText("No se pudo abrir: " + new File(p).getName());
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_RIGHT: case KeyEvent.KEYCODE_MEDIA_NEXT:
                if (indice < lista.size() - 1) { indice++; cargar(); }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                if (indice > 0) { indice--; cargar(); }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER: case KeyEvent.KEYCODE_DPAD_UP:
                nombre.setVisibility(nombre.getVisibility() == android.view.View.VISIBLE ? android.view.View.GONE : android.view.View.VISIBLE);
                return true;
        }
        return super.onKeyDown(k, e);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        img.setImageBitmap(null);
        if (actual != null) actual.recycle();
    }
}
