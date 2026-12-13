package com.example.expensemate.data.room;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Fund;
import com.example.expensemate.data.FundDao;
import com.example.expensemate.data.store.FundStore;

import java.util.List;

final class RoomFundStore implements FundStore {
    private final FundDao dao;
    private final AuditTrail audit;

    RoomFundStore(FundDao dao, AuditTrail audit) {
        this.dao = dao;
        this.audit = audit;
    }

    @Override
    public LiveData<List<Fund>> observeAll() {
        return dao.getAllFunds();
    }

    @Override
    public LiveData<Fund> observeDefault() {
        return dao.getDefaultFund();
    }

    @Override
    public Fund findDefault() {
        return dao.getDefaultFundSync();
    }

    @Override
    public List<Fund> findAll() {
        return dao.getAllFundsSync();
    }

    @Override
    public Fund findById(long id) {
        return dao.getFundByIdSync(id);
    }

    @Override
    public long insert(Fund fund) {
        return audit.insert("funds", () -> dao.insert(fund));
    }

    @Override
    public void update(Fund fund) {
        audit.changeRow("funds", fund.getId(), () -> dao.update(fund));
    }

    @Override
    public void delete(Fund fund) {
        audit.changeRow("funds", fund.getId(), () -> dao.delete(fund));
    }

    @Override
    public int lastSortOrder() {
        return dao.lastSortOrder();
    }

    @Override
    public void setSortOrder(long id, int sortOrder) {
        audit.changeRow("funds", id, () -> dao.setSortOrder(id, sortOrder));
    }

    @Override
    public void clearDefault() {
        audit.change("funds", "isDefault = 1", new Object[0], dao::clearDefaultFund);
    }

    @Override
    public void setDefault(long id) {
        audit.changeRow("funds", id, () -> dao.setDefaultFund(id));
    }
}
