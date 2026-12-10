package com.kids.salati;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Tells when a newer version is out, from the address in assets/update-url.txt (written by build.ps1): a latest.json
 * ({"versionCode":5,"versionName":"1.4","url":"salati.apk"}, url relative to latest.json) next to the APK.
 * The app does not install it itself: an app that can install apps, records sound and starts after a restart is blocked
 * by Google Play Protect as harmful. So it shows a notification (now and then) or, from the update button, opens the
 * APK's address in the browser; the person opens the downloaded file and Android installs it, after Play Protect's check.
 */
final class Updater {
    private static final String TAG = "SalatiUpdate";
    private static final long CHECK_EVERY_MS = 6 * 60 * 60 * 1000L;    // ask at most every 6 hours
    private static final int NOTE_UPDATE = 1;
    private static volatile boolean busy;

    private Updater() { }

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("update", Context.MODE_PRIVATE);
    }

    static long myVersion(Context c) {
        try {
            PackageInfo i = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return code(i);
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    static String myVersionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    private static long code(PackageInfo i) {
        return Build.VERSION.SDK_INT >= 28 ? i.getLongVersionCode() : i.versionCode;
    }

    /** The latest.json address built into the app, or "" when the app was built without one. */
    private static String address(Context c) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("update-url.txt"), StandardCharsets.UTF_8))) {
            String s = r.readLine();
            return s == null ? "" : s.trim();
        } catch (IOException e) {
            return "";
        }
    }

    /** The newer version's name when one was found and is not installed yet, else "". */
    static String newer(Context c) {
        return p(c).getLong("code", 0) > myVersion(c) ? p(c).getString("name", "") : "";
    }

    /** manual: the update button: check now, and open the download when there is a newer version. Otherwise quietly, now and then. */
    static void check(Context context, boolean manual) {
        Context c = context.getApplicationContext();
        if (busy || (!manual && System.currentTimeMillis() - p(c).getLong("checked", 0) < CHECK_EVERY_MS)) return;
        busy = true;
        new Thread(() -> {
            try {
                run(c, manual);
            } catch (Exception e) {
                Log.w(TAG, "update check failed", e);
                if (manual) toast(c, "تعذر التحقق من التحديثات. تحقق من الاتصال بالإنترنت.");
            } finally {
                busy = false;
            }
        }, "update").start();
    }

    private static void run(Context c, boolean manual) throws Exception {
        String latest = address(c);
        if (latest.isEmpty()) {
            if (manual) toast(c, "هذه النسخة لا تعرف مكان التحديثات.");
            return;
        }
        JSONObject o = new JSONObject(get(latest));
        long version = o.optLong("versionCode");
        String name = o.optString("versionName"), url = new URL(new URL(latest), o.optString("url", "salati.apk")).toString();
        p(c).edit().putLong("checked", System.currentTimeMillis()).putLong("code", version).putString("name", name)
                .putString("url", url).apply();
        if (version <= myVersion(c)) {
            if (manual) toast(c, "لديك أحدث إصدار (" + myVersionName(c) + ")");
            return;
        }
        if (manual) {
            download(c);
        } else if (p(c).getLong("noted", 0) != version) {
            p(c).edit().putLong("noted", version).apply();
            PendingIntent open = PendingIntent.getActivity(c, 3, browse(url), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            note(c, "يوجد إصدار جديد من صلاتي الأولى (" + name + ")", "اضغط لتنزيله، ثم افتح الملف لتثبيته", open);
        }
    }

    /** Opens the newer APK's address in the browser, which downloads it. */
    static void download(Context c) {
        String url = p(c).getString("url", "");
        if (url.isEmpty()) return;
        try {
            c.startActivity(browse(url));
            toast(c, "جارٍ تنزيل الإصدار " + p(c).getString("name", "") + "… افتح الملف بعد تنزيله لتثبيته.");
        } catch (RuntimeException e) {
            Log.w(TAG, "no browser", e);
            toast(c, "لم نجد متصفحًا لتنزيل التحديث.");
        }
    }

    private static Intent browse(String url) {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** Shown once after the app was updated (when notifications are allowed). */
    static void updated(Context c) {
        c.getSystemService(NotificationManager.class).cancel(NOTE_UPDATE);
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        note(c, "تم تحديث صلاتي الأولى إلى الإصدار " + myVersionName(c), null, open);
    }

    private static void note(Context c, String title, String text, PendingIntent open) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("update", "تحديثات التطبيق", NotificationManager.IMPORTANCE_DEFAULT));
            Notification.Builder b = new Notification.Builder(c, "update").setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setColor(0xFFB8323F).setContentTitle(title).setContentIntent(open).setAutoCancel(true);
            if (text != null) b.setContentText(text);
            nm.notify(NOTE_UPDATE, b.build());
        } catch (RuntimeException e) {
            Log.w(TAG, "notification", e);
        }
    }

    private static String get(String url) throws IOException {
        HttpURLConnection h = open(url);
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(h.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = r.readLine()) != null; ) sb.append(line);
            }
            return sb.toString();
        } finally {
            h.disconnect();
        }
    }

    /** Follows redirects (GitHub's "latest release" links redirect to the file). */
    private static HttpURLConnection open(String url) throws IOException {
        for (int hops = 0; ; hops++) {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(15_000);
            h.setReadTimeout(30_000);
            h.setUseCaches(false);
            h.setInstanceFollowRedirects(false);
            int code = h.getResponseCode();
            if (code / 100 != 3 || hops >= 5) return h;
            String next = h.getHeaderField("Location");
            h.disconnect();
            if (next == null) throw new IOException("redirect without an address");
            URL to = new URL(new URL(url), next);
            if (!"https".equals(to.getProtocol())) throw new IOException("update address must be https");
            url = to.toString();
        }
    }

    static void toast(Context c, String text) {
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(c, text, Toast.LENGTH_LONG).show());
    }
}
