package com.example.expensemate.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Date;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CrashLogTest {
    @Test
    public void aCrashLeavesAReportUntilItIsRead() {
        Context context = ApplicationProvider.getApplicationContext();
        CrashLog.clear(context);
        Thread.UncaughtExceptionHandler original = Thread.getDefaultUncaughtExceptionHandler();
        Throwable[] passedOn = new Throwable[1];
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> passedOn[0] = error);
        try {
            CrashLog.install(context);
            IllegalStateException crash = new IllegalStateException("boom");
            Thread.getDefaultUncaughtExceptionHandler().uncaughtException(Thread.currentThread(), crash);

            assertEquals("Android's own handling still runs", crash, passedOn[0]);
            String report = CrashLog.pending(context);
            assertTrue(report, report.contains("IllegalStateException: boom"));
            CrashLog.clear(context);
            assertNull(CrashLog.pending(context));
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original);
        }
    }

    @Test
    public void theReportSaysWhenInUtc() {
        String report = CrashLog.report("main", new RuntimeException("x"), new Date(0));
        assertTrue(report, report.contains("Time 1970-01-01 00:00:00 UTC"));
        assertTrue(report.contains("Thread main"));
    }
}
