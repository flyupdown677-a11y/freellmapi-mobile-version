package com.freellmapi.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;

import java.net.HttpURLConnection;
import java.net.URL;

public class MainActivity extends Activity {
    private static final String TARGET_URL = "http://127.0.0.1:3001";
    private WebView webView;
    private View loadingView;
    private TextView statusText;
    private Handler handler;
    private boolean isServerReady = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webview);
        loadingView = findViewById(R.id.loading_view);
        statusText = findViewById(R.id.status_text);
        handler = new Handler(Looper.getMainLooper());

        setupWebView();
        startServerService();
        pollServerUntilReady();
    }

    private void startServerService() {
        Intent serviceIntent = new Intent(this, NodeService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }

        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                loadingView.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
            }
        });
    }

    private void pollServerUntilReady() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                int attempts = 0;
                while (!isServerReady && attempts < 60) {
                    attempts++;
                    try {
                        URL url = new URL(TARGET_URL);
                        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                        conn.setConnectTimeout(1000);
                        conn.setReadTimeout(1000);
                        conn.setRequestMethod("GET");
                        int code = conn.getResponseCode();
                        conn.disconnect();

                        if (code == 200 || code == 401) {
                            isServerReady = true;
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    webView.loadUrl(TARGET_URL);
                                }
                            });
                            return;
                        }
                    } catch (Exception ignored) {}

                    final int currentAttempt = attempts;
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (statusText != null) {
                                statusText.setText("Starting FreeLLMAPI Server (" + currentAttempt + "s)...");
                            }
                        }
                    });

                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ignored) {}
                }
            }
        }).start();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
