package com.kids.salati;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** A prayer alarm rang, or the phone restarted / its clock or time zone changed: set the next alarm again. */
public class PrayerReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (Prayer.ALARM.equals(intent.getAction())) Prayer.rang(c, intent);
        else Prayer.schedule(c);
    }
}
