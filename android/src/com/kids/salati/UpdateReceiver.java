package com.kids.salati;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The installer's answer for an update (STATUS), and Android's notice that the app was just updated. */
public class UpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) { Updater.updated(c); Prayer.schedule(c); }
        else if (Updater.STATUS.equals(action)) Updater.status(c, intent);
    }
}
