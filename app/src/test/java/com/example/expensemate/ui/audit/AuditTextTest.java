package com.example.expensemate.ui.audit;

import static org.junit.Assert.assertEquals;

import androidx.test.core.app.ApplicationProvider;

import com.example.expensemate.data.AuditEntry;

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
        assertEquals("Changed transaction 42", text.title(changed));
        assertEquals(Arrays.asList("Category: Food → Dining", "Excluded from summary: no → yes"),
                text.details(changed));
    }

    @Test
    public void anAddedRowIsNamedByItsBestColumns() {
        AuditEntry added = entry(AuditEntry.INSERT, null,
                "{\"id\":42,\"amount\":120.5,\"receiverName\":\"Cafe\",\"category\":\"Food\",\"smsBody\":null}");
        assertEquals("Added transaction 42", text.title(added));
        assertEquals(Arrays.asList("Receiver name: Cafe", "Amount: 120.5", "Category: Food"), text.details(added));
    }

    @Test
    public void aMissingValueIsADash() {
        AuditEntry cleared = entry(AuditEntry.UPDATE, "{\"description\":\"Lunch\"}", "{\"description\":null}");
        assertEquals(Collections.singletonList("Description: Lunch → —"), text.details(cleared));
    }
}
