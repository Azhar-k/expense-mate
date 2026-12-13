package com.example.expensemate.data.room;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.example.expensemate.data.AuditDao;
import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.data.store.AuditStore;

import java.util.List;

final class RoomAuditStore implements AuditStore {
    private final AuditDao dao;
    private final AuditTrail audit;

    RoomAuditStore(AuditDao dao, AuditTrail audit) {
        this.dao = dao;
        this.audit = audit;
    }

    @Override
    public LiveData<List<AuditEntry>> observe(@Nullable String table, @Nullable String search, int limit) {
        return dao.observe(table, search, limit);
    }

    @Override
    public LiveData<List<AuditEntry>> observeTransactionHistory(long id) {
        return dao.observeTransactionHistory(String.valueOf(id), "%\"transactionId\":" + id);
    }

    @Override
    public int deleteBefore(long time) {
        return audit.prune(time);
    }
}
