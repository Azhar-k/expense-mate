package com.example.expensemate.data.room;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.MessagePattern;
import com.example.expensemate.data.MessagePatternDao;
import com.example.expensemate.data.store.PatternStore;

import java.util.List;

final class RoomPatternStore implements PatternStore {
    private final MessagePatternDao dao;
    private final AuditTrail audit;

    RoomPatternStore(MessagePatternDao dao, AuditTrail audit) {
        this.dao = dao;
        this.audit = audit;
    }

    @Override
    public LiveData<List<MessagePattern>> observeAll() {
        return dao.observeAll();
    }

    @Override
    public List<MessagePattern> findActive() {
        return dao.getActiveSync();
    }

    @Override
    public long insert(MessagePattern pattern) {
        return audit.insert("message_patterns", () -> dao.insert(pattern));
    }

    @Override
    public void update(MessagePattern pattern) {
        audit.changeRow("message_patterns", pattern.getId(), () -> dao.update(pattern));
    }

    @Override
    public void delete(MessagePattern pattern) {
        audit.changeRow("message_patterns", pattern.getId(), () -> dao.delete(pattern));
    }

    @Override
    public int firstSortOrder() {
        return dao.firstSortOrder();
    }

    @Override
    public void setSortOrder(long id, int sortOrder) {
        audit.changeRow("message_patterns", id, () -> dao.setSortOrder(id, sortOrder));
    }
}
