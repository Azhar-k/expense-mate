package com.example.expensemate.domain;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.example.expensemate.data.AuditEntry;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The history of every change to the app's data, kept for {@value #RETENTION_DAYS} days. */
public interface AuditService {
    int RETENTION_DAYS = 90;

    /** How many entries a list shows; a search reaches further back. */
    int SHOWN = 300;

    /** The newest {@value #SHOWN} entries, optionally of one table or holding some text. */
    LiveData<List<AuditEntry>> entries(@Nullable String table, @Nullable String search);

    /** Every change to one transaction and to the receipts kept with it, newest first. */
    LiveData<List<AuditEntry>> transactionHistory(long id);

    /** Drops entries older than {@value #RETENTION_DAYS} days; completes with how many went. */
    CompletableFuture<Integer> prune();
}
