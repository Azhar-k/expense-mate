package com.example.expensemate.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.database.sqlite.SQLiteDatabase;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class Migration22To23Test {

    @Test
    public void savedMessagesGetTheirReferenceAndCard() {
        File file = Migration17To18Test.newFile("migration-22-23.db");
        SQLiteDatabase db = Migration17To18Test.createVersion17(file);
        db.execSQL("INSERT INTO transactions (id, amount, date, transactionType, smsBody, isExcludedFromSummary, "
                + "needsReview) VALUES (1, 50, 1000, 'DEBIT', 'Rs 50 debited from A/c XX4321. UPI Ref No 512345678901', "
                + "0, 0)");
        db.execSQL("INSERT INTO transactions (id, amount, date, transactionType, isExcludedFromSummary, needsReview) "
                + "VALUES (2, 70, 2000, 'DEBIT', 0, 0)");
        db.setVersion(17);
        db.close();

        AppDatabase database = Room.databaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase.class,
                        file.getPath())
                .addMigrations(AppDatabase.MIGRATION_17_18, AppDatabase.MIGRATION_18_19, AppDatabase.MIGRATION_19_20,
                        AppDatabase.MIGRATION_20_21, AppDatabase.MIGRATION_21_22, AppDatabase.MIGRATION_22_23, AppDatabase.MIGRATION_23_24, AppDatabase.MIGRATION_24_25)
                .allowMainThreadQueries()
                .build();
        try {
            Transaction message = database.transactionDao().getTransactionSync(1);
            assertEquals("512345678901", message.getRefKey());
            assertEquals("4321", message.getCardKey());
            assertNull(message.getAlsoSeenVia());

            Transaction manual = database.transactionDao().getTransactionSync(2);
            assertNull(manual.getRefKey());
            assertNull(manual.getCardKey());
        } finally {
            database.close();
        }
    }
}
