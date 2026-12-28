package com.example.expensemate.assistant;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Looper;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;

import com.example.expensemate.data.Account;
import com.example.expensemate.data.AppDatabase;
import com.example.expensemate.data.Category;
import com.example.expensemate.data.Fund;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.TransactionKeys;
import com.example.expensemate.data.Transfers;
import com.example.expensemate.data.room.RoomStores;
import com.example.expensemate.data.store.Origin;
import com.example.expensemate.domain.local.LocalServices;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AssistantToolsTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final Instant NOW = LocalDateTime.of(2026, 12, 28, 15, 0).atZone(ZONE).toInstant();
    private static final String SMS = "Dear Customer, Acct XX444 debited for Rs 42.00 on 27-Dec-26; "
            + "Avl Bal Rs 98765.43. Ref 612345678901. Not you? Call 18001234567";

    private AppDatabase database;
    private AssistantTools tools;
    private long bank;
    private long daily;
    private long trip;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class).allowMainThreadQueries().build();
        daily = fund("Daily", true);
        trip = fund("Trip", false);
        bank = account("Bank", "INR", true);
        account("Travel card", "EUR", false);
        for (String name : new String[] { "Default", "Food" }) {
            category(name, "EXPENSE");
        }
        category("Salary", "INCOME");
        tools = new AssistantTools(new LocalServices(new RoomStores(database), Runnable::run, Origin.ASSISTANT),
                Clock.fixed(NOW, ZONE));
    }

    @After
    public void tearDown() {
        database.close();
    }

    private long fund(String name, boolean isDefault) {
        Fund fund = new Fund(name, "");
        fund.setDefault(isDefault);
        return database.fundDao().insert(fund);
    }

    private long account(String name, String currency, boolean isDefault) {
        Account account = new Account(name, "50100123456789", "", null, "");
        account.setCurrency(currency);
        account.setDefault(isDefault);
        return database.accountDao().insert(account);
    }

    private void category(String name, String type) {
        Category category = new Category(name, type);
        database.categoryDao().insertIfMissing(category);
    }

    private Transaction row(double amount, String type, String category, String receiver, LocalDateTime at) {
        Transaction row = new Transaction();
        row.setAmount(amount);
        row.setTransactionType(type);
        row.setCategory(category);
        row.setReceiverName(receiver);
        row.setDescription("");
        row.setDate(Date.from(at.atZone(ZONE).toInstant()));
        row.setAccountId(bank);
        row.setFundId(daily);
        return row;
    }

    /** Runs off the main thread, as the worker does, while the main thread delivers the live queries. */
    private ToolResult run(String tool, String arguments) throws Exception {
        JSONObject parsed = new JSONObject(arguments);
        CompletableFuture<ToolResult> result = CompletableFuture.supplyAsync(() -> tools.run(tool, parsed),
                Executors.newSingleThreadExecutor());
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!result.isDone() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }
        return result.get(1, TimeUnit.SECONDS);
    }

    private String error(String tool, String arguments) throws Exception {
        ToolResult result = run(tool, arguments);
        assertFalse(result.body.toString(), result.ok);
        return result.body.getString("error");
    }

    private int stored() {
        return database.transactionDao().getAllTransactionsSyncOrderByDateAsc().size();
    }

    @Test
    public void addsWithTheAppsDefaultsAndSaysWhoDidIt() throws Exception {
        ToolResult result = run("add_transaction",
                "{\"amount\":450,\"type\":\"expense\",\"category\":\"food\",\"counterparty\":\"Cafe\",\"note\":\"Lunch\"}");

        assertTrue(result.body.toString(), result.ok);
        assertEquals("Added ₹450 to Food", result.notice);
        Transaction saved = database.transactionDao().getAllTransactionsSyncOrderByDateAsc().get(0);
        assertEquals(450, saved.getAmount(), 0);
        assertEquals("DEBIT", saved.getTransactionType());
        assertEquals("Food", saved.getCategory());
        assertEquals(Long.valueOf(bank), saved.getAccountId());
        assertEquals(Long.valueOf(daily), saved.getFundId());
        assertEquals("INR", saved.getCurrency());
        assertEquals(Date.from(NOW), saved.getDate());
        JSONObject added = result.body.getJSONObject("added");
        assertEquals(saved.getId(), added.getLong("id"));
        assertEquals("2026-12-28", added.getString("date"));
        assertEquals("Lunch", added.getString("note"));
        try (android.database.Cursor cursor = database.query("SELECT DISTINCT origin FROM audit_log "
                + "WHERE tableName = 'transactions'", null)) {
            assertEquals(1, cursor.getCount());
            cursor.moveToFirst();
            assertEquals("ASSISTANT", cursor.getString(0));
        }
    }

    @Test
    public void takesTheCurrencyOfTheAccountNamed() throws Exception {
        run("add_transaction", "{\"amount\":9.5,\"type\":\"expense\",\"category\":\"Food\","
                + "\"account\":\"travel card\",\"date\":\"2026-12-20\"}");

        Transaction saved = database.transactionDao().getAllTransactionsSyncOrderByDateAsc().get(0);
        assertEquals("EUR", saved.getCurrency());
        assertEquals("2026-12-20T12:00", saved.getDate().toInstant().atZone(ZONE).toLocalDateTime().toString());
    }

    @Test
    public void refusesWhatTheFormWouldRefuseAndSavesNothing() throws Exception {
        assertTrue(error("add_transaction", "{\"type\":\"expense\",\"category\":\"Food\"}").contains("amount"));
        assertTrue(error("add_transaction", "{\"amount\":-5,\"type\":\"expense\",\"category\":\"Food\"}")
                .contains("above zero"));
        assertTrue(error("add_transaction", "{\"amount\":5,\"type\":\"gift\",\"category\":\"Food\"}")
                .contains("expense or income"));
        assertTrue(error("add_transaction", "{\"amount\":5,\"type\":\"expense\"}").contains("Food"));
        // An income category does not fit an expense
        assertTrue(error("add_transaction", "{\"amount\":5,\"type\":\"expense\",\"category\":\"Salary\"}")
                .contains("Choose one of: "));
        assertTrue(error("add_transaction",
                "{\"amount\":5,\"type\":\"expense\",\"category\":\"Food\",\"account\":\"Cash\"}").contains("Travel card"));
        assertTrue(error("add_transaction",
                "{\"amount\":5,\"type\":\"expense\",\"category\":\"Food\",\"date\":\"28/12/2026\"}").contains("date"));
        assertTrue(error("delete_everything", "{}").contains("no tool"));
        assertEquals(0, stored());
    }

    @Test
    public void noMessageTextEverGoesOut() throws Exception {
        Transaction captured = new Transaction(42, SMS, Date.from(NOW), "DEBIT", "Skillshop", SMS, "VM-HDFCBK");
        captured.setSource(TransactionKeys.SOURCE_SMS_BROADCAST);
        captured.setCategory("Food");
        TransactionKeys.fillPaymentKeys(captured);
        database.transactionDao().insertTransaction(captured);
        // Turned into a transfer, the other side keeps the message as its note but has no message of its own
        Transaction[] legs = Transfers.newPair(42, daily, trip, Date.from(NOW), SMS);
        database.transactionDao().insertTransaction(legs[0]);
        database.transactionDao().insertTransaction(legs[1]);

        String listed = run("list_transactions", "{}").body.toString();
        String summary = run("get_spending_summary", "{}").body.toString();

        assertTrue(listed, listed.contains("Skillshop"));
        for (String secret : new String[] { "Dear Customer", "98765", "XX444", "612345678901", "HDFCBK", "18001234567",
                "50100123456789" }) {
            assertFalse(secret, listed.contains(secret));
            assertFalse(secret, summary.contains(secret));
        }
        // Nor can a search find out what a message says
        assertEquals(0, run("list_transactions", "{\"search\":\"98765\"}").body.getInt("total_matching"));
        assertEquals(1, run("list_transactions", "{\"search\":\"skill\"}").body.getInt("total_matching"));
    }

    @Test
    public void listsByDayNewestFirstInPages() throws Exception {
        database.transactionDao().insertTransaction(row(1, "DEBIT", "Food", "A", LocalDateTime.of(2026, 12, 1, 0, 0)));
        database.transactionDao().insertTransaction(row(2, "DEBIT", "Food", "B", LocalDateTime.of(2026, 12, 2, 23, 59)));
        database.transactionDao().insertTransaction(row(3, "CREDIT", "Salary", "C", LocalDateTime.of(2026, 12, 2, 9, 0)));
        database.transactionDao().insertTransaction(row(4, "DEBIT", "Food", "D", LocalDateTime.of(2026, 12, 3, 0, 0)));
        String range = "\"from\":\"2026-12-01\",\"to\":\"2026-12-02\"";

        JSONObject first = run("list_transactions", "{" + range + ",\"limit\":2}").body;
        assertEquals(3, first.getInt("total_matching"));
        assertEquals(2, first.getInt("next_offset"));
        JSONArray rows = first.getJSONArray("transactions");
        assertEquals("B", rows.getJSONObject(0).getString("counterparty"));
        assertEquals("income", rows.getJSONObject(1).getString("type"));

        JSONObject second = run("list_transactions", "{" + range + ",\"limit\":2,\"offset\":2}").body;
        assertEquals("A", second.getJSONArray("transactions").getJSONObject(0).getString("counterparty"));
        assertFalse(second.has("next_offset"));

        assertEquals(2, run("list_transactions", "{" + range + ",\"type\":\"expense\"}").body.getInt("total_matching"));
        assertTrue(error("list_transactions", "{\"limit\":51}").contains("1 to 50"));
        assertTrue(error("list_transactions", "{\"from\":\"2026-12-05\",\"to\":\"2026-12-01\"}").contains("after"));
    }

    @Test
    public void summarisesThisMonthPerCurrency() throws Exception {
        database.transactionDao().insertTransaction(row(100, "DEBIT", "Food", "A", LocalDateTime.of(2026, 12, 1, 0, 0)));
        database.transactionDao().insertTransaction(row(50, "DEBIT", "Default", "B", LocalDateTime.of(2026, 12, 28, 23, 0)));
        database.transactionDao().insertTransaction(row(999, "DEBIT", "Food", "C", LocalDateTime.of(2026, 11, 30, 23, 0)));
        database.transactionDao().insertTransaction(row(500, "CREDIT", "Salary", "D", LocalDateTime.of(2026, 12, 5, 9, 0)));
        Transaction euros = row(7, "DEBIT", "Food", "E", LocalDateTime.of(2026, 12, 5, 9, 0));
        euros.setCurrency("EUR");
        database.transactionDao().insertTransaction(euros);

        JSONArray currencies = run("get_spending_summary", "{}").body.getJSONArray("by_currency");

        assertEquals(2, currencies.length());
        assertEquals(7, currencies.getJSONObject(0).getDouble("spent"), 0);
        JSONObject rupees = currencies.getJSONObject(1);
        assertEquals(150, rupees.getDouble("spent"), 0);
        assertEquals(500, rupees.getDouble("income"), 0);
        assertEquals("Food", rupees.getJSONArray("spent_by_category").getJSONObject(0).getString("category"));
    }
}
