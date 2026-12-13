package com.example.expensemate.ui.audit;

import static org.junit.Assert.assertEquals;

import androidx.test.core.app.ApplicationProvider;

import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.data.Fund;
import com.example.expensemate.data.Transaction;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AuditTextTest {
    private final AuditText text = new AuditText(ApplicationProvider.getApplicationContext());

    private static AuditEntry entry(String action, String oldValues, String newValues) {
        AuditEntry entry = new AuditEntry();
        entry.setTableName("transactions");
        entry.setRowKey("42");
        entry.setAction(action);
        entry.setOldValues(oldValues);
        entry.setNewValues(newValues);
        return entry;
    }

    @Test
    public void columnsReadAsWords() {
        assertEquals("Receiver name", AuditText.label("receiverName"));
        assertEquals("Excluded from summary", AuditText.label("isExcludedFromSummary"));
        assertEquals("Amount", AuditText.label("amount"));
    }

    @Test
    public void anUpdateListsEachChangedColumn() {
        AuditEntry changed = entry(AuditEntry.UPDATE, "{\"category\":\"Food\",\"isExcludedFromSummary\":0}",
                "{\"category\":\"Dining\",\"isExcludedFromSummary\":1}");
        assertEquals("Changed transaction #42", text.title(changed));
        assertEquals(Arrays.asList("Category: Food → Dining", "Excluded from summary: no → yes"),
                text.details(changed));
    }

    @Test
    public void anAddedRowIsNamedByItsBestColumns() {
        AuditEntry added = entry(AuditEntry.INSERT, null,
                "{\"id\":42,\"amount\":120.5,\"receiverName\":\"Cafe\",\"category\":\"Food\",\"smsBody\":null}");
        assertEquals("Added transaction: Cafe", text.title(added));
        assertEquals(Arrays.asList("Receiver name: Cafe", "Amount: 120.5", "Category: Food"), text.details(added));
    }

    @Test
    public void aRowThatStillExistsIsNamedFromTheDatabase() {
        Transaction cafe = new Transaction();
        cafe.setId(42);
        cafe.setReceiverName("Cafe");
        cafe.setAmount(120);
        cafe.setTransactionType("DEBIT");
        cafe.setCurrency("INR");
        cafe.setDate(new java.util.GregorianCalendar(2026, java.util.Calendar.NOVEMBER, 5).getTime());
        Fund daily = new Fund();
        daily.setId(3);
        daily.setName("Daily");
        Fund travel = new Fund();
        travel.setId(5);
        travel.setName("Travel");
        AuditNames names = new AuditNames();
        names.setTransactions(Collections.singletonList(cafe));
        names.setFunds(Arrays.asList(daily, travel));
        AuditText named = new AuditText(ApplicationProvider.getApplicationContext());
        named.setNames(names);

        AuditEntry moved = entry(AuditEntry.UPDATE, "{\"fundId\":3}", "{\"fundId\":5}");
        assertEquals("Changed transaction: Cafe · −₹120 · Nov 5, 2026", named.title(moved));
        assertEquals(Collections.singletonList("Fund: Daily → Travel"), named.details(moved));
    }

    @Test
    public void aDeletedRowIsNamedFromWhatItsDeleteRecorded() {
        AuditEntry deleted = entry(AuditEntry.DELETE, "{\"id\":42,\"receiverName\":\"Cafe\",\"amount\":120,"
                + "\"currency\":\"INR\",\"transactionType\":\"DEBIT\"}", null);
        AuditEntry changedBefore = entry(AuditEntry.UPDATE, "{\"category\":\"Food\"}", "{\"category\":\"Dining\"}");
        AuditNames names = new AuditNames();
        names.learn(Arrays.asList(deleted, changedBefore));
        AuditText named = new AuditText(ApplicationProvider.getApplicationContext());
        named.setNames(names);

        assertEquals("Deleted transaction: Cafe · −₹120", named.title(deleted));
        assertEquals("Changed transaction: Cafe · −₹120", named.title(changedBefore));
    }

    @Test
    public void anIdNothingNamesStaysAnId() {
        AuditEntry moved = entry(AuditEntry.UPDATE, "{\"fundId\":3}", "{\"fundId\":5}");
        assertEquals(Collections.singletonList("Fund: #3 → #5"), text.details(moved));
    }

    @Test
    public void aMissingValueIsADash() {
        AuditEntry cleared = entry(AuditEntry.UPDATE, "{\"description\":\"Lunch\"}", "{\"description\":null}");
        assertEquals(Collections.singletonList("Description: Lunch → —"), text.details(cleared));
    }
}
