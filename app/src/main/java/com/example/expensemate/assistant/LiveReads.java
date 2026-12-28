package com.example.expensemate.assistant;

import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Takes one value from the live queries the screens watch. */
final class LiveReads {
    private static final long TIMEOUT_SECONDS = 10;

    private LiveReads() {
    }

    /** Blocks until the first value arrives. Not for the main thread, which delivers it. */
    static <T> T first(LiveData<T> source) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("Waiting on the main thread would block the value from arriving");
        }
        CompletableFuture<T> value = new CompletableFuture<>();
        Observer<T> observer = value::complete;
        Handler main = new Handler(Looper.getMainLooper());
        main.post(() -> source.observeForever(observer));
        try {
            return value.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            main.post(() -> source.removeObserver(observer));
        }
    }
}
