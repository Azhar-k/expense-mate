package com.example.expensemate.service;

import android.content.Context;

import com.example.expensemate.data.TransactionKeys;

/**
 * Reads bank alert emails from the Gmail app's notifications. Off until the person turns it on,
 * since it reads more than the messaging apps the notification access was first asked for.
 */
public final class EmailAlerts {
    public static final String GMAIL_PACKAGE = "com.google.android.gm";

    private static final String PREFS = "email_alerts";
    private static final String KEY_ON = "on";

    private EmailAlerts() {
    }

    public static boolean isOn(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false);
    }

    public static void setOn(Context context, boolean on) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply();
    }

    /**
     * The text to read from a Gmail notification: the subject, then the start of the email. Null when
     * there is nothing to read.
     */
    public static String body(CharSequence subject, CharSequence preview) {
        String first = subject == null ? "" : subject.toString().trim();
        String rest = preview == null ? "" : preview.toString().trim();
        if (rest.startsWith(first)) {
            first = ""; // The expanded text already starts with the subject
        }
        String body = (first + "\n" + rest).trim();
        return body.isEmpty() ? null : body;
    }

    /**
     * True when the email reads like a bank's alert rather than an offer: it shows a masked account
     * or card number, or a payment reference. Offers often name an amount too, and the catch-all
     * patterns would otherwise take one for a payment.
     */
    public static boolean looksLikeAlert(String body) {
        return !TransactionKeys.maskedNumbers(body).isEmpty() || TransactionKeys.referenceKey(body) != null;
    }
}
