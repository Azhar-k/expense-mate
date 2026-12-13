package com.example.expensemate.data.store;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Balance;
import com.example.expensemate.data.CategorySum;
import com.example.expensemate.data.PastTransaction;
import com.example.expensemate.data.SummaryTotals;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.domain.TransactionQuery;

import java.util.Date;
import java.util.List;

/**
 * Reads and writes transaction rows. No rules live here: deciding what a row should hold
 * is the service's job. The totals are query contracts any database must keep:
 * income and spending leave out transfers, and excluded rows count nowhere.
 * Every row has a fund and an account; their ids come from separate tables and may be equal.
 */
public interface TransactionStore {
    /** Replaces a row with the same id, so undo can put a deleted row back. */
    void insert(Transaction transaction);

    /** Writes the fields a person can edit; message keys and the transfer link stay. */
    void update(Transaction transaction);

    void delete(Transaction transaction);

    void deleteTransferGroup(String groupId);

    Transaction findById(long id);

    /** Every row, oldest first. */
    List<Transaction> findAllOldestFirst();

    List<Transaction> findTransferLegs(String groupId);

    LiveData<Transaction> observe(long id);

    /** The rows that still exist among the ids, in no particular order. */
    LiveData<List<Transaction>> observe(List<Long> ids);

    LiveData<List<Transaction>> observeTransferLegs(String groupId);

    /** Both sides of a transfer share one date, so a range finds both. */
    LiveData<List<Transaction>> observeTransferLegsBetween(Date from, Date to);

    LiveData<List<Transaction>> observe(TransactionQuery query);

    LiveData<List<Transaction>> observeForFund(long fundId, Date from, Date to);

    LiveData<List<Transaction>> observeForAccount(long accountId, Date from, Date to);

    void setCategory(long id, String category);

    void setFund(long id, long fundId);

    /** The row takes on the account's currency. */
    void setAccount(long id, long accountId);

    void setExcludedFromSummary(long id, boolean excluded);

    void moveFund(long fromFundId, long toFundId);

    /** The rows take on the new account's currency. */
    void moveAccount(long fromAccountId, long toAccountId);

    /** Relabels the rows of an account, without converting their amounts. */
    void setCurrencyForAccount(long accountId, String currency);

    /** The latest rows that are not transfers, newest first. */
    List<PastTransaction> findHistory(int limit);

    int countBySmsHash(String smsHash);

    int countByDedupKey(String dedupKey, long fromTime, long toTime);

    int countByMatchKey(String matchKey, long fromTime, long toTime);

    /** The newest row saved from this message text, whatever its date, or null. */
    Long findIdByDedupKey(String dedupKey);

    int countByMatchKeyAndSource(String matchKey, String source, long fromTime, long toTime);

    /** Rows another channel's copy with this message text was folded into, in the time range. */
    int countByAlsoSeenKey(String dedupKey, long fromTime, long toTime);

    /**
     * Captured rows of this amount and direction in the time range that no other copy has been folded
     * into yet, nearest to {@code aroundTime} first. {@code fromEmail} picks rows that came from an
     * email when true, and rows that came from a message when false.
     */
    List<Transaction> findCrossChannelCandidates(String transactionType, long amountCents, long fromTime,
            long toTime, long aroundTime, boolean fromEmail);

    /**
     * Rows of this amount and direction in the time range that already hold an email copy, whether the
     * row was saved from the email or the email was folded into it, nearest to {@code aroundTime} first.
     */
    List<Transaction> findRowsWithEmail(String transactionType, long amountCents, long fromTime, long toTime,
            long aroundTime);

    /** Records that another channel reported this row's payment too, and the copy's message key. */
    void setAlsoSeen(long id, String source, String dedupKey);

    /**
     * Months are local-time ranges, from inclusive and to exclusive. One row per currency, since amounts
     * in different currencies are never added together. A null fund or account means any.
     */
    LiveData<List<SummaryTotals>> observeSummary(Date from, Date to, Long fundId, Long accountId);

    LiveData<List<CategorySum>> observeCategorySums(String transactionType, String currency, Date from, Date to,
            Long fundId, Long accountId);

    LiveData<Integer> observeNeedsReviewCount();

    /** Transfers count here, because they really do move money. Keyed by fund id, one per currency. */
    LiveData<List<Balance>> observeFundBalances();

    /** Keyed by account id. */
    LiveData<List<Balance>> observeAccountBalances();
}
