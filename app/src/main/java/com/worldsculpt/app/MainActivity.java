package com.worldsculpt.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;

public class MainActivity extends Activity {
    private static final int REQ_OPEN = 4101;
    private static final int REQ_SAVE = 4102;
    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private File pendingExport;
    private String pendingName = "WorldSculpt-export.bin";
    private String pendingMime = "application/octet-stream";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout frame = new FrameLayout(this);
        web = new WebView(this);
        frame.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(frame);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true); // IndexedDB/local project persistence
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        web.addJavascriptInterface(new AndroidBridge(), "AndroidWorldSculpt");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("worldsculpt.local".equals(u.getHost()) && "https".equals(u.getScheme())) {
                    String path = u.getPath();
                    if ("/".equals(path) || "/index.html".equals(path)) {
                        try {
                            InputStream in = getAssets().open("index.html");
                            return new WebResourceResponse("text/html", "UTF-8", in);
                        } catch (IOException ignored) { }
                    }
                    return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", null, null);
                }
                // No network resources are required or permitted by this app.
                return new WebResourceResponse("text/plain", "UTF-8", 403, "Offline", null, null);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !"worldsculpt.local".equals(request.getUrl().getHost());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try { startActivityForResult(intent, REQ_OPEN); }
                catch (Exception e) { fileCallback = null; callback.onReceiveValue(null); return false; }
                return true;
            }
        });
        web.loadUrl("https://worldsculpt.local/index.html");
    }

    private class AndroidBridge {
        @JavascriptInterface public synchronized void beginSave(String name, String mime) {
            try {
                if (pendingExport != null) pendingExport.delete();
                pendingName = (name == null || name.trim().isEmpty()) ? "WorldSculpt-export" : name;
                pendingMime = (mime == null || mime.trim().isEmpty()) ? "application/octet-stream" : mime;
                pendingExport = File.createTempFile("ws-export-", ".tmp", getCacheDir());
                new FileOutputStream(pendingExport, false).close();
            } catch (IOException e) { pendingExport = null; }
        }
        @JavascriptInterface public synchronized void writeSaveChunk(String base64) {
            if (pendingExport == null || base64 == null) return;
            try (FileOutputStream out = new FileOutputStream(pendingExport, true)) {
                out.write(Base64.decode(base64, Base64.DEFAULT));
            } catch (IOException e) { cancelSave(); }
        }
        @JavascriptInterface public void finishSave() {
            runOnUiThread(() -> {
                if (pendingExport == null) { Toast.makeText(MainActivity.this, "Export preparation failed", Toast.LENGTH_LONG).show(); return; }
                String name = pendingName;
                if (!name.contains(".")) {
                    if ("application/octet-stream".equals(pendingMime)) name += ".mcworld";
                    else if (pendingMime.contains("png")) name += ".png";
                }
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType(pendingMime);
                intent.putExtra(Intent.EXTRA_TITLE, name);
                startActivityForResult(intent, REQ_SAVE);
            });
        }
        @JavascriptInterface public synchronized void cancelSave() {
            if (pendingExport != null) pendingExport.delete();
            pendingExport = null;
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN) {
            if (fileCallback != null) {
                Uri[] result = null;
                if (resultCode == RESULT_OK && data != null) {
                    if (data.getClipData() != null) {
                        int n = data.getClipData().getItemCount(); result = new Uri[n];
                        for (int i=0;i<n;i++) result[i] = data.getClipData().getItemAt(i).getUri();
                    } else if (data.getData() != null) result = new Uri[]{data.getData()};
                }
                fileCallback.onReceiveValue(result); fileCallback = null;
            }
        } else if (requestCode == REQ_SAVE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null && pendingExport != null) {
                try (InputStream in = new java.io.FileInputStream(pendingExport); OutputStream out = getContentResolver().openOutputStream(data.getData(), "w")) {
                    if (out == null) throw new IOException("Could not open destination");
                    byte[] buf = new byte[64*1024]; int n;
                    while ((n=in.read(buf))>0) out.write(buf,0,n);
                    out.flush();
                    Toast.makeText(this, "WorldSculpt export saved", Toast.LENGTH_LONG).show();
                } catch (IOException e) { Toast.makeText(this, "Could not save export: "+e.getMessage(), Toast.LENGTH_LONG).show(); }
            }
            if (pendingExport != null) pendingExport.delete(); pendingExport = null;
        }
    }

    @Override public void onBackPressed() {
        // Keep Android back from navigating away from the editor unexpectedly.
        if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
    @Override protected void onDestroy() { if (web != null) web.destroy(); super.onDestroy(); }
}
