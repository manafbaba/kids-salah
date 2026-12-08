package com.kids.salati;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Keeps the app up to date from the address in assets/update-url.txt (written by build.ps1): a latest.json
 * ({"versionCode":3,"versionName":"1.2","url":"salati.apk"}, url relative to latest.json) next to the APK.
 * A newer APK is downloaded in the background and installed when the app is closed, or straight away from
 * "التحقق من التحديثات" on the app icon. Android refuses a file that is another app or signed with another key.
 * From Android 12, once the app has updated itself one time, later updates install with no question; before that
 * Android asks to tap "Update" (a notification when allowed, else the next time the app is opened).
 */
final class Updater {
    static final String STATUS = "com.kids.salati.UPDATE_STATUS";
    private static final String TAG = "SalatiUpdate";
    private static final long CHECK_EVERY_MS = 6 * 60 * 60 * 1000L;    // ask at most every 6 hours
    private static final long INSTALL_RETRY_MS = 30 * 60 * 1000L;      // offer a downloaded update at most every 30 minutes
    private static final int NOTE_UPDATE = 1;
    static volatile boolean visible;
    private static volatile boolean busy;
    private static volatile Intent waitingConfirm;

    private Updater() { }

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("update", Context.MODE_PRIVATE);
    }

    private static File file(Context c) {
        return new File(c.getCacheDir(), "update.apk");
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

    /** manual: asked from the app icon: check now, install now, say what happened. Otherwise quietly, now and then. */
    static void check(Context context, boolean manual) {
        Context c = context.getApplicationContext();
        if (busy) {
            if (manual) toast(c, "جارٍ تنزيل التحديث…");
            return;
        }
        long now = System.currentTimeMillis();
        boolean installDue = manual || (!visible && file(c).exists() && now - p(c).getLong("tried", 0) > INSTALL_RETRY_MS);
        boolean checkDue = manual || now - p(c).getLong("checked", 0) > CHECK_EVERY_MS;
        if (!installDue && !checkDue) return;
        busy = true;
        new Thread(() -> {
            try {
                run(c, manual, installDue, checkDue);
            } catch (Exception e) {
                Log.w(TAG, "update failed", e);
                if (manual) toast(c, "تعذر التحقق من التحديثات. تحقق من الاتصال بالإنترنت.");
            } finally {
                busy = false;
            }
        }, "update").start();
    }

    private static void run(Context c, boolean manual, boolean installDue, boolean checkDue) throws Exception {
        File apk = file(c);
        long ready = newerIn(c, apk); // downloaded earlier, not installed yet
        if (checkDue) {
            String latest = address(c);
            if (latest.isEmpty()) {
                if (manual) toast(c, "هذه النسخة لا تعرف مكان التحديثات.");
                return;
            }
            JSONObject o = new JSONObject(get(latest));
            p(c).edit().putLong("checked", System.currentTimeMillis()).apply();
            long version = o.optLong("versionCode");
            if (version <= myVersion(c)) {
                if (apk.exists()) apk.delete();
                if (manual) toast(c, "لديك أحدث إصدار (" + myVersionName(c) + ")");
                return;
            }
            if (ready != version) {
                if (manual) toast(c, "جارٍ تنزيل الإصدار " + o.optString("versionName") + "…");
                download(new URL(new URL(latest), o.optString("url", "salati.apk")).toString(), apk);
                ready = newerIn(c, apk);
                if (ready == 0) throw new IOException("the downloaded file is not a newer Salati app");
            }
        }
        if (ready == 0 || !installDue) return;
        p(c).edit().putLong("tried", System.currentTimeMillis()).apply();
        install(c, apk);
    }

    /** The version code of this app in the file when it is newer than the installed one, else 0. */
    private static long newerIn(Context c, File apk) {
        if (!apk.exists()) return 0;
        PackageInfo info = c.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
        if (info == null || !c.getPackageName().equals(info.packageName) || code(info) <= myVersion(c)) {
            apk.delete();
            return 0;
        }
        return code(info);
    }

    private static void install(Context c, File apk) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = installer.createSession(params);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("salati.apk", 0, apk.length())) {
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                s.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(c, 1, new Intent(c, UpdateReceiver.class).setAction(STATUS), flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            try {
                installer.abandonSession(id);
            } catch (RuntimeException ignored) {
                // already handed over
            }
            throw e;
        }
    }

    /** Android's answer: "ask the person" (the first self-update, or before Android 12), or how it ended. */
    static void status(Context c, Intent i) {
        int s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (s == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @SuppressWarnings("deprecation")
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (ask == null) return;
            ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (visible) {
                try {
                    c.startActivity(ask);
                    return;
                } catch (RuntimeException ignored) {
                    // fall back to the notification
                }
            }
            waitingConfirm = ask;
            PendingIntent open = PendingIntent.getActivity(c, 2, ask, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            note(c, "تحديث صلاتي الأولى جاهز", "اضغط لتثبيت الإصدار الجديد", open);
        } else if (s != PackageInstaller.STATUS_SUCCESS) {
            Log.w(TAG, "install failed: " + s + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            if (visible) toast(c, "لم يُثبَّت التحديث");
        }
    }

    /** The app is open again: show Android's "Update?" screen that was waiting, if any. */
    static void showWaiting(Context c) {
        Intent ask = waitingConfirm;
        waitingConfirm = null;
        if (ask == null) return;
        c.getSystemService(NotificationManager.class).cancel(NOTE_UPDATE);
        try {
            c.startActivity(ask);
        } catch (RuntimeException e) {
            Log.w(TAG, "could not show the update screen", e);
        }
    }

    /** Shown once after the app was updated (when notifications are allowed). */
    static void updated(Context c) {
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

    private static void download(String url, File to) throws IOException {
        File part = new File(to.getPath() + ".part");
        HttpURLConnection h = open(url);
        h.setReadTimeout(60_000);
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            long size = h.getContentLengthLong(), got = 0;
            try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[64 * 1024];
                for (int n; (n = in.read(buf)) > 0; got += n) out.write(buf, 0, n);
            }
            if (size > 0 && got != size) throw new IOException("incomplete download");
        } finally {
            h.disconnect();
        }
        if (!part.renameTo(to)) throw new IOException("could not save the update");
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
