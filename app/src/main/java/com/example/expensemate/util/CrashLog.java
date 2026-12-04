package com.example.expensemate.util;

import android.content.Context;
import android.os.Build;

import androidx.annotation.Nullable;

import com.example.expensemate.BuildConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Keeps a report of the last crash on the phone, for the user to share if they choose. Nothing is sent
 * anywhere on its own: there is no crash service, which keeps the promise that data leaves the phone only
 * for the user's own backup. The report holds the app and Android versions, the phone model and the stack
 * trace; no transactions or messages.
 */
public final class CrashLog {
    private static final String FILE = "last_crash.txt";

    private CrashLog() {
    }

    /** Call once when the process starts. Android's own handling, and Play's crash reports, still run after. */
    public static void install(Context context) {
        File file = file(context);
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                write(file, report(thread.getName(), error, new Date()));
            } catch (Throwable ignored) {
                // Never let the report get in the way of the crash itself
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            }
        });
    }

    /** The report left by the last crash, or null if the app has not crashed since it was last read. */
    @Nullable
    public static String pending(Context context) {
        File file = file(context);
        if (!file.exists()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    public static void clear(Context context) {
        File file = file(context);
        if (file.exists() && !file.delete()) {
            file.deleteOnExit();
        }
    }

    static String report(String threadName, Throwable error, Date when) {
        SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ROOT);
        time.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringWriter trace = new StringWriter();
        error.printStackTrace(new PrintWriter(trace));
        return "Expense Mate " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\n"
                + "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "Device " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Time " + time.format(when) + "\n"
                + "Thread " + threadName + "\n\n"
                + trace;
    }

    private static void write(File file, String text) throws IOException {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static File file(Context context) {
        return new File(context.getFilesDir(), FILE);
    }
}
