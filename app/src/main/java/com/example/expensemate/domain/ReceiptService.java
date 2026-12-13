package com.example.expensemate.domain;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Receipt;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The rows of receipts. Their files are kept by {@code util.Receipts}, which calls this. */
public interface ReceiptService {
    LiveData<List<Receipt>> forTransaction(long transactionId);

    /** Links receipts that are not saved yet to a transaction, setting their ids. */
    CompletableFuture<Void> attach(long transactionId, List<Receipt> receipts);

    /** Removes the row only; the caller deletes the file. */
    CompletableFuture<Void> delete(Receipt receipt);

    /** {@link #delete}, for a receipt whose transaction is gone: the app tidying up, not a person. */
    CompletableFuture<Void> deleteOrphan(Receipt receipt);

    /** Receipts whose transaction was deleted. Blocks. */
    List<Receipt> findOrphans();

    /** The file names every row points at. Blocks. */
    List<String> findFileNames();
}
