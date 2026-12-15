package com.mhossam.sawar;

import android.Manifest;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.util.Base64;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import android.app.AlertDialog;
import android.os.Build;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.widget.Toast;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;
import java.io.File;

public class MainActivity extends Activity {
  private WebView web;
  private ValueCallback<Uri[]> pending;
  private Uri photoUri;
  private static final int PICK = 1, CAM_PERM = 2;
  private static final String RELEASES = "https://api.github.com/repos/archyoko/sawar-w-ekra/releases/latest";
  private File pendingApk;
  private boolean checking;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
        .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this)).build();
    web = new WebView(this);
    setContentView(web);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setAllowFileAccess(false);
    web.setWebViewClient(new WebViewClient() {
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        return loader.shouldInterceptRequest(r.getUrl());
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (pending != null) pending.onReceiveValue(null);
        pending = cb;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
          requestPermissions(new String[]{Manifest.permission.CAMERA}, CAM_PERM);
        } else openChooser();
        return true;
      }
    });
    web.addJavascriptInterface(new Bridge(), "SawarApp");
    if (b != null) web.restoreState(b); else web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    if (b == null) checkUpdate(false);
  }

  // ---------- التحديث من جوه التطبيق ----------
  class Bridge {
    @JavascriptInterface public String version() { return versionName(); }
    // قراية ML Kit (إنجليزي، على الموبايل من غير نت) وبيرجع السطور بأماكنها للصفحة
    @JavascriptInterface public void mlkit(final int id, final String b64) {
      new Thread(() -> {
        try {
          byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
          Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
          if (bmp == null) { sendMl(id, null); return; }
          TextRecognizer rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
          rec.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener(t -> {
              try {
                JSONArray arr = new JSONArray();
                for (Text.TextBlock b : t.getTextBlocks()) for (Text.Line l : b.getLines()) {
                  Rect r = l.getBoundingBox(); if (r == null) continue;
                  JSONObject o = new JSONObject();
                  o.put("t", l.getText()); o.put("x0", r.left); o.put("y0", r.top); o.put("x1", r.right); o.put("y1", r.bottom);
                  Float c = null; try { c = l.getConfidence(); } catch (Throwable ignore) {}
                  o.put("c", c == null ? 90 : Math.round(c * 100));
                  arr.put(o);
                }
                sendMl(id, arr.toString());
              } catch (Exception e) { sendMl(id, null); }
              rec.close();
            })
            .addOnFailureListener(e -> { sendMl(id, null); rec.close(); });
        } catch (Throwable e) { sendMl(id, null); }
      }).start();
    }
    @JavascriptInterface public void checkUpdate() { runOnUiThread(() -> MainActivity.this.checkUpdate(true)); }
  }

  private void sendMl(int id, String json) {
    runOnUiThread(() -> web.evaluateJavascript("window.__mlkitDone&&window.__mlkitDone(" + id + "," + (json == null ? "null" : json) + ")", null));
  }

  private int versionCode() {
    try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
  }
  private String versionName() {
    try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
  }
  private void toast(String t) { runOnUiThread(() -> Toast.makeText(this, t, Toast.LENGTH_LONG).show()); }

  private void checkUpdate(boolean manual) {
    if (checking) return;
    checking = true;
    if (manual) toast("بيدوّر على تحديث…");
    new Thread(() -> {
      try {
        HttpURLConnection c = (HttpURLConnection) new URL(RELEASES).openConnection();
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "SawarWEkra");
        c.setConnectTimeout(10000); c.setReadTimeout(15000);
        if (c.getResponseCode() != 200) throw new Exception("GitHub رد بـ " + c.getResponseCode());
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) buf.write(b, 0, n); }
        JSONObject rel = new JSONObject(buf.toString("UTF-8"));
        String tag = rel.optString("tag_name", "");
        int latest = Integer.parseInt(tag.replaceAll(".*\\.", "").replaceAll("[^0-9]", ""));
        String apkUrl = null; long size = 0;
        JSONArray assets = rel.optJSONArray("assets");
        for (int i = 0; assets != null && i < assets.length(); i++) {
          JSONObject a = assets.getJSONObject(i);
          if (a.optString("name").endsWith(".apk")) { apkUrl = a.optString("browser_download_url"); size = a.optLong("size"); break; }
        }
        final String url = apkUrl; final long total = size;
        if (latest > versionCode() && url != null) {
          runOnUiThread(() -> new AlertDialog.Builder(this)
              .setTitle("في نسخة جديدة")
              .setMessage("نسخة 1." + latest + " نزلت (انت على " + versionName() + "). تنزّلها دلوقتي؟ حجمها حوالي " + (total / 1048576) + " ميجا.")
              .setPositiveButton("نزّل", (d, w) -> download(url, total))
              .setNegativeButton("بعدين", null).show());
        } else if (manual) toast("عندك آخر نسخة (" + versionName() + ")");
      } catch (Exception e) {
        if (manual) toast("ماعرفتش أدوّر على تحديث. اتأكد إن النت شغال.");
      } finally { checking = false; }
    }).start();
  }

  private void download(String url, long total) {
    final AlertDialog dlg = new AlertDialog.Builder(this).setTitle("بينزّل التحديث").setMessage("0%").setCancelable(false).show();
    new Thread(() -> {
      try {
        File dir = new File(getCacheDir(), "updates"); dir.mkdirs();
        File out = new File(dir, "SawarWEkra.apk");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "SawarWEkra");
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
        long len = c.getContentLengthLong() > 0 ? c.getContentLengthLong() : total, got = 0; int last = -1;
        try (InputStream in = c.getInputStream(); OutputStream os = new FileOutputStream(out)) {
          byte[] b = new byte[65536]; int n;
          while ((n = in.read(b)) > 0) {
            os.write(b, 0, n); got += n;
            int pct = len > 0 ? (int) (got * 100 / len) : 0;
            if (pct != last) { last = pct; final int p = pct; runOnUiThread(() -> dlg.setMessage(p + "%")); }
          }
        }
        if (len > 0 && got < len) throw new Exception("التحميل مكملش");
        runOnUiThread(() -> { dlg.dismiss(); install(out); });
      } catch (Exception e) {
        runOnUiThread(() -> { dlg.dismiss(); toast("التحميل وقف. جرّب تاني."); });
      }
    }).start();
  }

  private void install(File apk) {
    if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
      pendingApk = apk;
      toast("فعّل \"السماح من المصدر ده\" وارجع للتطبيق، والتسطيب هيكمل لوحده");
      startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
      return;
    }
    pendingApk = null;
    Uri u = FileProvider.getUriForFile(this, getPackageName() + ".files", apk);
    Intent i = new Intent(Intent.ACTION_VIEW);
    i.setDataAndType(u, "application/vnd.android.package-archive");
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
    startActivity(i);
  }

  @Override protected void onResume() {
    super.onResume();
    if (pendingApk != null && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) install(pendingApk);
  }

  private void openChooser() {
    Intent gallery = new Intent(Intent.ACTION_GET_CONTENT);
    gallery.addCategory(Intent.CATEGORY_OPENABLE);
    gallery.setType("image/*");
    Intent chooser = Intent.createChooser(gallery, "صوّر أو اختار صورة");
    try {
      if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
        File dir = new File(getCacheDir(), "shots"); dir.mkdirs();
        File f = new File(dir, "shot_" + System.currentTimeMillis() + ".jpg");
        photoUri = FileProvider.getUriForFile(this, getPackageName() + ".files", f);
        Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        cam.putExtra(MediaStore.EXTRA_OUTPUT, photoUri);
        cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
      }
    } catch (Exception e) { photoUri = null; }
    startActivityForResult(chooser, PICK);
  }

  @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
    if (code == CAM_PERM) openChooser();
  }

  @Override protected void onActivityResult(int code, int result, Intent data) {
    if (code != PICK || pending == null) { super.onActivityResult(code, result, data); return; }
    Uri[] out = null;
    if (result == RESULT_OK) {
      if (data != null && data.getData() != null) out = new Uri[]{data.getData()};
      else if (photoUri != null) out = new Uri[]{photoUri};
    }
    pending.onReceiveValue(out);
    pending = null;
  }

  @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }
  @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
}
