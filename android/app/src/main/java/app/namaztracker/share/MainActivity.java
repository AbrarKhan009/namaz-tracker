package app.namaztracker.share;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain WebView shell with self-updating content.
 *
 * Content is loaded with loadDataWithBaseURL on the https://localhost origin
 * (the same origin the earlier Capacitor build used), so data saved in
 * localStorage survives both content updates and APK updates.
 *
 * On every open, and when the app returns to the foreground (at most every
 * 5 minutes), docs/version.json on GitHub Pages is checked:
 *  - newer APK      -> dialog with "Download update" / "Later"
 *  - newer content  -> download, validate (size, SHA-256, version marker),
 *                      then dialog with "Update now" / "Later"
 * Every time the app is opened or brought back to the screen, a known update
 * is shown again right away (no network needed); "Later" only hides it until then.
 */
public class MainActivity extends AppCompatActivity {
    static final String BASE_URL = "https://localhost/";
    static final String SITE = "https://abrarkhan009.github.io/namaz-tracker/";
    static final String VERSION_URL = SITE + "version.json";
    static final long CHECK_INTERVAL_MS = 5 * 60 * 1000L;
    static final int MAX_CONTENT_BYTES = 3 * 1024 * 1024;
    static final Pattern VERSION_META = Pattern.compile("<meta\\s+name=\"content-version\"\\s+content=\"(\\d+)\"");

    WebView web;
    SharedPreferences prefs;
    final Handler ui = new Handler(Looper.getMainLooper());
    long lastCheck = 0;
    volatile boolean checking = false;
    int currentContent = 0;
    String dismissedKey = null;   // what "Later" hid in this session
    AlertDialog dialog;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("updates", MODE_PRIVATE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0E4A47);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.setBackgroundColor(0xFF0E4A47);
        web.setWebViewClient(new Client());
        web.addJavascriptInterface(new Bridge(), "NativeApp");
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets b = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(b.left, b.top, b.right, b.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        loadContent();
    }

    @Override
    protected void onResume() {
        super.onResume();
        dismissedKey = null;          // every open counts as a new open
        showKnownUpdate();            // show a known update immediately
        maybeCheck(false);            // refresh from the network (max every 5 min)
    }

    /** Shows an update we already know about, without going online. */
    void showKnownUpdate() {
        if (dialog != null && dialog.isShowing()) return;
        int apkCode = prefs.getInt("knownApkCode", 0);
        String apkUrl = prefs.getString("knownApkUrl", "");
        if (apkCode > apkVersionCode() && apkUrl.startsWith(SITE)) {
            showApkDialog("apk:" + apkCode, prefs.getString("knownApkName", ""),
                    prefs.getString("knownNotes", ""), apkUrl);
            return;
        }
        int pv = prefs.getInt("pendingVer", 0);
        if (pv > currentContent && valid(readFile(new File(contentDir(), "pending.html")), pv)) {
            showContentDialog("content:" + pv, pv, prefs.getString("knownNotes", ""));
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    // ---------- content ----------

    File contentDir() {
        File d = new File(getFilesDir(), "content");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static int versionOf(String html) {
        if (html == null) return -1;
        Matcher m = VERSION_META.matcher(html);
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }

    static boolean valid(String html, int expectedVersion) {
        return html != null
                && html.length() > 2000
                && html.contains("</html>")
                && html.contains("id=\"view\"")
                && versionOf(html) == expectedVersion;
    }

    String bundledHtml() {
        try (InputStream in = getAssets().open("public/index.html")) {
            return new String(readAll(in, MAX_CONTENT_BYTES), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "<html><body>App content missing.</body></html>";
        }
    }

    void loadContent() {
        String bundled = bundledHtml();
        int bundledVer = versionOf(bundled);
        int activeVer = prefs.getInt("activeVer", 0);
        String html = bundled;
        int ver = bundledVer;
        if (activeVer > bundledVer) {
            String saved = readFile(new File(contentDir(), "active.html"));
            if (valid(saved, activeVer)) {
                html = saved;
                ver = activeVer;
            }
        }
        currentContent = ver;
        web.loadDataWithBaseURL(BASE_URL, html, "text/html", "utf-8", null);
    }

    // ---------- update check ----------

    int apkVersionCode() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? (int) p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    String apkVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    void maybeCheck(boolean manual) {
        long now = System.currentTimeMillis();
        if (checking) return;
        if (!manual && now - lastCheck < CHECK_INTERVAL_MS) return;
        lastCheck = now;
        checking = true;
        new Thread(() -> {
            String result;
            try {
                result = check(manual);
            } catch (Exception e) {
                result = manual ? "Could not check for updates. Are you online?" : null;
            }
            checking = false;
            final String msg = result;
            if (msg != null) ui.post(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
        }).start();
    }

    /** Returns a toast message for manual checks, or null. */
    String check(boolean manual) throws Exception {
        JSONObject j = new JSONObject(new String(
                download(VERSION_URL + "?t=" + System.currentTimeMillis(), 64 * 1024), StandardCharsets.UTF_8));
        String notes = j.optString("notes", "");

        int apkCode = j.optInt("apkVersionCode", 0);
        String apkUrl = j.optString("apkUrl", "");
        if (apkCode > apkVersionCode() && apkUrl.startsWith(SITE)) {
            prefs.edit().putInt("knownApkCode", apkCode).putString("knownApkUrl", apkUrl)
                    .putString("knownApkName", j.optString("apkVersionName", ""))
                    .putString("knownNotes", notes).apply();
            String key = "apk:" + apkCode;
            if (manual || !key.equals(dismissedKey)) {
                String name = j.optString("apkVersionName", "");
                ui.post(() -> showApkDialog(key, name, notes, apkUrl));
            }
            return null;
        }

        int cv = j.optInt("contentVersion", 0);
        int minApk = j.optInt("minApkVersionCode", 0);
        String url = j.optString("contentUrl", "");
        String sha = j.optString("contentSha256", "").toLowerCase();
        if (cv > currentContent && apkVersionCode() >= minApk && url.startsWith(SITE) && sha.length() == 64) {
            File pending = new File(contentDir(), "pending.html");
            boolean have = prefs.getInt("pendingVer", 0) == cv && valid(readFile(pending), cv);
            if (!have) {
                byte[] data = download(url + "?v=" + cv, MAX_CONTENT_BYTES);
                if (!sha.equals(sha256(data))) throw new IOException("checksum mismatch");
                String html = new String(data, StandardCharsets.UTF_8);
                if (!valid(html, cv)) throw new IOException("invalid content");
                File tmp = new File(contentDir(), "pending.tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) { out.write(data); }
                if (!tmp.renameTo(pending)) throw new IOException("rename failed");
                prefs.edit().putInt("pendingVer", cv).apply();
            }
            prefs.edit().putString("knownNotes", notes).apply();
            String key = "content:" + cv;
            if (manual || !key.equals(dismissedKey)) ui.post(() -> showContentDialog(key, cv, notes));
            return null;
        }
        return manual ? "You have the latest version." : null;
    }

    boolean sameDialogShowing(String key) {
        return dialog != null && dialog.isShowing() && key.equals(dialogKey);
    }

    String dialogKey = null;

    void showApkDialog(String key, String name, String notes, String apkUrl) {
        if (isFinishing() || sameDialogShowing(key)) return;
        dialogKey = key;
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        String msg = "A new version of Namaz Tracker" + (name.isEmpty() ? "" : " (" + name + ")")
                + " is available. Please download and install it. Your saved data stays."
                + (notes.isEmpty() ? "" : "\n\nWhat's new: " + notes);
        dialog = new AlertDialog.Builder(this)
                .setTitle("Update available, please update")
                .setMessage(msg)
                .setCancelable(false)
                .setPositiveButton("Download update", (d, w) ->
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl))))
                .setNegativeButton("Later", (d, w) -> dismissedKey = key)
                .show();
    }

    void showContentDialog(String key, int cv, String notes) {
        if (isFinishing() || sameDialogShowing(key)) return;
        dialogKey = key;
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        String msg = "A new update for Namaz Tracker is ready. Tap \"Update now\" to restart the app with it. Your saved data stays."
                + (notes.isEmpty() ? "" : "\n\nWhat's new: " + notes);
        dialog = new AlertDialog.Builder(this)
                .setTitle("Update available, please update")
                .setMessage(msg)
                .setCancelable(false)
                .setPositiveButton("Update now", (d, w) -> applyContent(cv))
                .setNegativeButton("Later", (d, w) -> dismissedKey = key)
                .show();
    }

    void applyContent(int cv) {
        File pending = new File(contentDir(), "pending.html");
        File active = new File(contentDir(), "active.html");
        if (!valid(readFile(pending), cv)) {
            Toast.makeText(this, "Update failed, will try again later.", Toast.LENGTH_SHORT).show();
            return;
        }
        active.delete();
        if (!pending.renameTo(active)) {
            Toast.makeText(this, "Update failed, will try again later.", Toast.LENGTH_SHORT).show();
            return;
        }
        prefs.edit().putInt("activeVer", cv).remove("pendingVer").apply();
        loadContent();
        Toast.makeText(this, "Updated", Toast.LENGTH_SHORT).show();
    }

    // ---------- JS bridge ----------

    class Bridge {
        @JavascriptInterface
        public String info() {
            return "App " + apkVersionName() + " · content " + currentContent;
        }

        @JavascriptInterface
        public void checkForUpdates() {
            ui.post(() -> maybeCheck(true));
        }
    }

    // ---------- WebView client ----------

    class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (!"localhost".equals(u.getHost())) return null;
            String p = u.getPath();
            if (p != null && p.startsWith("/fonts/") && !p.contains("..")) {
                try {
                    InputStream in = getAssets().open("public" + p);
                    Map<String, String> h = new HashMap<>();
                    h.put("Access-Control-Allow-Origin", "*");
                    return new WebResourceResponse("font/woff2", null, 200, "OK", h, in);
                } catch (IOException ignored) { }
            }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                    new HashMap<>(), new ByteArrayInputStream(new byte[0]));
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if ("localhost".equals(u.getHost())) return false;
            try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
            return true;
        }
    }

    // ---------- helpers ----------

    static byte[] download(String url, int max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        c.setRequestProperty("Cache-Control", "no-cache");
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) { return readAll(in, max); }
        } finally {
            c.disconnect();
        }
    }

    static byte[] readAll(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > max) throw new IOException("too large");
        }
        return out.toByteArray();
    }

    static String readFile(File f) {
        if (!f.exists()) return null;
        try (InputStream in = new java.io.FileInputStream(f)) {
            return new String(readAll(in, MAX_CONTENT_BYTES), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    static String sha256(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
