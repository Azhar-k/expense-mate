package com.example.expensemate.data;

import static org.junit.Assert.assertEquals;

import android.database.sqlite.SQLiteDatabase;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class Migration21To22Test {
    private static void insertPattern(SQLiteDatabase db, String key, int sortOrder) {
        db.execSQL("INSERT INTO message_patterns (name, pattern, transactionType, excludeFromSummary, active, "
                + "sortOrder, builtinKey) VALUES (?, 'x', 'DEBIT', 0, 1, ?, ?)", new Object[] { key, sortOrder, key });
    }

    private static List<String> keysInOrder(File file, String... before) {
        SQLiteDatabase db = Migration17To18Test.createVersion17(file);
        int order = 10;
        for (String key : before) {
            insertPattern(db, key, order);
            order += 10;
        }
        db.setVersion(17);
        db.close();

        AppDatabase database = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase.class,
                        file.getPath())
                .addMigrations(AppDatabase.MIGRATION_17_18, AppDatabase.MIGRATION_18_19, AppDatabase.MIGRATION_19_20,
                        AppDatabase.MIGRATION_20_21, AppDatabase.MIGRATION_21_22, AppDatabase.MIGRATION_22_23, AppDatabase.MIGRATION_23_24, AppDatabase.MIGRATION_24_25)
                .allowMainThreadQueries()
                .build();
        try {
            List<String> keys = new ArrayList<>();
            for (MessagePattern pattern : database.messagePatternDao().getActiveSync()) {
                keys.add(pattern.getBuiltinKey());
            }
            return keys;
        } finally {
            database.close();
        }
    }

    @Test
    public void newPatternsGoJustBeforeTheCatchAllOnes() {
        List<String> keys = keysInOrder(Migration17To18Test.newFile("migration-21-22.db"),
                "icici_debit", "pluxee_debit", "general_debit", "general_credit");
        // Version 24 adds icici_card_email the same way
        assertEquals(Arrays.asList("icici_debit", "pluxee_debit", "federal_upi_debit", "idfc_fastag",
                "icici_card_email", "general_debit", "general_credit"), keys);
    }

    @Test
    public void withoutCatchAllPatternsTheNewOnesGoLast() {
        List<String> keys = keysInOrder(Migration17To18Test.newFile("migration-21-22-no-fallbacks.db"),
                "icici_debit", "pluxee_debit");
        assertEquals(Arrays.asList("icici_debit", "pluxee_debit", "federal_upi_debit", "idfc_fastag",
                "icici_card_email"), keys);
    }
}
