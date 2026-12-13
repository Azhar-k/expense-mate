package com.example.expensemate.domain.local;

import androidx.lifecycle.LiveData;

import com.example.expensemate.data.Receipt;
import com.example.expensemate.data.store.Origin;
import com.example.expensemate.data.store.ReceiptStore;
import com.example.expensemate.domain.ReceiptService;

import java.util.List;
import java.util.concurrent.CompletableFuture;

final class LocalReceiptService implements ReceiptService {
    private final ReceiptStore store;
    private final Writer writer;

    LocalReceiptService(ReceiptStore store, Writer writer) {
        this.store = store;
        this.writer = writer;
    }

    @Override
    public LiveData<List<Receipt>> forTransaction(long transactionId) {
        return store.observeFor(transactionId);
    }

    @Override
    public CompletableFuture<Void> attach(long transactionId, List<Receipt> receipts) {
        return writer.run(() -> {
            for (Receipt receipt : receipts) {
                receipt.setId(0);
                receipt.setTransactionId(transactionId);
                store.insert(receipt);
            }
        });
    }

    @Override
    public CompletableFuture<Void> delete(Receipt receipt) {
        return writer.run(() -> store.delete(receipt.getId()));
    }

    @Override
    public CompletableFuture<Void> deleteOrphan(Receipt receipt) {
        return writer.run(Origin.SYSTEM, () -> store.delete(receipt.getId()));
    }

    @Override
    public List<Receipt> findOrphans() {
        return store.findOrphans();
    }

    @Override
    public List<String> findFileNames() {
        return store.findFileNames();
    }
}
