package com.kids.salati;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import java.util.Calendar;
import java.util.TimeZone;

/**
 * Prayer times for the city picked from a list or the phone's location: Umm al-Qura in Saudi Arabia
 * (Fajr 18.5°, Isha 90 min after Maghrib, 120 in Ramadan), Muslim World League elsewhere, e.g. Lebanon
 * (Fajr 18°, Isha 17°); Asr: shadow = 1. One alarm at a time for the next prayer: when it rings, a notification
 * is shown and the alarm after it is set. The same formulas are in index.html for the web page.
 */
final class Prayer {
    static final String TAG = "salati.prayer";
    static final String ALARM = "com.kids.salati.PRAYER";
    static final String[] NAMES = {"الفجر", "الظهر", "العصر", "المغرب", "العشاء"};
    static final String[] RAKAAT = {"ركعتين", "أربع ركعات", "أربع ركعات", "ثلاث ركعات", "أربع ركعات"};
    /** Used until the phone tells us where it is. */
    static final double DEF_LAT = 24.7136, DEF_LNG = 46.6753;
    static final String DEF_PLACE = "الرياض";

    private Prayer() { }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("prayer", Context.MODE_PRIVATE); }

    static boolean on(Context c) { return prefs(c).getBoolean("on", false); }

    static boolean located(Context c) { return prefs(c).contains("lat"); }

    static double lat(Context c) { return Double.longBitsToDouble(prefs(c).getLong("lat", Double.doubleToLongBits(DEF_LAT))); }

    static double lng(Context c) { return Double.longBitsToDouble(prefs(c).getLong("lng", Double.doubleToLongBits(DEF_LNG))); }

    /** The city's name as picked on the five-prayers page ("" when unknown). */
    static String place(Context c) { return prefs(c).getString("place", located(c) ? "" : DEF_PLACE); }

    /** "uq" (Umm al-Qura) or "mwl" (Muslim World League). */
    static String method(Context c) { return prefs(c).getString("method", "uq"); }

    /** The city picked from the list on the five-prayers page, or the phone's location; sets the next alarm again. */
    static void setPlace(Context c, String name, double lat, double lng, String method) {
        prefs(c).edit().putLong("lat", Double.doubleToLongBits(lat)).putLong("lng", Double.doubleToLongBits(lng))
                .putString("place", name).putString("method", "mwl".equals(method) ? "mwl" : "uq").apply();
        schedule(c);
    }

    static void setOn(Context c, boolean on) {
        prefs(c).edit().putBoolean("on", on).apply();
        schedule(c);
    }

    // ---------------------------------------------------------------- the times

    /** Minutes after local midnight for fajr, sunrise, dhuhr, asr, maghrib, isha on that day (NaN where there is none). */
    static double[] minutes(Calendar day, double lat, double lng, boolean mwl) {
        int y = day.get(Calendar.YEAR), m = day.get(Calendar.MONTH) + 1, d = day.get(Calendar.DAY_OF_MONTH);
        Calendar noon = (Calendar) day.clone();
        noon.set(Calendar.HOUR_OF_DAY, 12);
        noon.set(Calendar.MINUTE, 0);
        double tz = TimeZone.getDefault().getOffset(noon.getTimeInMillis()) / 3600000.0;
        double[] h = hours(y, m, d, lat, lng, tz, !mwl && ramadan(noon), mwl);
        double[] out = new double[h.length];
        for (int i = 0; i < h.length; i++) out[i] = Double.isNaN(h[i]) ? Double.NaN : Math.round(h[i] * 60);
        return out;
    }

    static double[] hours(int y, int m, int d, double lat, double lng, double tz, boolean ramadan, boolean mwl) {
        double jd = julian(y, m, d) - lng / (15 * 24);
        double[] t = {5, 6, 12, 13, 18, 19.5};
        for (int k = 0; k < 2; k++) {
            t = new double[]{
                    sunAngle(jd, lat, mwl ? 18 : 18.5, t[0] / 24, true),
                    sunAngle(jd, lat, 0.833, t[1] / 24, true),
                    midDay(jd, t[2] / 24),
                    asr(jd, lat, t[3] / 24),
                    sunAngle(jd, lat, 0.833, t[4] / 24, false),
                    sunAngle(jd, lat, 17, t[5] / 24, false)};
        }
        double adj = tz - lng / 15;
        double maghrib = t[4] + adj;
        return new double[]{t[0] + adj, t[1] + adj, t[2] + adj, t[3] + adj, maghrib,
                mwl ? t[5] + adj : maghrib + (ramadan ? 2.0 : 1.5)};
    }

    private static double julian(int y, int m, int d) {
        if (m <= 2) { y--; m += 12; }
        double a = Math.floor(y / 100.0), b = 2 - a + Math.floor(a / 4);
        return Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + d + b - 1524.5;
    }

    /** {declination, equation of time} */
    private static double[] sun(double jd) {
        double n = jd - 2451545.0;
        double g = fix(357.529 + 0.98560028 * n, 360), q = fix(280.459 + 0.98564736 * n, 360);
        double l = fix(q + 1.915 * sin(g) + 0.020 * sin(2 * g), 360);
        double e = 23.439 - 0.00000036 * n;
        double ra = fix(Math.toDegrees(Math.atan2(cos(e) * sin(l), cos(l))) / 15, 24);
        return new double[]{Math.toDegrees(Math.asin(sin(e) * sin(l))), q / 15 - ra};
    }

    private static double midDay(double jd, double t) { return fix(12 - sun(jd + t)[1], 24); }

    private static double sunAngle(double jd, double lat, double angle, double t, boolean before) {
        double decl = sun(jd + t)[0], noon = midDay(jd, t);
        double v = Math.toDegrees(Math.acos((-sin(angle) - sin(decl) * sin(lat)) / (cos(decl) * cos(lat)))) / 15;
        return noon + (before ? -v : v);
    }

    private static double asr(double jd, double lat, double t) {
        double decl = sun(jd + t)[0];
        double angle = -Math.toDegrees(Math.atan(1 / (1 + Math.tan(Math.toRadians(Math.abs(lat - decl))))));
        return sunAngle(jd, lat, angle, t, false);
    }

    private static double sin(double x) { return Math.sin(Math.toRadians(x)); }
    private static double cos(double x) { return Math.cos(Math.toRadians(x)); }
    private static double fix(double a, double b) { a = a - b * Math.floor(a / b); return a < 0 ? a + b : a; }

    static boolean ramadan(Calendar c) {
        try {
            android.icu.util.IslamicCalendar ic = new android.icu.util.IslamicCalendar();
            ic.setCalculationType(android.icu.util.IslamicCalendar.CalculationType.ISLAMIC_UMALQURA);
            ic.setTimeInMillis(c.getTimeInMillis());
            return ic.get(android.icu.util.Calendar.MONTH) == android.icu.util.IslamicCalendar.RAMADAN;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Today's five prayers as minutes after midnight (sunrise left out). */
    static double[] today(Context c) {
        double[] m = minutes(Calendar.getInstance(), lat(c), lng(c), "mwl".equals(method(c)));
        return new double[]{m[0], m[2], m[3], m[4], m[5]};
    }

    // ---------------------------------------------------------------- the alarm

    private static PendingIntent alarm(Context c, int prayer) {
        Intent i = new Intent(c, PrayerReceiver.class).setAction(ALARM).putExtra("p", prayer);
        return PendingIntent.getBroadcast(c, 10, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Sets the alarm for the next prayer, or clears it when the reminders are off. */
    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (!on(c)) {
            am.cancel(alarm(c, 0));
            return;
        }
        long now = System.currentTimeMillis();
        for (int day = 0; day < 3; day++) {
            Calendar cal = Calendar.getInstance();
            cal.add(Calendar.DAY_OF_MONTH, day);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            double[] m = minutes(cal, lat(c), lng(c), "mwl".equals(method(c)));
            double[] five = {m[0], m[2], m[3], m[4], m[5]};
            for (int p = 0; p < 5; p++) {
                if (Double.isNaN(five[p])) continue;
                Calendar at = (Calendar) cal.clone();
                at.add(Calendar.MINUTE, (int) five[p]);
                long t = at.getTimeInMillis();
                if (t <= now + 1000) continue;
                PendingIntent pi = alarm(c, p);
                try {
                    if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
                    else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
                } catch (SecurityException e) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
                }
                prefs(c).edit().putLong("next", t).putInt("nextP", p).apply();
                Log.i(TAG, "next: " + NAMES[p] + " at " + at.getTime());
                return;
            }
        }
    }

    /** The alarm rang: show the reminder (unless it rang very late, e.g. the phone was off), then set the next one. */
    static void rang(Context c, Intent intent) {
        int p = intent.getIntExtra("p", -1);
        long due = prefs(c).getLong("next", 0);
        if (on(c) && p >= 0 && p < 5 && Math.abs(System.currentTimeMillis() - due) < 30 * 60000) notify(c, p);
        schedule(c);
    }

    static void notify(Context c, int p) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            NotificationChannel ch = new NotificationChannel("prayer", "أوقات الصلاة", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("تنبيه عند دخول وقت كل صلاة");
            nm.createNotificationChannel(ch);
            Intent open = new Intent(c, MainActivity.class).setAction(MainActivity.ACTION_PRAYER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(c, 20, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(c, "prayer")
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setColor(0xFFB8323F)
                    .setContentTitle("حان الآن وقت صلاة " + NAMES[p])
                    .setContentText("هيا نتوضأ ونصلي " + RAKAAT[p] + " ★")
                    .setCategory(Notification.CATEGORY_REMINDER)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(100, n);
        } catch (RuntimeException e) {
            Log.w(TAG, "notification", e);
        }
    }
}
