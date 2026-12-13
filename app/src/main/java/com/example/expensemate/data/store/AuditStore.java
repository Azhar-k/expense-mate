package com.example.expensemate.data.store;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.example.expensemate.data.AuditEntry;

import java.util.List;

/** Reads the audit log. Entries are written only by the stores' own writes. */
public interface AuditStore {
    /** Newest first; a null table or search matches everything. */
    LiveData<List<AuditEntry>> observe(@Nullable String table, @Nullable String search, int limit);

    /** A transaction's entries and its receipts', newest first. */
    LiveData<List<AuditEntry>> observeTransactionHistory(long id);

    /** Removes entries older than the time, in milliseconds since the epoch; returns how many. */
    int deleteBefore(long time);
}
