package com.example.expensemate.data.room;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Loan;
import com.example.expensemate.data.LoanDao;
import com.example.expensemate.data.LoanSummary;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.store.LoanStore;

import java.util.List;

final class RoomLoanStore implements LoanStore {
    private final LoanDao dao;
    private final AuditTrail audit;

    RoomLoanStore(LoanDao dao, AuditTrail audit) {
        this.dao = dao;
        this.audit = audit;
    }

    @Override
    public LiveData<List<LoanSummary>> observeSummaries() {
        return dao.getLoanSummaries();
    }

    @Override
    public LiveData<List<Transaction>> observeLinkedTransactions(long loanId) {
        return dao.getLinkedTransactions(loanId);
    }

    @Override
    public long insert(Loan loan) {
        return audit.insert("loans", () -> dao.insert(loan));
    }

    @Override
    public void update(Loan loan) {
        audit.changeRow("loans", loan.getId(), () -> dao.update(loan));
    }

    @Override
    public void deleteById(long id) {
        audit.changeRow("loans", id, () -> dao.deleteById(id));
    }

    @Override
    public void setLoan(long transactionId, Long loanId) {
        audit.changeRow("transactions", transactionId, () -> dao.setLoan(transactionId, loanId));
    }

    @Override
    public void unlinkAll(long loanId) {
        audit.change("transactions", "loanId = ?", new Object[] { loanId }, () -> dao.unlinkAll(loanId));
    }
}
