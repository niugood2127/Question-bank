package com.cikutong.wordquiz;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {
    private static final int FILE_CHOOSER_REQUEST_CODE = 1001;
    private static final int UNKNOWN_SOURCES_REQUEST_CODE = 1002;
    private static final String ASSET_HOST = "appassets.local";
    private static final String ENTRY_URL = "https://" + ASSET_HOST + "/index.html";
    private static final String MIRROR_PREFIX = "https://ghfast.top/";

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private long lastBackPressTime = 0L;

    private final AtomicBoolean isDownloading = new AtomicBoolean(false);
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private File pendingInstallFile = null;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(Color.parseColor("#F3F4F6"));

        webView = new WebView(this);
        webView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        webView.setOverScrollMode(WebView.OVER_SCROLL_NEVER);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setDefaultTextEncodingName("UTF-8");

        webView.addJavascriptInterface(new UpdaterBridge(), "CikutongUpdater");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && ASSET_HOST.equals(uri.getHost())) {
                    String path = uri.getPath();
                    if (path == null || path.equals("/") || path.isEmpty()) {
                        path = "index.html";
                    } else if (path.startsWith("/")) {
                        path = path.substring(1);
                    }
                    try {
                        InputStream is = getAssets().open(path);
                        String mime = "application/octet-stream";
                        String encoding = null;
                        if (path.endsWith(".html")) {
                            mime = "text/html";
                            encoding = "UTF-8";
                        } else if (path.endsWith(".js")) {
                            mime = "application/javascript";
                            encoding = "UTF-8";
                        } else if (path.endsWith(".css")) {
                            mime = "text/css";
                            encoding = "UTF-8";
                        } else if (path.endsWith(".png")) {
                            mime = "image/png";
                        } else if (path.endsWith(".svg")) {
                            mime = "image/svg+xml";
                            encoding = "UTF-8";
                        }
                        Map<String, String> headers = new HashMap<>();
                        headers.put("Access-Control-Allow-Origin", "*");
                        return new WebResourceResponse(mime, encoding, 200, "OK", headers, is);
                    } catch (IOException e) {
                        return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", null, null);
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                    WebView webView,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;

                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");

                try {
                    startActivityForResult(
                            Intent.createChooser(intent, "选择 Word (.docx)、PDF (.pdf) 或文本 (.txt) 题库"),
                            FILE_CHOOSER_REQUEST_CODE);
                    return true;
                } catch (Exception e) {
                    MainActivity.this.filePathCallback = null;
                    Toast.makeText(MainActivity.this, "无法打开文件选择器", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }
        });

        root.addView(webView);
        setContentView(root);

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(ENTRY_URL);
        }
    }

    private void callJsCallback(final String fnName, final String jsonArg) {
        runOnUiThread(() -> {
            if (webView == null) return;
            String quoted = JSONObject.quote(jsonArg);
            webView.evaluateJavascript(
                    "if(typeof window." + fnName + "==='function'){window." + fnName + "(" + quoted + ");}",
                    null);
        });
    }

    private HttpURLConnection openConnectionWithRedirects(String urlStr, String acceptHeader, int connectTimeoutMs, int readTimeoutMs) throws IOException {
        String currentUrl = urlStr;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(currentUrl).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(connectTimeoutMs);
            conn.setReadTimeout(readTimeoutMs);
            conn.setRequestProperty("User-Agent", "Cikutong-Android-Updater/1.0");
            if (acceptHeader != null) {
                conn.setRequestProperty("Accept", acceptHeader);
            }
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("Redirect without Location header");
                }
                currentUrl = new URL(new URL(currentUrl), location).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    private void triggerApkInstall(File apkFile) {
        if (apkFile == null || !apkFile.exists()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!getPackageManager().canRequestPackageInstalls()) {
                pendingInstallFile = apkFile;
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, "请先允许「词库通」安装应用，返回后将自动继续更新", Toast.LENGTH_LONG).show();
                    try {
                        Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName()));
                        startActivityForResult(permIntent, UNKNOWN_SOURCES_REQUEST_CODE);
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this, "请在系统设置中允许词库通安装未知应用", Toast.LENGTH_LONG).show();
                    }
                });
                return;
            }
        }
        pendingInstallFile = null;
        runOnUiThread(() -> {
            try {
                Uri apkUri = Uri.parse("content://" + ApkFileProvider.AUTHORITY + "/updates/" + apkFile.getName());
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(apkUri, "application/vnd.android.package-archive");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (Exception e) {
                Toast.makeText(MainActivity.this, "调起安装器失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private class UpdaterBridge {
        @JavascriptInterface
        public String getAppVersion() {
            JSONObject obj = new JSONObject();
            try {
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                obj.put("versionName", pi.versionName != null ? pi.versionName : "3.14.0");
                long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? pi.getLongVersionCode()
                        : pi.versionCode;
                obj.put("versionCode", code);
            } catch (Exception e) {
                try {
                    obj.put("versionName", "3.14.0");
                    obj.put("versionCode", 36);
                } catch (Exception ignored) {
                }
            }
            return obj.toString();
        }

        @JavascriptInterface
        public void checkUpdate(final String repoSlug, final boolean silent) {
            new Thread(() -> {
                JSONObject res = new JSONObject();
                try {
                    res.put("silent", silent);
                    String slug = repoSlug == null ? "" : repoSlug.trim();
                    if (!slug.matches("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")) {
                        res.put("ok", false);
                        res.put("error", "仓库格式不正确，请填写「用户名/仓库名」");
                        callJsCallback("__onUpdateCheckResult", res.toString());
                        return;
                    }

                    String apiUrl = "https://api.github.com/repos/" + slug + "/releases/latest";
                    HttpURLConnection conn = openConnectionWithRedirects(apiUrl, "application/vnd.github+json", 10000, 12000);
                    int code = conn.getResponseCode();
                    InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
                    StringBuilder sb = new StringBuilder();
                    if (is != null) {
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = br.readLine()) != null) {
                                sb.append(line).append('\n');
                            }
                        }
                    }
                    conn.disconnect();

                    if (code == 404) {
                        res.put("ok", false);
                        res.put("error", "该仓库目前还没有发布正式 Release，请先去 GitHub Releases 发布一个版本");
                        callJsCallback("__onUpdateCheckResult", res.toString());
                        return;
                    }
                    if (code < 200 || code >= 300) {
                        res.put("ok", false);
                        res.put("error", "GitHub 接口返回异常（HTTP " + code + "）");
                        callJsCallback("__onUpdateCheckResult", res.toString());
                        return;
                    }

                    JSONObject rel = new JSONObject(sb.toString());
                    String tagName = rel.optString("tag_name", "");
                    String relName = rel.optString("name", tagName);
                    String body = rel.optString("body", "");
                    String htmlUrl = rel.optString("html_url", "");
                    String publishedAt = rel.optString("published_at", "");

                    String apkUrl = "";
                    String apkName = "";
                    long apkSize = 0L;
                    JSONArray assets = rel.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String aName = a.optString("name", "");
                            if (aName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                                apkUrl = a.optString("browser_download_url", "");
                                apkName = aName;
                                apkSize = a.optLong("size", 0L);
                                break;
                            }
                        }
                    }

                    res.put("ok", true);
                    res.put("tagName", tagName);
                    res.put("releaseName", relName);
                    res.put("body", body);
                    res.put("htmlUrl", htmlUrl);
                    res.put("publishedAt", publishedAt);
                    res.put("apkUrl", apkUrl);
                    res.put("apkName", apkName);
                    res.put("apkSize", apkSize);
                } catch (Exception e) {
                    try {
                        res.put("ok", false);
                        res.put("error", "检查更新失败：" + (e.getMessage() != null ? e.getMessage() : "网络不可用"));
                    } catch (Exception ignored) {
                    }
                }
                callJsCallback("__onUpdateCheckResult", res.toString());
            }).start();
        }

        @JavascriptInterface
        public void downloadAndInstall(final String apkUrl, final String fileName, final boolean useMirror) {
            if (!isDownloading.compareAndSet(false, true)) {
                return;
            }
            cancelRequested.set(false);
            new Thread(() -> {
                File partFile = null;
                try {
                    if (apkUrl == null || (!apkUrl.startsWith("https://") && !apkUrl.startsWith("http://"))) {
                        throw new IOException("无效的 APK 下载地址");
                    }
                    File updatesDir = new File(getCacheDir(), "updates");
                    if (!updatesDir.exists()) {
                        updatesDir.mkdirs();
                    }
                    File[] oldFiles = updatesDir.listFiles();
                    if (oldFiles != null) {
                        for (File f : oldFiles) {
                            if (f.isFile()) f.delete();
                        }
                    }

                    String safeName = (fileName == null || fileName.trim().isEmpty()) ? "cikutong_update.apk" : fileName.trim();
                    safeName = safeName.replaceAll("[^A-Za-z0-9._-]", "_");
                    if (!safeName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                        safeName = safeName + ".apk";
                    }

                    File finalFile = new File(updatesDir, safeName);
                    partFile = new File(updatesDir, safeName + ".part");

                    String primaryUrl = (useMirror && apkUrl.startsWith("https://github.com/"))
                            ? (MIRROR_PREFIX + apkUrl)
                            : apkUrl;

                    HttpURLConnection conn = null;
                    try {
                        conn = openConnectionWithRedirects(primaryUrl, null, 12000, 30000);
                        int code = conn.getResponseCode();
                        if (code < 200 || code >= 300) {
                            conn.disconnect();
                            conn = null;
                            if (!primaryUrl.equals(apkUrl)) {
                                conn = openConnectionWithRedirects(apkUrl, null, 15000, 30000);
                                code = conn.getResponseCode();
                            }
                            if (conn == null || code < 200 || code >= 300) {
                                throw new IOException("下载服务器返回 HTTP " + code);
                            }
                        }
                    } catch (IOException firstErr) {
                        if (!primaryUrl.equals(apkUrl)) {
                            conn = openConnectionWithRedirects(apkUrl, null, 15000, 30000);
                            int code = conn.getResponseCode();
                            if (code < 200 || code >= 300) {
                                conn.disconnect();
                                throw new IOException("下载服务器返回 HTTP " + code);
                            }
                        } else {
                            throw firstErr;
                        }
                    }

                    long totalBytes = conn.getContentLengthLong();
                    long downloaded = 0L;
                    long lastEmit = 0L;

                    try (InputStream in = new BufferedInputStream(conn.getInputStream());
                         FileOutputStream out = new FileOutputStream(partFile)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            if (cancelRequested.get()) {
                                throw new IOException("CANCELLED");
                            }
                            out.write(buf, 0, n);
                            downloaded += n;
                            long now = System.currentTimeMillis();
                            if (now - lastEmit >= 120L) {
                                lastEmit = now;
                                int pct = (totalBytes > 0) ? (int) Math.min(99, (downloaded * 100L) / totalBytes) : -1;
                                JSONObject prog = new JSONObject();
                                prog.put("state", "downloading");
                                prog.put("percent", pct);
                                prog.put("downloaded", downloaded);
                                prog.put("total", totalBytes);
                                callJsCallback("__onUpdateDownloadState", prog.toString());
                            }
                        }
                        out.flush();
                    } finally {
                        conn.disconnect();
                    }

                    if (!partFile.renameTo(finalFile)) {
                        throw new IOException("保存安装包失败");
                    }

                    JSONObject done = new JSONObject();
                    done.put("state", "ready");
                    done.put("percent", 100);
                    done.put("downloaded", finalFile.length());
                    done.put("total", finalFile.length());
                    callJsCallback("__onUpdateDownloadState", done.toString());

                    triggerApkInstall(finalFile);
                } catch (Exception e) {
                    if (partFile != null && partFile.exists()) {
                        partFile.delete();
                    }
                    JSONObject err = new JSONObject();
                    try {
                        if ("CANCELLED".equals(e.getMessage())) {
                            err.put("state", "cancelled");
                            err.put("error", "已取消下载");
                        } else {
                            err.put("state", "error");
                            err.put("error", "下载失败：" + (e.getMessage() != null ? e.getMessage() : "网络中断"));
                        }
                    } catch (Exception ignored) {
                    }
                    callJsCallback("__onUpdateDownloadState", err.toString());
                } finally {
                    isDownloading.set(false);
                }
            }).start();
        }

        @JavascriptInterface
        public void cancelDownload() {
            cancelRequested.set(true);
        }

        @JavascriptInterface
        public void openExternalUrl(final String url) {
            if (url == null || (!url.startsWith("https://") && !url.startsWith("http://"))) {
                return;
            }
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    startActivity(intent);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "无法打开浏览器链接", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST_CODE) {
            if (filePathCallback != null) {
                Uri[] results = null;
                if (resultCode == Activity.RESULT_OK && data != null) {
                    Uri uri = data.getData();
                    if (uri != null) {
                        results = new Uri[]{uri};
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            }
        } else if (requestCode == UNKNOWN_SOURCES_REQUEST_CODE) {
            if (pendingInstallFile != null && pendingInstallFile.exists()) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || getPackageManager().canRequestPackageInstalls()) {
                    triggerApkInstall(pendingInstallFile);
                } else {
                    Toast.makeText(this, "未授予安装权限，可再次点击立即更新", Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            String js = "(function(){"
                    + "var cm=document.getElementById('changelogModal');"
                    + "if(cm && cm.classList.contains('open')){ closeChangelogModal(); return 'handled'; }"
                    + "var modals=['confirmModal','renameModal','sheetModal','examConfigModal'];"
                    + "for(var i=0;i<modals.length;i++){"
                    + "  var el=document.getElementById(modals[i]);"
                    + "  if(el && el.classList.contains('open')){ closeModal(modals[i]); return 'handled'; }"
                    + "}"
                    + "var q=document.getElementById('quizOverlay');"
                    + "if(q && q.classList.contains('open')){ closeQuizOverlay(); return 'handled'; }"
                    + "if(typeof state!=='undefined' && state.currentTab==='wrong' && state.notebookBankId){ exitNotebookBank(); return 'handled'; }"
                    + "if(typeof state!=='undefined' && state.currentTab!=='home'){ switchTab('home'); return 'handled'; }"
                    + "return 'exit';"
                    + "})();";
            webView.evaluateJavascript(js, value -> {
                if (value != null && value.contains("handled")) {
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lastBackPressTime < 2000L) {
                    finish();
                } else {
                    lastBackPressTime = now;
                    Toast.makeText(MainActivity.this, "再按一次退出词库通", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        cancelRequested.set(true);
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}
