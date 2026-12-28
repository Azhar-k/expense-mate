package com.example.expensemate.assistant;

import android.content.Context;
import android.content.SharedPreferences;

/** Whether Claude has access, and how this phone signs in to the relay. */
final class LinkState {
    private static final String ON = "on";
    private static final String URL = "url";
    private static final String CREDENTIAL = "credential";
    private static final String NEW_PUSH_TOKEN = "new_push_token";

    private final SharedPreferences prefs;

    LinkState(Context context) {
        prefs = context.getSharedPreferences("assistant_link", Context.MODE_PRIVATE);
    }

    boolean isOn() {
        return prefs.getBoolean(ON, false) && credential() != null;
    }

    void turnOff() {
        prefs.edit().putBoolean(ON, false).commit();
    }

    void turnOn() {
        prefs.edit().putBoolean(ON, true).apply();
    }

    void registered(String url, String credential) {
        prefs.edit().putString(URL, url).putString(CREDENTIAL, credential).apply();
    }

    String url() {
        return prefs.getString(URL, null);
    }

    String credential() {
        return prefs.getString(CREDENTIAL, null);
    }

    /** A push token the relay does not have yet, or null. */
    String newPushToken() {
        return prefs.getString(NEW_PUSH_TOKEN, null);
    }

    void setNewPushToken(String token) {
        prefs.edit().putString(NEW_PUSH_TOKEN, token).apply();
    }

    void forget() {
        prefs.edit().clear().apply();
    }
}
