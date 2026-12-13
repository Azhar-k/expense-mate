package com.example.expensemate.data.room;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Account;
import com.example.expensemate.data.AccountDao;
import com.example.expensemate.data.store.AccountStore;

import java.util.List;

final class RoomAccountStore implements AccountStore {
    private final AccountDao dao;
    private final AuditTrail audit;

    RoomAccountStore(AccountDao dao, AuditTrail audit) {
        this.dao = dao;
        this.audit = audit;
    }

    @Override
    public LiveData<List<Account>> observeAll() {
        return dao.getAllAccounts();
    }

    @Override
    public LiveData<Account> observeDefault() {
        return dao.getDefaultAccount();
    }

    @Override
    public Account findDefault() {
        return dao.getDefaultAccountSync();
    }

    @Override
    public Account findById(long id) {
        return dao.getAccountByIdSync(id);
    }

    @Override
    public List<Account> findAll() {
        return dao.getAllAccountsSync();
    }

    @Override
    public long insert(Account account) {
        return audit.insert("accounts", () -> dao.insert(account));
    }

    @Override
    public void update(Account account) {
        audit.changeRow("accounts", account.getId(), () -> dao.update(account));
    }

    @Override
    public void delete(Account account) {
        audit.changeRow("accounts", account.getId(), () -> dao.delete(account));
    }

    @Override
    public int lastSortOrder() {
        return dao.lastSortOrder();
    }

    @Override
    public void setSortOrder(long id, int sortOrder) {
        audit.changeRow("accounts", id, () -> dao.setSortOrder(id, sortOrder));
    }

    @Override
    public void clearDefault() {
        audit.change("accounts", "isDefault = 1", new Object[0], dao::clearDefaultAccount);
    }

    @Override
    public void setDefault(long id) {
        audit.changeRow("accounts", id, () -> dao.setDefaultAccount(id));
    }
}
