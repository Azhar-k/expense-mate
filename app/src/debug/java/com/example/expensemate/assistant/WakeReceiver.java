package com.example.expensemate.assistant;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Does what a push does, for an emulator or before Firebase is set up. */
public class WakeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        RequestWorker.start(context);
    }
}
