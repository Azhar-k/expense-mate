package com.example.expensemate.data.store;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Receipt;

import java.util.List;

/** The rows that name a receipt's file. The files themselves are {@code util.Receipts}'s. */
public interface ReceiptStore {
    LiveData<List<Receipt>> observeFor(long transactionId);

    /** Sets the receipt's id to the new row's. */
    void insert(Receipt receipt);

    void delete(long id);

    /** Rows whose transaction is gone. */
    List<Receipt> findOrphans();

    List<String> findFileNames();
}
