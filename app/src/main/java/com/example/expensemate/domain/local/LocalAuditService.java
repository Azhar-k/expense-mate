package com.example.expensemate.domain.local;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.data.store.AuditStore;
import com.example.expensemate.data.store.Origin;
import com.example.expensemate.domain.AuditService;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class LocalAuditService implements AuditService {
    private final AuditStore store;
    private final Writer writer;
    private final LongSupplier clock;

    LocalAuditService(AuditStore store, Writer writer, LongSupplier clock) {
        this.store = store;
        this.writer = writer;
        this.clock = clock;
    }

    @Override
    public LiveData<List<AuditEntry>> entries(@Nullable String table, @Nullable String search) {
        String text = search == null || search.trim().isEmpty() ? null : search.trim();
        return store.observe(table, text, SHOWN);
    }

    @Override
    public LiveData<List<AuditEntry>> transactionHistory(long id) {
        return store.observeTransactionHistory(id);
    }

    @Override
    public CompletableFuture<Integer> prune() {
        long cutoff = clock.getAsLong() - TimeUnit.DAYS.toMillis(RETENTION_DAYS);
        return writer.call(Origin.SYSTEM, () -> store.deleteBefore(cutoff));
    }
}
