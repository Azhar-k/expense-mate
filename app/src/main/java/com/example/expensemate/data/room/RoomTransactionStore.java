package com.example.expensemate.data.room;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Balance;
import com.example.expensemate.data.CategorySum;
import com.example.expensemate.data.PastTransaction;
import com.example.expensemate.data.SummaryTotals;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.TransactionDao;
import com.example.expensemate.data.TransactionKeys;
import com.example.expensemate.data.store.TransactionStore;
import com.example.expensemate.domain.TransactionQuery;

import java.util.Collections;
import java.util.Date;
import java.util.List;

final class RoomTransactionStore implements TransactionStore {
    private static final List<String> EMAIL_SOURCES =
            Collections.singletonList(TransactionKeys.SOURCE_EMAIL_NOTIFICATION);

    private static final String TABLE = "transactions";

    private final TransactionDao dao;
    private final AuditTrail audit;

    RoomTransactionStore(TransactionDao dao, AuditTrail audit) {
        this.dao = dao;
        this.audit = audit;
    }

    @Override
    public void insert(Transaction transaction) {
        // Callers link to the row they just added, such as a bill's month to its top-up
        if (transaction.getId() != 0) {
            // Replaces the row with that id, as undo does
            audit.changeRow(TABLE, transaction.getId(), () -> dao.insertTransaction(transaction));
        } else {
            transaction.setId(audit.insert(TABLE, () -> dao.insertTransaction(transaction)));
        }
    }

    @Override
    public void update(Transaction transaction) {
        audit.changeRow(TABLE, transaction.getId(), () -> dao.updateRow(transaction));
    }

    @Override
    public void delete(Transaction transaction) {
        audit.changeRow(TABLE, transaction.getId(), () -> dao.deleteTransaction(transaction));
    }

    @Override
    public void deleteTransferGroup(String groupId) {
        audit.change(TABLE, "transferGroupId = ?", new Object[] { groupId }, () -> dao.deleteTransfer(groupId));
    }

    @Override
    public Transaction findById(long id) {
        return dao.getTransactionSync(id);
    }

    @Override
    public List<Transaction> findAllOldestFirst() {
        return dao.getAllTransactionsSyncOrderByDateAsc();
    }

    @Override
    public List<Transaction> findTransferLegs(String groupId) {
        return dao.getTransferLegsSync(groupId);
    }

    @Override
    public LiveData<Transaction> observe(long id) {
        return dao.getTransaction(id);
    }

    @Override
    public LiveData<List<Transaction>> observe(List<Long> ids) {
        return dao.getTransactions(ids);
    }

    @Override
    public LiveData<List<Transaction>> observeTransferLegs(String groupId) {
        return dao.getTransferLegs(groupId);
    }

    @Override
    public LiveData<List<Transaction>> observeTransferLegsBetween(Date from, Date to) {
        return dao.getTransferLegsBetween(from, to);
    }

    @Override
    public LiveData<List<Transaction>> observe(TransactionQuery q) {
        return dao.getFilteredTransactions(new Date(q.fromMillis), new Date(q.toMillis), q.fundId, q.accountId,
                q.search, q.description, q.receiver, q.category, q.minAmount, q.maxAmount, q.currency, q.transactionType,
                q.excluded, q.billId, q.transfers, q.needsReview);
    }

    @Override
    public LiveData<List<Transaction>> observeForFund(long fundId, Date from, Date to) {
        return dao.getTransactionsForFund(from, to, fundId);
    }

    @Override
    public LiveData<List<Transaction>> observeForAccount(long accountId, Date from, Date to) {
        return dao.getTransactionsForAccount(from, to, accountId);
    }

    @Override
    public void setCategory(long id, String category) {
        audit.changeRow(TABLE, id, () -> dao.setCategory(id, category));
    }

    @Override
    public void setFund(long id, long fundId) {
        audit.changeRow(TABLE, id, () -> dao.setFund(id, fundId));
    }

    @Override
    public void setAccount(long id, long accountId) {
        audit.changeRow(TABLE, id, () -> dao.setAccount(id, accountId));
    }

    @Override
    public void setExcludedFromSummary(long id, boolean excluded) {
        audit.changeRow(TABLE, id, () -> dao.setExcludedFromSummary(id, excluded));
    }

    @Override
    public void moveFund(long fromFundId, long toFundId) {
        audit.change(TABLE, "fundId = ?", new Object[] { fromFundId }, () -> dao.moveToFund(fromFundId, toFundId));
    }

    @Override
    public void moveAccount(long fromAccountId, long toAccountId) {
        audit.change(TABLE, "accountId = ?", new Object[] { fromAccountId },
                () -> dao.moveToAccount(fromAccountId, toAccountId));
    }

    @Override
    public void setCurrencyForAccount(long accountId, String currency) {
        audit.change(TABLE, "accountId = ?", new Object[] { accountId },
                () -> dao.setCurrencyForAccount(accountId, currency));
    }

    @Override
    public List<PastTransaction> findHistory(int limit) {
        return dao.getHistory(limit);
    }

    @Override
    public int countBySmsHash(String smsHash) {
        return dao.countTransactionsBySmsHash(smsHash);
    }

    @Override
    public int countByDedupKey(String dedupKey, long fromTime, long toTime) {
        return dao.countByDedupKey(dedupKey, fromTime, toTime);
    }

    @Override
    public Long findIdByDedupKey(String dedupKey) {
        return dao.findIdByDedupKey(dedupKey);
    }

    @Override
    public int countByMatchKey(String matchKey, long fromTime, long toTime) {
        return dao.countByMatchKey(matchKey, fromTime, toTime);
    }

    @Override
    public int countByMatchKeyAndSource(String matchKey, String source, long fromTime, long toTime) {
        return dao.countByMatchKeyAndSource(matchKey, source, fromTime, toTime);
    }

    @Override
    public int countByAlsoSeenKey(String dedupKey, long fromTime, long toTime) {
        return dao.countByAlsoSeenKey(dedupKey, fromTime, toTime);
    }

    @Override
    public List<Transaction> findCrossChannelCandidates(String transactionType, long amountCents, long fromTime,
            long toTime, long aroundTime, boolean fromEmail) {
        return dao.findCrossChannelCandidates(transactionType, amountCents, fromTime, toTime, aroundTime,
                EMAIL_SOURCES, fromEmail);
    }

    @Override
    public List<Transaction> findRowsWithEmail(String transactionType, long amountCents, long fromTime, long toTime,
            long aroundTime) {
        return dao.findRowsWithEmail(transactionType, amountCents, fromTime, toTime, aroundTime, EMAIL_SOURCES);
    }

    @Override
    public void setAlsoSeen(long id, String source, String dedupKey) {
        audit.changeRow(TABLE, id, () -> dao.setAlsoSeen(id, source, dedupKey));
    }

    @Override
    public LiveData<List<SummaryTotals>> observeSummary(Date from, Date to, Long fundId, Long accountId) {
        return dao.getSummaryTotals(from, to, fundId, accountId);
    }

    @Override
    public LiveData<List<CategorySum>> observeCategorySums(String transactionType, String currency, Date from, Date to,
            Long fundId, Long accountId) {
        return dao.getCategorySums(transactionType, currency, from, to, fundId, accountId);
    }

    @Override
    public LiveData<Integer> observeNeedsReviewCount() {
        return dao.getNeedsReviewCount();
    }

    @Override
    public LiveData<List<Balance>> observeFundBalances() {
        return dao.getFundBalances();
    }

    @Override
    public LiveData<List<Balance>> observeAccountBalances() {
        return dao.getAccountBalances();
    }
}
