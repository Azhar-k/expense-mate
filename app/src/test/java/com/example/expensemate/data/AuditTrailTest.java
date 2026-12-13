package com.example.expensemate.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;

import com.example.expensemate.data.room.RoomStores;
import com.example.expensemate.data.store.Origin;
import com.example.expensemate.domain.local.LocalServices;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Every write through the services leaves entries that say exactly what changed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AuditTrailTest {
    private Context context;
    private AppDatabase database;
    private LocalServices services;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).allowMainThreadQueries().build();
        services = TestServices.over(database);
    }

    @After
    public void tearDown() {
        database.close();
    }

    private List<AuditEntry> entries() {
        return database.auditDao().findAll();
    }

    private List<AuditEntry> entries(String table, String action) {
        List<AuditEntry> found = new ArrayList<>();
        for (AuditEntry entry : entries()) {
            if (entry.getTableName().equals(table) && entry.getAction().equals(action)) {
                found.add(entry);
            }
        }
        return found;
    }

    private static JSONObject json(String text) throws Exception {
        return new JSONObject(text);
    }

    private Account addAccount(String name) {
        Account account = new Account(name, "", "", null, "");
        account.setCurrency("INR");
        services.accounts().add(account).join();
        // The service keeps the new id to itself
        for (Account saved : database.accountDao().getAllAccountsSync()) {
            if (saved.getName().equals(name)) {
                return saved;
            }
        }
        throw new AssertionError(name + " was not saved");
    }

    private long addFund(String name, boolean isDefault) {
        Fund fund = new Fund(name, "");
        fund.setDefault(isDefault);
        services.funds().add(fund).join();
        for (Fund saved : database.fundDao().getAllFundsSync()) {
            if (saved.getName().equals(name)) {
                return saved.getId();
            }
        }
        throw new AssertionError(name + " was not saved");
    }

    private Transaction addTransaction(double amount, long fundId, long accountId) {
        Transaction row = new Transaction();
        row.setAmount(amount);
        row.setTransactionType("DEBIT");
        row.setCategory("Food");
        row.setDate(new Date(1793447463000L));
        row.setFundId(fundId);
        row.setAccountId(accountId);
        services.transactions().add(row).join();
        return row;
    }

    @Test
    public void addingChangingAndDeletingAnAccountEachRecordWhatChanged() throws Exception {
        Account account = addAccount("Bank");
        assertTrue(account.getId() > 0);

        List<AuditEntry> added = entries("accounts", AuditEntry.INSERT);
        assertEquals(1, added.size());
        assertEquals(String.valueOf(account.getId()), added.get(0).getRowKey());
        assertEquals("Bank", json(added.get(0).getNewValues()).getString("name"));
        assertNull(added.get(0).getOldValues());
        assertEquals(Origin.USER.name(), added.get(0).getOrigin());

        Account renamed = database.accountDao().getAccountByIdSync(account.getId());
        renamed.setName("Salary bank");
        services.accounts().update(renamed).join();
        List<AuditEntry> changed = entries("accounts", AuditEntry.UPDATE);
        assertEquals(1, changed.size());
        // Only the column that changed
        assertEquals("{\"name\":\"Bank\"}", changed.get(0).getOldValues());
        assertEquals("{\"name\":\"Salary bank\"}", changed.get(0).getNewValues());

        // Its transactions need a default account to move to
        Account main = new Account("Main", "", "", null, "");
        main.setCurrency("INR");
        main.setDefault(true);
        services.accounts().add(main).join();
        services.accounts().delete(renamed).join();
        List<AuditEntry> deleted = entries("accounts", AuditEntry.DELETE);
        assertEquals(1, deleted.size());
        assertEquals("Salary bank", json(deleted.get(0).getOldValues()).getString("name"));
        assertNull(deleted.get(0).getNewValues());
    }

    @Test
    public void savingARowUnchangedRecordsNothing() {
        Account account = addAccount("Bank");
        int before = entries().size();
        services.accounts().update(database.accountDao().getAccountByIdSync(account.getId())).join();
        assertEquals(before, entries().size());
    }

    @Test
    public void aBulkMoveRecordsEachRowItMovedInOneBatch() throws Exception {
        long daily = addFund("Daily", true);
        long trip = addFund("Trip", false);
        long bank = addAccount("Bank").getId();
        Transaction first = addTransaction(100, trip, bank);
        Transaction second = addTransaction(200, trip, bank);
        addTransaction(300, daily, bank);

        Fund tripFund = database.fundDao().getFundByIdSync(trip);
        services.funds().delete(tripFund).join();

        List<AuditEntry> moved = entries("transactions", AuditEntry.UPDATE);
        assertEquals(2, moved.size());
        List<String> keys = Arrays.asList(moved.get(0).getRowKey(), moved.get(1).getRowKey());
        assertTrue(keys.contains(String.valueOf(first.getId())));
        assertTrue(keys.contains(String.valueOf(second.getId())));
        assertEquals(trip, json(moved.get(0).getOldValues()).getLong("fundId"));
        assertEquals(daily, json(moved.get(0).getNewValues()).getLong("fundId"));

        AuditEntry fundGone = entries("funds", AuditEntry.DELETE).get(0);
        assertEquals(fundGone.getBatch(), moved.get(0).getBatch());
        assertEquals(fundGone.getBatch(), moved.get(1).getBatch());
    }

    @Test
    public void deleteThenUndoRecordsTheRowGoingAndComingBack() {
        long daily = addFund("Daily", true);
        long bank = addAccount("Bank").getId();
        Transaction row = addTransaction(100, daily, bank);

        List<Transaction> removed = services.transactions().delete(row.getId()).join();
        services.transactions().restore(removed).join();

        assertEquals(1, entries("transactions", AuditEntry.DELETE).size());
        List<AuditEntry> inserted = entries("transactions", AuditEntry.INSERT);
        assertEquals(2, inserted.size()); // Added, then put back by undo
        assertEquals(String.valueOf(row.getId()), inserted.get(1).getRowKey());
    }

    @Test
    public void aCompositeKeyIsJoinedWithASlash() {
        Budget budget = new Budget();
        budget.setName("Eating out");
        budget.setAmount(5000);
        long id = services.budgets().add(budget, Collections.singletonList("Food")).join();

        List<AuditEntry> covered = entries("budget_categories", AuditEntry.INSERT);
        assertEquals(1, covered.size());
        assertEquals(id + "/Food", covered.get(0).getRowKey());
    }

    @Test
    public void theOriginOfAUnitOfWorkIsKept() {
        RoomStores stores = new RoomStores(database);
        stores.unitOfWork().run(Origin.CAPTURE, () -> {
            Fund fund = new Fund("Daily", "");
            stores.funds().insert(fund);
        });
        assertEquals(Origin.CAPTURE.name(), entries("funds", AuditEntry.INSERT).get(0).getOrigin());
    }

    @Test
    public void aFailedUnitOfWorkLeavesNoEntry() {
        RoomStores stores = new RoomStores(database);
        try {
            stores.unitOfWork().run(Origin.USER, () -> {
                stores.funds().insert(new Fund("Daily", ""));
                throw new IllegalStateException("half way");
            });
            fail();
        } catch (IllegalStateException expected) {
            // The fund and its entry roll back together
        }
        assertTrue(database.fundDao().getAllFundsSync().isEmpty());
        assertTrue(entries().isEmpty());
    }

    @Test
    public void aRestoreRecordsOneEntryAndKeepsTheLog() throws Exception {
        long daily = addFund("Daily", true);
        addTransaction(100, daily, addAccount("Bank").getId());
        int before = entries().size();

        Map<String, File> files = new HashMap<>();
        files.put("CATEGORIES", file("Format: 2\n---\nID: 1\nName: Food\nType: EXPENSE\n---\n"));
        new BackupDataLoader(context, database).restore(files);

        List<AuditEntry> after = entries();
        assertEquals(before + 1, after.size());
        AuditEntry restore = after.get(after.size() - 1);
        assertEquals(AuditEntry.RESTORE, restore.getAction());
        assertEquals(AuditEntry.ALL_TABLES, restore.getTableName());
        assertEquals(Origin.RESTORE.name(), restore.getOrigin());
        assertEquals(0, json(restore.getNewValues()).getLong("transactions"));
    }

    @Test
    public void pruningDropsEntriesOlderThanNinetyDays() {
        long now = System.currentTimeMillis();
        AuditEntry old = new AuditEntry();
        old.setAt(now - TimeUnit.DAYS.toMillis(91));
        old.setOrigin("USER");
        old.setTableName("funds");
        old.setRowKey("1");
        old.setAction(AuditEntry.INSERT);
        database.auditDao().insert(old);
        addFund("Daily", true);
        int recent = entries().size() - 1;

        assertEquals(1, (int) services.audit().prune().join());
        assertEquals(recent, entries().size());
    }

    @Test
    public void aTransactionsHistoryHoldsItsOwnRowsAndReceiptsOnly() throws Exception {
        long daily = addFund("Daily", true);
        long bank = addAccount("Bank").getId();
        Transaction one = transactionWithId(1, daily, bank);
        Transaction twelve = transactionWithId(12, daily, bank);
        services.receipts().attach(1, Collections.singletonList(receipt("a.jpg"))).join();
        services.receipts().attach(12, Collections.singletonList(receipt("b.jpg"))).join();
        services.transactions().chooseCategory(one.getId(), "Fuel").join();

        List<AuditEntry> history = value(services.audit().transactionHistory(1));
        assertEquals(3, history.size());
        // Newest first
        assertEquals(AuditEntry.UPDATE, history.get(0).getAction());
        assertEquals("receipts", history.get(1).getTableName());
        assertTrue(history.get(1).getNewValues().contains("a.jpg"));
        assertEquals(AuditEntry.INSERT, history.get(2).getAction());
        assertEquals("transactions", history.get(2).getTableName());

        List<AuditEntry> other = value(services.audit().transactionHistory(twelve.getId()));
        assertEquals(2, other.size());
        assertTrue(other.get(0).getNewValues().contains("b.jpg"));
    }

    private Transaction transactionWithId(long id, long fundId, long accountId) {
        Transaction row = new Transaction();
        row.setId(id);
        row.setAmount(10);
        row.setTransactionType("DEBIT");
        row.setCategory("Food");
        row.setDate(new Date(1793447463000L));
        row.setFundId(fundId);
        row.setAccountId(accountId);
        services.transactions().add(row).join();
        return row;
    }

    private static Receipt receipt(String fileName) {
        Receipt receipt = new Receipt();
        receipt.setFileName(fileName);
        receipt.setMimeType(Receipt.JPEG);
        return receipt;
    }

    private static <T> T value(androidx.lifecycle.LiveData<T> liveData) throws InterruptedException {
        @SuppressWarnings("unchecked")
        final T[] value = (T[]) new Object[1];
        androidx.lifecycle.Observer<T> observer = v -> value[0] = v;
        liveData.observeForever(observer);
        for (int i = 0; i < 200 && value[0] == null; i++) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            if (value[0] == null) {
                Thread.sleep(10);
            }
        }
        liveData.removeObserver(observer);
        return value[0];
    }

    private File file(String text) throws IOException {
        File file = File.createTempFile("section", ".txt", context.getCacheDir());
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        return file;
    }
}
