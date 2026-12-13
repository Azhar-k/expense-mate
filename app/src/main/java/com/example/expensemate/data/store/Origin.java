package com.example.expensemate.data.store;

/** What started a change, kept with each audit log entry. */
public enum Origin {
    /** Someone using the app: a form, a swipe, a setting. */
    USER,
    /** Read from a bank message, notification or email. */
    CAPTURE,
    /** Replaced by a backup. */
    RESTORE,
    /** The app on its own, such as filling in what a new install needs. */
    SYSTEM
}
