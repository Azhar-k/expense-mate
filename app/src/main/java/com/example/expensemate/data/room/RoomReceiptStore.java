package com.example.expensemate.data.room;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Receipt;
import com.example.expensemate.data.ReceiptDao;
import com.example.expensemate.data.store.ReceiptStore;

import java.util.List;

final class RoomReceiptStore implements ReceiptStore {
    private final ReceiptDao dao;
    private final AuditTrail audit;

    RoomReceiptStore(ReceiptDao dao, AuditTrail audit) {
        this.dao = dao;
        this.audit = audit;
    }

    @Override
    public LiveData<List<Receipt>> observeFor(long transactionId) {
        return dao.observeFor(transactionId);
    }

    @Override
    public void insert(Receipt receipt) {
        receipt.setId(audit.insert("receipts", () -> dao.insert(receipt)));
    }

    @Override
    public void delete(long id) {
        audit.changeRow("receipts", id, () -> dao.delete(id));
    }

    @Override
    public List<Receipt> findOrphans() {
        return dao.getOrphansSync();
    }

    @Override
    public List<String> findFileNames() {
        return dao.getAllFileNamesSync();
    }
}
