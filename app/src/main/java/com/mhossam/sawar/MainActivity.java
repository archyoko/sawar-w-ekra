package com.mhossam.sawar;

import android.Manifest;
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
    if (b != null) web.restoreState(b); else web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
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
