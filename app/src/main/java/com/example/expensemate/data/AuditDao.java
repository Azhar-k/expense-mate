package com.example.expensemate.data;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

/** Only {@link com.example.expensemate.data.room.AuditTrail} writes here. */
@Dao
public interface AuditDao {
    @Insert
    long insert(AuditEntry entry);

    /** Newest first. A null or empty search matches everything; otherwise any of the text columns may hold it. */
    @Query("SELECT * FROM audit_log WHERE (:table IS NULL OR tableName = :table) AND (:search IS NULL "
            + "OR rowKey LIKE '%' || :search || '%' OR oldValues LIKE '%' || :search || '%' "
            + "OR newValues LIKE '%' || :search || '%') ORDER BY at DESC, id DESC LIMIT :limit")
    LiveData<List<AuditEntry>> observe(String table, String search, int limit);

    /**
     * A transaction's own entries and those of the receipts kept with it, newest first. Receipts are matched by
     * the transaction id in their values as AuditTrail writes them: {@code "transactionId":42} followed by a comma
     * or the closing brace. {@code prefix} is {@code %"transactionId":42}.
     */
    @Query("SELECT * FROM audit_log WHERE (tableName = 'transactions' AND rowKey = :id) "
            + "OR (tableName = 'receipts' AND (newValues LIKE :prefix || ',%' OR newValues LIKE :prefix || '}%' "
            + "OR oldValues LIKE :prefix || ',%' OR oldValues LIKE :prefix || '}%')) "
            + "ORDER BY at DESC, id DESC")
    LiveData<List<AuditEntry>> observeTransactionHistory(String id, String prefix);

    @Query("SELECT * FROM audit_log WHERE tableName = :table AND rowKey = :rowKey ORDER BY at, id")
    List<AuditEntry> findForRow(String table, String rowKey);

    @Query("SELECT * FROM audit_log ORDER BY id")
    List<AuditEntry> findAll();

    @Query("DELETE FROM audit_log WHERE at < :before")
    int deleteBefore(long before);
}
