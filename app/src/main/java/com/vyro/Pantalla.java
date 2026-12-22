package com.vyro;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.*;
import java.lang.reflect.Method;
import java.util.concurrent.*;
import rikka.shizuku.Shizuku;

/** Una app externa en una pantalla virtual, dibujada como ventana flotante. Experimental. */
class Pantalla {
  private static final int W = 1170, H = 600;
  private final Activity a;
  private final FrameLayout root;
  private final ExecutorService shell = Executors.newSingleThreadExecutor();
  private TextureView view;
  private VirtualDisplay display;
  private float downX, downY;

  Pantalla(Activity a, FrameLayout root) { this.a = a; this.root = root; }

  /** Devuelve "" si se puede intentar, o el motivo por el que no. */
  String check() {
    try {
      if (!Shizuku.pingBinder()) return "Shizuku no está iniciado";
      if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
        Shizuku.requestPermission(3);
        return "Aceptá el permiso de Shizuku y volvé a tocar la app";
      }
      return "";
    } catch (Exception e) { return "Shizuku: " + e.getMessage(); }
  }

  void open(String pkg) {
    close();
    Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
    if (i == null || i.getComponent() == null) return;
    ComponentName c = i.getComponent();
    view = new TextureView(a);
    view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
      public void onSurfaceTextureAvailable(SurfaceTexture t, int w, int h) {
        t.setDefaultBufferSize(W, H);
        DisplayManager m = (DisplayManager) a.getSystemService(Activity.DISPLAY_SERVICE);
        // PRESENTATION | OWN_CONTENT_ONLY | DESTROY_CONTENT_ON_REMOVAL
        display = m.createVirtualDisplay("vyro", W, H, 240, new Surface(t), 2 | 8 | 256);
        run("am", "start", "--display", id(), "-f", "0x18000000", "-n", c.flattenToString());
      }
      public void onSurfaceTextureSizeChanged(SurfaceTexture t, int w, int h) {}
      public boolean onSurfaceTextureDestroyed(SurfaceTexture t) { return true; }
      public void onSurfaceTextureUpdated(SurfaceTexture t) {}
    });
    view.setOnTouchListener((v, e) -> {
      if (e.getAction() == MotionEvent.ACTION_DOWN) { downX = e.getX(); downY = e.getY(); }
      if (e.getAction() == MotionEvent.ACTION_UP) {
        if (Math.hypot(e.getX() - downX, e.getY() - downY) < 20) tap(e.getX() / W, e.getY() / H);
        else run("input", "-d", id(), "swipe", "" + (int) downX, "" + (int) downY,
            "" + (int) e.getX(), "" + (int) e.getY(), "250");
      }
      return true;
    });
    root.addView(view, new FrameLayout.LayoutParams(W, H));
  }

  private String id() { return display == null ? "0" : "" + display.getDisplay().getDisplayId(); }

  void tap(float u, float v) {
    if (display != null) run("input", "-d", id(), "tap", "" + (int) (u * W), "" + (int) (v * H));
  }

  void place(float cx, float cy, float width, float degrees, boolean visible) {
    if (view == null) return;
    // Fuera de la vista se corre lejos: ocultarla destruiría la superficie
    view.setTranslationX(visible ? cx - W / 2f : 100000);
    view.setTranslationY(cy - H / 2f);
    view.setScaleX(width / W);
    view.setScaleY(width / W);
    view.setRotation(degrees);
  }

  void close() {
    if (display != null) { display.release(); display = null; }
    if (view != null) { root.removeView(view); view = null; }
  }

  private void run(String... cmd) {
    shell.execute(() -> {
      try {
        Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        Process p = (Process) m.invoke(null, cmd, null, null);
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream()));
        StringBuilder err = new StringBuilder();
        for (String line; (line = r.readLine()) != null; ) err.append(line).append('\n');
        if (p.waitFor() != 0 || err.indexOf("Exception") >= 0) say(err.toString());
      } catch (Exception e) { say(e.toString()); }
    });
  }

  private void say(String s) {
    a.runOnUiThread(() -> Toast.makeText(a, "App flotante: " + s, Toast.LENGTH_LONG).show());
  }
}
