package com.shabeer.ledgerline;

import android.content.Context;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.webkit.WebViewAssetLoader;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends AppCompatActivity {

    private WebView web;
    private WebViewAssetLoader loader;

    // The page is served from a secure origin, so localStorage and crypto.subtle work.
    private static final String START_URL = "https://appassets.androidplatform.net/assets/index.html";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        WebView.setWebContentsDebuggingEnabled(true);

        // Show page errors on screen so a blank page can be diagnosed without a computer.
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    toast("JS error: " + m.message());
                }
                return true;
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    toast("Page failed: " + error.getDescription());
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                toast("Page loaded");
                // Route window.print() and blob downloads through the native bridge.
                view.evaluateJavascript(
                    "(function(){" +
                    "window.print=function(){AndroidBridge.print()};" +
                    "var orig=HTMLAnchorElement.prototype.click;" +
                    "HTMLAnchorElement.prototype.click=function(){" +
                    "  if(this.hasAttribute('download')&&this.href.indexOf('blob:')===0){" +
                    "    var name=this.getAttribute('download');" +
                    "    fetch(this.href).then(function(r){return r.text()})" +
                    "      .then(function(t){AndroidBridge.saveText(name,t)});" +
                    "    return;" +
                    "  }" +
                    "  return orig.call(this);" +
                    "};" +
                    "})();", null);
            }
        });

        web.loadUrl(START_URL);
    }

    @Override
    public void onBackPressed() {
        // Ask the page first: it closes an open dialog or returns to Home.
        // It answers "false" only when nothing is left to go back to.
        web.evaluateJavascript("(window.appBack && window.appBack()) ? 'true' : 'false'", value -> {
            if (!"\"true\"".equals(value) && !"true".equals(value)) {
                finish();
            }
        });
    }

    private void toast(final String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    private class Bridge {

        @JavascriptInterface
        public void print() {
            runOnUiThread(() -> {
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                pm.print("PrimeLedger", web.createPrintDocumentAdapter("PrimeLedger"),
                        new PrintAttributes.Builder()
                                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                                .build());
            });
        }

        @JavascriptInterface
        public void saveText(String name, String text) {
            try {
                byte[] data = text.getBytes("UTF-8");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    values.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        out.write(data);
                    }
                } else {
                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    dir.mkdirs();
                    try (FileOutputStream out = new FileOutputStream(new File(dir, name))) {
                        out.write(data);
                    }
                }
                toast("Saved to Downloads: " + name);
            } catch (Exception e) {
                toast("Could not save the backup: " + e.getMessage());
            }
        }
    }
}
