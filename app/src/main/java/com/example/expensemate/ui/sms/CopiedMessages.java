package com.example.expensemate.ui.sms;

import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.example.expensemate.domain.CaptureService;
import com.example.expensemate.util.ScanTriage;

import java.util.function.Consumer;

/**
 * Notices a bank message the person has just copied, so Home can offer to add it. Each copy is
 * looked at once: Android tells the person whenever an app reads the clipboard, so it is read only
 * when something new was copied since the last look.
 */
public final class CopiedMessages {
    private static final String PREFS = "copied_messages";
    private static final String KEY_ON = "on";
    private static final String KEY_LAST_SEEN = "last_seen";

    private CopiedMessages() {
    }

    public static boolean isOn(Context context) {
        return prefs(context).getBoolean(KEY_ON, true);
    }

    public static void setOn(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply();
    }

    /**
     * The copied text, if it was copied since the last look and reads like a payment, or null.
     * Call it only while the app's window has focus: Android hides the clipboard otherwise.
     */
    @Nullable
    public static String takeNew(Context context) {
        if (!isOn(context)) {
            return null;
        }
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            return null;
        }
        // The description is free to look at; only the text makes Android show its notice
        ClipDescription description = clipboard.getPrimaryClipDescription();
        if (description == null || !(description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                || description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML))) {
            return null;
        }
        long copiedAt = description.getTimestamp();
        SharedPreferences prefs = prefs(context);
        if (copiedAt <= prefs.getLong(KEY_LAST_SEEN, 0)) {
            return null;
        }
        prefs.edit().putLong(KEY_LAST_SEEN, copiedAt).apply();
        String text = MessagePaste.clipboardText(context);
        return text != null && ScanTriage.looksLikeTransaction(text) ? text : null;
    }

    /**
     * Hands a newly copied bank message to {@code onNew}, on the main thread, unless it is already
     * saved: most copied messages were captured when they arrived.
     */
    public static void check(Context context, CaptureService capture, Consumer<String> onNew) {
        String text = takeNew(context);
        if (text == null) {
            return;
        }
        MessagePaste.READER.execute(() -> {
            if (capture.findRecorded(text) == null) {
                MAIN.post(() -> onNew.accept(text));
            }
        });
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
