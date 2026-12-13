package com.example.expensemate.data;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.util.Size;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;

import com.example.expensemate.util.Receipts;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ReceiptsTest {
    private Context context;
    private AppDatabase source;
    private AppDatabase restored;
    private File receiptsDir;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        source = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).allowMainThreadQueries().build();
        restored = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).allowMainThreadQueries().build();
        receiptsDir = Receipts.dir(context);
        BackupDataLoader.deleteTree(receiptsDir);
        receiptsDir = Receipts.dir(context);
    }

    @After
    public void tearDown() {
        source.close();
        restored.close();
        BackupDataLoader.deleteTree(receiptsDir);
    }

    private void transaction(AppDatabase database, long id) {
        Transaction row = new Transaction();
        row.setId(id);
        row.setAmount(250);
        row.setDate(new Date(1793447463000L + id));
        row.setTransactionType("DEBIT");
        row.setCategory("Food");
        database.transactionDao().insertTransaction(row);
    }

    /** Saves a receipt row and a file with {@code bytes} for it. */
    private Receipt receipt(AppDatabase database, long transactionId, String type, String bytes) throws IOException {
        Receipt receipt = new Receipt();
        receipt.setTransactionId(transactionId);
        receipt.setFileName(UUID.randomUUID() + (Receipt.PDF.equals(type) ? ".pdf" : ".jpg"));
        receipt.setDisplayName("bill " + transactionId);
        receipt.setMimeType(type);
        receipt.setSize(bytes.length());
        receipt.setAddedAt(1793447463000L + transactionId);
        Files.write(new File(receiptsDir, receipt.getFileName()).toPath(), bytes.getBytes(StandardCharsets.UTF_8));
        receipt.setId(database.receiptDao().insert(receipt));
        return receipt;
    }

    @Test
    public void receiptsAndTheirFilesComeBackFromABackup() throws Exception {
        transaction(source, 4);
        transaction(source, 9);
        Receipt photo = receipt(source, 4, Receipt.JPEG, "photo bytes");
        receipt(source, 9, Receipt.PDF, "%PDF-1.4 invoice");

        File zip = File.createTempFile("backup", ".zip", context.getCacheDir());
        BackupDataLoader.writeZip(source, zip, receiptsDir);
        Map<String, File> files = BackupDataLoader.readZip(zip, context.getCacheDir());
        new BackupDataLoader(context, restored).restore(files);
        Receipts.replaceAll(context, files.get(BackupDataLoader.RECEIPT_FILES));
        for (File file : files.values()) {
            BackupDataLoader.deleteTree(file);
        }
        zip.delete();

        List<Receipt> back = restored.receiptDao().getAllSync();
        assertEquals(2, back.size());
        Receipt first = restored.receiptDao().getForSync(4).get(0);
        assertEquals(photo.getFileName(), first.getFileName());
        assertEquals("bill 4", first.getDisplayName());
        assertEquals(Receipt.JPEG, first.getMimeType());
        assertEquals(photo.getAddedAt(), first.getAddedAt());
        Receipt second = restored.receiptDao().getForSync(9).get(0);
        assertTrue(second.isPdf());
        assertArrayEquals("%PDF-1.4 invoice".getBytes(StandardCharsets.UTF_8),
                Files.readAllBytes(Receipts.file(context, second).toPath()));
        assertEquals(2, receiptsDir.listFiles().length);
        assertFalse(new File(context.getCacheDir(), "restore_receipts").exists());
    }

    @Test
    public void aBackupWithoutReceiptsLeavesNoneBehind() throws Exception {
        transaction(source, 1);
        transaction(restored, 1);
        receipt(restored, 1, Receipt.JPEG, "on the phone before the restore");

        File zip = File.createTempFile("backup", ".zip", context.getCacheDir());
        BackupDataLoader.writeZip(source, zip); // As an older version wrote it
        Map<String, File> files = BackupDataLoader.readZip(zip, context.getCacheDir());
        new BackupDataLoader(context, restored).restore(files);
        Receipts.replaceAll(context, files.get(BackupDataLoader.RECEIPT_FILES));
        zip.delete();

        assertTrue(restored.receiptDao().getAllSync().isEmpty());
        assertEquals(0, receiptsDir.listFiles().length);
    }

    @Test
    public void onlyReceiptFilesNamedByTheAppAreUnpacked() throws Exception {
        String good = UUID.randomUUID() + ".jpg";
        File zip = File.createTempFile("backup", ".zip", context.getCacheDir());
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            for (String name : new String[] { "receipts/" + good, "receipts/../../shared_prefs/x.xml",
                    "receipts/holiday.jpg", "receipts/" + UUID.randomUUID() + ".exe" }) {
                out.putNextEntry(new ZipEntry(name));
                out.write("x".getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        Map<String, File> files = BackupDataLoader.readZip(zip, context.getCacheDir());
        File unpacked = files.get(BackupDataLoader.RECEIPT_FILES);
        String[] names = unpacked.list();
        assertEquals(1, names.length);
        assertEquals(good, names[0]);
        BackupDataLoader.deleteTree(unpacked);
        zip.delete();
    }

    @Test
    public void cleanUpDropsReceiptsOfDeletedTransactionsAndStrayFiles() throws Exception {
        transaction(source, 1);
        Receipt kept = receipt(source, 1, Receipt.JPEG, "kept");
        Receipt orphan = receipt(source, 2, Receipt.JPEG, "transaction 2 was deleted");
        File oldStray = new File(receiptsDir, UUID.randomUUID() + ".jpg");
        Files.write(oldStray.toPath(), "old".getBytes(StandardCharsets.UTF_8));
        oldStray.setLastModified(System.currentTimeMillis() - 2L * 60 * 60 * 1000);
        // Picked in a form that is still open: no row yet
        File newStray = new File(receiptsDir, UUID.randomUUID() + ".jpg");
        Files.write(newStray.toPath(), "new".getBytes(StandardCharsets.UTF_8));

        Receipts.cleanUp(context, TestServices.over(source).receipts());

        assertEquals(Collections.singletonList(kept.getFileName()), source.receiptDao().getAllFileNamesSync());
        assertTrue(Receipts.file(context, kept).exists());
        assertFalse(Receipts.file(context, orphan).exists());
        assertFalse(oldStray.exists());
        assertTrue(newStray.exists());
    }

    @Test
    public void receiptsTableIsAddedByTheMigration() {
        File file = Migration17To18Test.newFile("migration-19-20.db");
        SQLiteDatabase db = Migration17To18Test.createVersion17(file);
        db.setVersion(17);
        db.close();

        AppDatabase database = Room.databaseBuilder(context, AppDatabase.class, file.getPath())
                .addMigrations(AppDatabase.MIGRATION_17_18, AppDatabase.MIGRATION_18_19, AppDatabase.MIGRATION_19_20, AppDatabase.MIGRATION_20_21, AppDatabase.MIGRATION_21_22, AppDatabase.MIGRATION_22_23, AppDatabase.MIGRATION_23_24, AppDatabase.MIGRATION_24_25)
                .allowMainThreadQueries()
                .build();
        try {
            Receipt receipt = new Receipt();
            receipt.setTransactionId(5);
            receipt.setFileName(UUID.randomUUID() + ".jpg");
            database.receiptDao().insert(receipt);
            assertEquals(1, database.receiptDao().getForSync(5).size());
        } finally {
            database.close();
        }
    }

    @Test
    public void photosShrinkToTheLongestSide() {
        assertNull(Receipts.scaled(new Size(1200, 900), 1600));
        assertEquals(new Size(1600, 1200), Receipts.scaled(new Size(4000, 3000), 1600));
        assertEquals(new Size(900, 1600), Receipts.scaled(new Size(2700, 4800), 1600));
    }
}
