package com.vyro;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.webkit.*;
import android.content.ContentUris;
import android.content.pm.*;
import android.database.Cursor;
import android.provider.MediaStore;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.util.Base64;
import java.io.*;
import java.util.*;
import org.json.*;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
  private WebView web;
  private Pantalla pantalla;
  private ValueCallback<Uri[]> chooser;
  private boolean loaded = false;
  private final String token = UUID.randomUUID().toString();

  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (((android.os.PowerManager) getSystemService(POWER_SERVICE)).isSustainedPerformanceModeSupported())
      getWindow().setSustainedPerformanceMode(true);
    Display screen = getWindowManager().getDefaultDisplay();
    Display.Mode best = screen.getMode();
    for (Display.Mode m : screen.getSupportedModes())
      if (m.getPhysicalWidth() == best.getPhysicalWidth() && m.getRefreshRate() > best.getRefreshRate()) best = m;
    WindowManager.LayoutParams params = getWindow().getAttributes();
    params.preferredDisplayModeId = best.getModeId();
    getWindow().setAttributes(params);
    if (android.os.Build.VERSION.SDK_INT >= 33) {
      android.app.GameManager games = getSystemService(android.app.GameManager.class);
      if (games != null) games.setGameState(new android.app.GameState(false, android.app.GameState.MODE_GAMEPLAY_UNINTERRUPTIBLE));
    }
    try { Shizuku.addRequestPermissionResultListener((code, result) -> {}); } catch (Throwable ignored) {}

    web = new WebView(this);
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setDomStorageEnabled(true);
    web.getSettings().setMediaPlaybackRequiresUserGesture(false);
    web.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        if (!"vyro.local".equals(r.getUrl().getHost())) return null;
        String path = r.getUrl().getPath();
        if (path.startsWith("/media/")) {
          if (!token.equals(r.getUrl().getQueryParameter("t"))) return null;
          try {
            return new WebResourceResponse("image/jpeg", null, getContentResolver().openInputStream(
                ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Long.parseLong(path.substring(7)))));
          } catch (Exception e) { return null; }
        }
        if (path.startsWith("/mp/")) {
          try {
            InputStream in = getAssets().open("mediapipe/" + path.substring(4));
            String mime = path.endsWith(".wasm") ? "application/wasm"
                : path.endsWith(".mjs") || path.endsWith(".js") ? "application/javascript"
                : "application/octet-stream";
            Map<String,String> h = new HashMap<>();
            h.put("Access-Control-Allow-Origin","*");
            return new WebResourceResponse(mime, null, 200, "OK", h, in);
          } catch (IOException e) { return null; }
        }
        try {
          InputStream in = getAssets().open("index.html");
          String html = new Scanner(in, "UTF-8").useDelimiter("\\A").next().replace("__TOKEN__", token);
          return new WebResourceResponse("text/html", "utf-8", new ByteArrayInputStream(html.getBytes("UTF-8")));
        } catch (IOException e) { return null; }
      }
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        if (!r.isForMainFrame() || "vyro.local".equals(r.getUrl().getHost())) return false;
        startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()));
        return true;
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public void onPermissionRequest(PermissionRequest r) {
        if ("vyro.local".equals(r.getOrigin().getHost())) r.grant(r.getResources());
        else r.deny();
      }
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (chooser != null) chooser.onReceiveValue(null);
        chooser = cb;
        startActivityForResult(p.createIntent(), 2);
        return true;
      }
      @Override public boolean onConsoleMessage(ConsoleMessage m) {
        android.util.Log.e("VYRO", m.message() + " @" + m.lineNumber());
        return true;
      }
    });
    web.addJavascriptInterface(new Apps(), "Android");

    android.widget.FrameLayout root = new android.widget.FrameLayout(this);
    root.addView(web);
    pantalla = new Pantalla(this, root);
    setContentView(root);

    if (hasCamera()) loadGame();
    else requestPermissions(android.os.Build.VERSION.SDK_INT >= 33
        ? new String[]{Manifest.permission.CAMERA, "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO"}
        : new String[]{Manifest.permission.CAMERA, Manifest.permission.READ_EXTERNAL_STORAGE}, 1);
  }

  private boolean hasCamera() {
    return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
  }

  private void loadGame() {
    if (loaded || web == null) return;
    loaded = true;
    web.loadUrl("https://vyro.local/");
  }

  @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
    super.onRequestPermissionsResult(code, perms, res);
    if (code == 1) loadGame();
  }

  class Apps {
    @JavascriptInterface public String apps(String t) {
      JSONArray list = new JSONArray();
      if (!token.equals(t)) return "[]";
      PackageManager pm = getPackageManager();
      Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
      for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
        try {
          Bitmap b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
          Drawable d = r.loadIcon(pm);
          d.setBounds(0, 0, 64, 64);
          d.draw(new Canvas(b));
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          b.compress(Bitmap.CompressFormat.PNG, 100, out);
          list.put(new JSONObject().put("n", r.loadLabel(pm).toString()).put("p", r.activityInfo.packageName)
              .put("i", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)));
        } catch (Exception e) { android.util.Log.w("VYRO", e); }
      }
      return list.toString();
    }
    @JavascriptInterface public String media(String t, int page) {
      JSONArray list = new JSONArray();
      if (!token.equals(t)) return "[]";
      try (Cursor c = getContentResolver().query(MediaStore.Files.getContentUri("external"),
          new String[]{"_id", "media_type"}, "media_type IN (1,3)", null, "date_added DESC")) {
        for (int i = page * 12; c != null && i < page * 12 + 12 && c.moveToPosition(i); i++) {
          long id = c.getLong(0);
          boolean video = c.getInt(1) == 3;
          Bitmap b = video
              ? MediaStore.Video.Thumbnails.getThumbnail(getContentResolver(), id, 1, null)
              : MediaStore.Images.Thumbnails.getThumbnail(getContentResolver(), id, 1, null);
          if (b == null) continue;
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          b.compress(Bitmap.CompressFormat.JPEG, 70, out);
          list.put(new JSONObject().put("id", id).put("v", video)
              .put("th", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)));
        }
      } catch (Exception e) { android.util.Log.w("VYRO", e); }
      return list.toString();
    }
    @JavascriptInterface public void play(String t, long id) {
      if (!token.equals(t)) return;
      Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(
          ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id), "video/*")
          .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      runOnUiThread(() -> startActivity(i));
    }
    @JavascriptInterface public boolean hasGyro(String t) {
      return ((android.hardware.SensorManager) getSystemService(SENSOR_SERVICE))
          .getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) != null;
    }
    @JavascriptInterface public String floating(String t, String pkg) {
      if (!token.equals(t)) return "Sin permiso";
      String why = pantalla.check();
      if (why.isEmpty()) runOnUiThread(() -> pantalla.open(pkg));
      return why;
    }
    @JavascriptInterface public void place(String t, float x, float y, float w, float deg, boolean visible) {
      if (token.equals(t)) runOnUiThread(() -> pantalla.place(x, y, w, deg, visible));
    }
    @JavascriptInterface public void eye(String t, int n, float x, float y, float w, float deg, boolean visible) {
      if (token.equals(t)) runOnUiThread(() -> pantalla.eye(n, x, y, w, deg, visible));
    }
    @JavascriptInterface public void flat(String t) {
      if (token.equals(t)) runOnUiThread(() -> pantalla.flat());
    }
    @JavascriptInterface public void back(String t) {
      if (token.equals(t)) pantalla.back();
    }
    @JavascriptInterface public void tap(String t, float u, float v) {
      if (token.equals(t)) pantalla.tap(u, v);
    }
    @JavascriptInterface public void close(String t) {
      if (token.equals(t)) runOnUiThread(() -> pantalla.close());
    }
    @JavascriptInterface public void open(String t, String pkg) {
      Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
      if (token.equals(t) && i != null) runOnUiThread(() -> startActivity(i));
    }
  }

  @Override protected void onActivityResult(int code, int result, Intent data) {
    if (code == 2 && chooser != null) {
      chooser.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
      chooser = null;
    }
  }

  @Override public void onWindowFocusChanged(boolean f) {
    super.onWindowFocusChanged(f);
    if (f) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
  }
}
