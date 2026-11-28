package com.jasper.hop;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import javax.net.ssl.HttpsURLConnection;

/**
 * Updates from GitHub releases. Each release is tagged vN (N = versionCode) with the APK attached;
 * if N is bigger than this build, the app offers to download and install it.
 */
final class Updater {
    static final String APP = "Hop";
    static final String REPO = "JasperConway/hop";
    private static final long AUTO_EVERY = 6 * 3600 * 1000L, ASK_AGAIN = 24 * 3600 * 1000L;

    private static final class Release {
        int code;
        String name, notes, url;
        long size;
    }

    /** Quiet check on launch: at most every few hours, only speaks up if there's something new. */
    static void checkSoon(final Activity a) {
        final SharedPreferences p = a.getSharedPreferences("updater", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (!p.getBoolean("auto", true) || now - p.getLong("checked", 0) < AUTO_EVERY) return;
        p.edit().putLong("checked", now).apply();
        check(a, false);
    }

    /** "Check for updates" in settings: always answers. */
    static void checkNow(Activity a) { check(a, true); }

    static int currentCode(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode; }
        catch (Exception e) { return 0; }
    }

    static String currentName(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    private static void check(final Activity a, final boolean manual) {
        final Handler main = new Handler(Looper.getMainLooper());
        final ProgressDialog wait = manual ? ProgressDialog.show(a, null, "Checking for updates…", true, true) : null;
        new Thread(new Runnable() {
            @Override public void run() {
                Release r = null;
                String err = null;
                try { r = latest(a); } catch (Throwable t) { err = t.getMessage() == null ? t.toString() : t.getMessage(); }
                final Release rel = r;
                final String error = err;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (wait != null) try { wait.dismiss(); } catch (Exception ignored) {}
                        if (a.isFinishing()) return;
                        int mine = currentCode(a);
                        if (rel == null || rel.code <= mine || rel.url == null) {
                            if (manual) {
                                new AlertDialog.Builder(a)
                                        .setTitle(error != null ? "Couldn't check" : "You're up to date")
                                        .setMessage(error != null ? error : APP + " " + currentName(a) + " is the newest version.")
                                        .setPositiveButton("OK", null).show();
                            }
                            return;
                        }
                        SharedPreferences p = a.getSharedPreferences("updater", Context.MODE_PRIVATE);
                        long asked = p.getLong("asked" + rel.code, 0);
                        if (!manual && System.currentTimeMillis() - asked < ASK_AGAIN) return;
                        p.edit().putLong("asked" + rel.code, System.currentTimeMillis()).apply();
                        offer(a, rel);
                    }
                });
            }
        }).start();
    }

    private static void offer(final Activity a, final Release r) {
        String notes = r.notes == null ? "" : r.notes.trim();
        String size = r.size > 0 ? String.format(java.util.Locale.UK, "%.1f MB", r.size / 1048576.0) : "";
        new AlertDialog.Builder(a)
                .setTitle("Update " + APP + "?")
                .setMessage(r.name + (size.length() > 0 ? " · " + size : "") + (notes.length() > 0 ? "\n\n" + notes : "")
                        + "\n\nBest on Wi-Fi. Your saved stuff stays.")
                .setPositiveButton("Update", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { download(a, r); }
                })
                .setNegativeButton("Later", null)
                .show();
    }

    private static void download(final Activity a, final Release r) {
        final ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle("Downloading " + APP);
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                File out = null;
                String err = null;
                try {
                    out = fetchApk(a, r.url, new Progress() {
                        @Override public void at(final int pct) {
                            main.post(new Runnable() { @Override public void run() { pd.setProgress(pct); } });
                        }
                    });
                } catch (Throwable t) {
                    err = t.getMessage() == null ? t.toString() : t.getMessage();
                }
                final File file = out;
                final String error = err;
                main.post(new Runnable() {
                    @Override public void run() {
                        try { pd.dismiss(); } catch (Exception ignored) {}
                        if (file == null) {
                            Toast.makeText(a, "Download failed: " + error, Toast.LENGTH_LONG).show();
                            return;
                        }
                        install(a, file);
                    }
                });
            }
        }).start();
    }

    private static void install(Activity a, File f) {
        Uri uri = Build.VERSION.SDK_INT >= 24
                ? Uri.parse("content://" + a.getPackageName() + ".apk/update.apk")
                : Uri.fromFile(f);
        Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(i);
    }

    // ---------- network ----------

    private interface Progress { void at(int pct); }

    private static Release latest(Context c) throws Exception {
        HttpURLConnection conn = open(c, "https://api.github.com/repos/" + REPO + "/releases/latest");
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        int code = conn.getResponseCode();
        if (code == 404) throw new Exception("No releases yet.");
        if (code != 200) throw new Exception("GitHub said " + code + ".");
        JSONObject o = new JSONObject(new String(readAll(conn.getInputStream()), "UTF-8"));
        conn.disconnect();
        Release r = new Release();
        String tag = o.optString("tag_name", "v0").replaceAll("[^0-9]", "");
        r.code = tag.length() == 0 ? 0 : Integer.parseInt(tag);
        r.name = o.optString("name", APP);
        r.notes = o.optString("body", "");
        if ("null".equals(r.notes)) r.notes = "";
        JSONArray as = o.optJSONArray("assets");
        if (as != null) {
            for (int i = 0; i < as.length(); i++) {
                JSONObject x = as.getJSONObject(i);
                if (x.optString("name").endsWith(".apk")) {
                    r.url = x.optString("browser_download_url");
                    r.size = x.optLong("size");
                    break;
                }
            }
        }
        return r;
    }

    /** Downloads, following GitHub's redirect to its file host, into a file the installer can read. */
    private static File fetchApk(Context c, String url, Progress p) throws Exception {
        HttpURLConnection conn = null;
        for (int hops = 0; hops < 6; hops++) {
            conn = open(c, url);
            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                url = new URL(new URL(url), conn.getHeaderField("Location")).toString();
                conn.disconnect();
                continue;
            }
            if (code != 200) throw new Exception("Server said " + code);
            break;
        }
        File f;
        OutputStream os;
        if (Build.VERSION.SDK_INT >= 24) {
            f = new File(c.getCacheDir(), "update.apk");
            os = new FileOutputStream(f);
        } else {
            // old installers can only open file:// paths, so the file must be readable by them
            //noinspection deprecation
            os = c.openFileOutput("update.apk", Context.MODE_WORLD_READABLE);
            f = new File(c.getFilesDir(), "update.apk");
        }
        long total = conn.getContentLength(), done = 0;
        InputStream in = conn.getInputStream();
        byte[] buf = new byte[16384];
        int n, last = -1;
        try {
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                done += n;
                int pct = total > 0 ? (int) (done * 100 / total) : 0;
                if (pct != last) { last = pct; p.at(pct); }
            }
        } finally {
            os.close();
            in.close();
            conn.disconnect();
        }
        return f;
    }

    private static HttpURLConnection open(Context c, String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        if (conn instanceof HttpsURLConnection) ((HttpsURLConnection) conn).setSSLSocketFactory(Net.factory(c));
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent", APP + "-android-updater");
        return conn;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    private Updater() {}
}
