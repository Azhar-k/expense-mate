package com.example.expensemate.ui.settings;

import android.app.ActivityManager;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.fragment.app.FragmentActivity;

import com.example.expensemate.R;
import com.example.expensemate.data.Account;
import com.example.expensemate.data.AppDatabase;
import com.example.expensemate.data.Fund;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.ui.common.AppLock;
import com.example.expensemate.util.CsvExport;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Taking your data out of the app, and removing all of it from the phone. */
final class DataRights {
    private static final String TAG = "DataRights";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private DataRights() {
    }

    /** Writes every transaction to the file picked; {@code done} gets a message to show, on the main thread. */
    static void exportCsv(Context context, Uri target, Consumer<String> done) {
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        EXECUTOR.execute(() -> {
            String message;
            try {
                AppDatabase database = AppDatabase.getDatabase(app);
                List<Transaction> transactions = database.transactionDao().getAllTransactionsSyncOrderByDateAsc();
                Map<Long, String> accounts = new HashMap<>();
                for (Account account : database.accountDao().getAllAccountsSync()) {
                    accounts.put(account.getId(), account.getName());
                }
                Map<Long, String> funds = new HashMap<>();
                for (Fund fund : database.fundDao().getAllFundsSync()) {
                    funds.put(fund.getId(), fund.getName());
                }
                byte[] csv = CsvExport.build(transactions, accounts, funds).getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = app.getContentResolver().openOutputStream(target, "wt")) {
                    if (out == null) {
                        throw new java.io.IOException("No stream for the picked file");
                    }
                    out.write(csv);
                }
                message = app.getString(R.string.export_done, transactions.size());
            } catch (Exception e) {
                Log.w(TAG, "Export failed", e);
                message = app.getString(R.string.export_failed);
            }
            String shown = message;
            main.post(() -> done.accept(shown));
        });
    }

    /** Asks, and with the app lock on asks for the screen lock too, then wipes the app's data and closes it. */
    static void confirmDeleteAll(FragmentActivity activity) {
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.delete_all_confirm_title)
                .setMessage(R.string.delete_all_confirm_body)
                .setPositiveButton(R.string.delete_all_confirm_button, (dialog, which) -> {
                    if (AppLock.isOn(activity)) {
                        AppLock.confirm(activity, activity.getString(R.string.delete_all_lock_title),
                                () -> deleteAll(activity));
                    } else {
                        deleteAll(activity);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // The system removes the database, receipts, settings, sign-in and scheduled work, then stops the app
    private static void deleteAll(Context context) {
        ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        manager.clearApplicationUserData();
    }
}
