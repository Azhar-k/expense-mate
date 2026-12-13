package com.example.expensemate.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.room.Room;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class Migration20To21Test {
    private static final String MISSED = "Rs. 536.00 spent from Pluxee  Meal Card wallet, card no. on 28-11-2026 "
            + "9:39:10 at FARMINGTON  ERNAKULAM. Avl bal Rs.1755.54. Not you call 18002106919";

    private static AppDatabase migrate(File file) {
        return Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase.class, file.getPath())
                .addMigrations(AppDatabase.MIGRATION_17_18, AppDatabase.MIGRATION_18_19, AppDatabase.MIGRATION_19_20,
                        AppDatabase.MIGRATION_20_21, AppDatabase.MIGRATION_21_22, AppDatabase.MIGRATION_22_23, AppDatabase.MIGRATION_23_24, AppDatabase.MIGRATION_24_25)
                .allowMainThreadQueries()
                .build();
    }

    private static void insertPattern(SQLiteDatabase db, String pattern) {
        db.execSQL("INSERT INTO message_patterns (name, pattern, transactionType, excludeFromSummary, active, "
                + "sortOrder, builtinKey) VALUES ('Pluxee meal card spend', ?, 'DEBIT', 0, 1, 10, 'pluxee_debit')",
                new Object[] { pattern });
    }

    private static void insertRow(SQLiteDatabase db, long id, String receiver, String body) {
        db.execSQL("INSERT INTO transactions (id, amount, date, transactionType, receiverName, smsBody, smsSender, "
                + "matchKey, accountId, realAccountId, isExcludedFromSummary, needsReview, currency) "
                + "VALUES (?, 536.0, 1795000000000, 'DEBIT', ?, ?, 'BP-Pluxee-S', 'old', 1, 2, 0, 0, 'INR')",
                new Object[] { id, receiver, body });
    }

    private static String text(SupportSQLiteDatabase db, String sql) {
        try (Cursor cursor = db.query(sql)) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        }
    }

    @Test
    public void theShippedPatternIsFixedAndMisreadRowsGetTheirShopBack() {
        File file = Migration17To18Test.newFile("migration-20-21.db");
        SQLiteDatabase db = Migration17To18Test.createVersion17(file);
        insertPattern(db, DefaultMessagePatterns.PLUXEE_DEBIT_UNTIL_20);
        insertRow(db, 1, "Meal Card wallet", MISSED);
        // Renamed by the user, so left alone
        insertRow(db, 2, "Lunch", MISSED);
        db.execSQL("INSERT INTO counterparty_categories (counterparty, transactionType, categoryId) "
                + "VALUES ('mealcardwallet', 'DEBIT', 1), ('farmingtonernakulam', 'DEBIT', 1)");
        db.setVersion(17);
        db.close();

        AppDatabase database = migrate(file);
        try {
            SupportSQLiteDatabase sql = database.getOpenHelper().getReadableDatabase();
            assertEquals(DefaultMessagePatterns.byKey("pluxee_debit").getPattern(),
                    text(sql, "SELECT pattern FROM message_patterns WHERE builtinKey = 'pluxee_debit'"));
            assertEquals("FARMINGTON ERNAKULAM", text(sql, "SELECT receiverName FROM transactions WHERE id = 1"));
            assertEquals(TransactionKeys.matchKey(536.0, "DEBIT", "FARMINGTON ERNAKULAM"),
                    text(sql, "SELECT matchKey FROM transactions WHERE id = 1"));
            assertEquals("Lunch", text(sql, "SELECT receiverName FROM transactions WHERE id = 2"));
            assertNull(text(sql, "SELECT counterparty FROM counterparty_categories WHERE counterparty = 'mealcardwallet'"));
            assertEquals("farmingtonernakulam", text(sql,
                    "SELECT counterparty FROM counterparty_categories WHERE counterparty = 'farmingtonernakulam'"));
        } finally {
            database.close();
        }
    }

    @Test
    public void anEditedPatternIsKept() {
        File file = Migration17To18Test.newFile("migration-20-21-edited.db");
        SQLiteDatabase db = Migration17To18Test.createVersion17(file);
        insertPattern(db, "my own pattern (?<amount>\\d+)");
        db.setVersion(17);
        db.close();

        AppDatabase database = migrate(file);
        try {
            assertEquals("my own pattern (?<amount>\\d+)", text(database.getOpenHelper().getReadableDatabase(),
                    "SELECT pattern FROM message_patterns WHERE builtinKey = 'pluxee_debit'"));
        } finally {
            database.close();
        }
    }
}
