package com.kids.salati;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.File;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private MediaRecorder recorder;
    private File recTemp, recTarget;
    private MediaPlayer player;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.parseColor("#B8323F"));
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);  // the recitation plays ayah after ayah
        s.setAllowFileAccess(true);
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new Bridge(), "AndroidVoice");
        setContentView(web);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int r = tts.setLanguage(new Locale("ar"));
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
                tts.setSpeechRate(0.85f);
            }
        });

        if (state != null) web.restoreState(state);
        else web.loadUrl("file:///android_asset/index.html"
                + (ACTION_PRAYER.equals(getIntent().getAction()) ? "#salah" : ""));
        handleUpdate(getIntent());
        Prayer.schedule(this);  // keeps the next prayer alarm set
    }

    /** "Check for updates" (long-press the app icon). */
    static final String ACTION_UPDATE = "com.kids.salati.CHECK_UPDATE";

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleUpdate(intent);
    }

    /** A prayer reminder was tapped: open the prayer steps. */
    static final String ACTION_PRAYER = "com.kids.salati.OPEN_PRAYER";

    private void handleUpdate(Intent intent) {
        if (intent != null && ACTION_PRAYER.equals(intent.getAction())) {
            intent.setAction(Intent.ACTION_MAIN);
            web.evaluateJavascript("location.hash='#salah'", null);
            return;
        }
        if (intent == null || !ACTION_UPDATE.equals(intent.getAction())) return;
        intent.setAction(Intent.ACTION_MAIN);
        Updater.check(this, true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Updater.check(this, false);  // now and then: is there a newer version?
    }

    private File recFile(String key) {
        File dir = new File(getFilesDir(), "voice");
        dir.mkdirs();
        return new File(dir, key.replaceAll("[^a-z0-9-]", "") + ".m4a");
    }

    private void stopPlayer() {
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) { }
            player.release();
            player = null;
        }
    }

    class Bridge {
        @JavascriptInterface
        public void speak(String text) {
            runOnUiThread(MainActivity.this::stopPlayer);
            if (ttsReady) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "salati");
        }

        @JavascriptInterface
        public boolean available() { return ttsReady; }

        @JavascriptInterface
        public boolean has(String key) { return recFile(key).length() > 0; }

        /** Returns "ok", "perm" (asked for the microphone; try again) or "err". */
        @JavascriptInterface
        public String startRec(String key) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7));
                return "perm";
            }
            stopRecInternal(false);
            runOnUiThread(MainActivity.this::stopPlayer);
            if (tts != null) tts.stop();
            try {
                recTarget = recFile(key);
                recTemp = new File(recTarget.getPath() + ".tmp");
                recorder = android.os.Build.VERSION.SDK_INT >= 31
                        ? new MediaRecorder(MainActivity.this) : new MediaRecorder();
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                recorder.setAudioSamplingRate(44100);
                recorder.setAudioEncodingBitRate(96000);
                recorder.setOutputFile(recTemp.getPath());
                recorder.prepare();
                recorder.start();
                return "ok";
            } catch (Exception e) {
                if (recorder != null) recorder.release();
                recorder = null;
                return "err";
            }
        }

        @JavascriptInterface
        public boolean stopRec() { return stopRecInternal(true); }

        @JavascriptInterface
        public void play(String key) {
            File f = recFile(key);
            if (tts != null) tts.stop();
            runOnUiThread(() -> {
                stopPlayer();
                try {
                    player = new MediaPlayer();
                    player.setDataSource(f.getPath());
                    player.prepare();
                    player.start();
                } catch (Exception e) {
                    stopPlayer();
                }
            });
        }

        @JavascriptInterface
        public void del(String key) { recFile(key).delete(); }

        /** The installed version, shown next to the update button. */
        @JavascriptInterface
        public String version() { return Updater.myVersionName(MainActivity.this); }

        /** The "check for updates" button: same as the app-icon shortcut (check now, download, install). */
        @JavascriptInterface
        public void checkUpdate() { Updater.check(MainActivity.this, true); }

        /** The newer version's name when one is out, else "". */
        @JavascriptInterface
        public String newVersion() { return Updater.newer(MainActivity.this); }

        /** Today's prayer times and the reminder state, for the five-prayers page. */
        @JavascriptInterface
        public String prayerInfo() {
            try {
                JSONObject o = new JSONObject();
                JSONArray t = new JSONArray();
                for (double m : Prayer.today(MainActivity.this)) t.put(Double.isNaN(m) ? -1 : (int) m);
                o.put("times", t);
                o.put("on", Prayer.on(MainActivity.this));
                o.put("located", Prayer.located(MainActivity.this));
                o.put("place", Prayer.place(MainActivity.this));
                o.put("notify", getSystemService(android.app.NotificationManager.class).areNotificationsEnabled());
                return o.toString();
            } catch (JSONException e) {
                return "{}";
            }
        }

        /** Turns the reminders on (asks for notifications first) or off. */
        @JavascriptInterface
        public void prayerSet(boolean on) {
            runOnUiThread(() -> {
                if (!on) { Prayer.setOn(MainActivity.this, false); prayerChanged(); return; }
                askPrayerPermissions();
            });
        }

        /** The city picked from the list, or the phone's location; method: "uq" or "mwl". */
        @JavascriptInterface
        public void prayerCity(String name, double lat, double lng, String method) {
            Prayer.setPlace(MainActivity.this, name, lat, lng, method);
            runOnUiThread(MainActivity.this::prayerChanged);
        }

        /** "My location": asks for the approximate location, then answers with window.gotLocation(lat, lng) or gotLocation(null, why). */
        @JavascriptInterface
        public void prayerLocate() { runOnUiThread(MainActivity.this::locate); }

        /** Shows a sample reminder now. */
        @JavascriptInterface
        public void prayerTest() {
            double[] t = Prayer.today(MainActivity.this);
            int now = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) * 60
                    + java.util.Calendar.getInstance().get(java.util.Calendar.MINUTE);
            int p = 4;
            for (int i = 0; i < 5; i++) if (!Double.isNaN(t[i]) && t[i] <= now) p = i;
            Prayer.notify(MainActivity.this, p);
        }
    }

    private boolean prayerPending;

    private void askPrayerPermissions() {
        java.util.List<String> need = new java.util.ArrayList<>();
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (need.isEmpty()) { turnOn(); return; }
        prayerPending = true;
        requestPermissions(need.toArray(new String[0]), 8);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == 9) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) locate();
            else located(null, "denied");
            return;
        }
        if (code == 8 && prayerPending) {
            prayerPending = false;
            turnOn();
        }
    }

    private void turnOn() {
        Prayer.setOn(this, true);
        prayerChanged();
    }

    // ---------------------------------------------------------------- "my location" (approximate is enough for prayer times)

    private void locate() {
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, 9);
            return;
        }
        android.location.LocationManager lm = getSystemService(android.location.LocationManager.class);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28 && !lm.isLocationEnabled()) { located(null, "off"); return; }
            android.location.Location best = null;
            for (String pr : lm.getProviders(true)) {
                android.location.Location l = lm.getLastKnownLocation(pr);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best != null && System.currentTimeMillis() - best.getTime() < 6 * 3600000L) { located(best, null); return; }
            String pr = lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER)
                    ? android.location.LocationManager.NETWORK_PROVIDER : android.location.LocationManager.GPS_PROVIDER;
            final android.location.Location old = best;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(pr, null, getMainExecutor(), l -> located(l != null ? l : old, l != null || old != null ? null : "none"));
            } else {
                lm.requestSingleUpdate(pr, new android.location.LocationListener() {
                    @Override public void onLocationChanged(android.location.Location l) { located(l, null); }
                    @Override public void onStatusChanged(String p, int s, Bundle b) { }
                    @Override public void onProviderEnabled(String p) { }
                    @Override public void onProviderDisabled(String p) { }
                }, getMainLooper());
            }
        } catch (RuntimeException e) {
            located(null, "none");
        }
    }

    private void located(android.location.Location l, String why) {
        String js = l != null ? "window.gotLocation&&gotLocation(" + l.getLatitude() + "," + l.getLongitude() + ")"
                : "window.gotLocation&&gotLocation(null,'" + why + "')";
        web.evaluateJavascript(js, null);
    }

    /** Tells the page to redraw the prayer times. */
    private void prayerChanged() {
        web.evaluateJavascript("window.prayerChanged&&prayerChanged()", null);
    }

    private synchronized boolean stopRecInternal(boolean keep) {
        if (recorder == null) return false;
        boolean ok = true;
        try { recorder.stop(); } catch (Exception e) { ok = false; }
        recorder.release();
        recorder = null;
        if (ok && keep) {
            recTarget.delete();
            ok = recTemp.renameTo(recTarget);
        } else {
            recTemp.delete();
        }
        return ok && keep;
    }

    @Override
    protected void onPause() {
        stopRecInternal(true);
        stopPlayer();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (tts != null) tts.shutdown();
        stopPlayer();
        super.onDestroy();
    }
}
