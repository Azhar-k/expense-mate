package com.example.expensemate.data;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface ReceiptDao {
    @Insert
    long insert(Receipt receipt);

    @Query("SELECT * FROM receipts WHERE transactionId = :transactionId ORDER BY addedAt, id")
    LiveData<List<Receipt>> observeFor(long transactionId);

    @Query("SELECT * FROM receipts WHERE transactionId = :transactionId ORDER BY addedAt, id")
    List<Receipt> getForSync(long transactionId);

    @Query("SELECT * FROM receipts ORDER BY id")
    List<Receipt> getAllSync();

    @Query("SELECT fileName FROM receipts")
    List<String> getAllFileNamesSync();

    @Query("DELETE FROM receipts WHERE id = :id")
    void delete(long id);

    /** Rows whose transaction is gone; kept until the next start so Undo after a delete brings them back. */
    @Query("SELECT * FROM receipts WHERE transactionId NOT IN (SELECT id FROM transactions)")
    List<Receipt> getOrphansSync();
}
