package com.example.expensemate;

import android.app.Application;

import com.example.expensemate.util.CrashLog;

/** Starts before any screen, receiver or background job, so a crash in any of them is recorded. */
public class ExpenseMateApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
    }
}
