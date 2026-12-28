package com.example.expensemate.domain.local;

import com.example.expensemate.data.store.Origin;
import com.example.expensemate.data.store.UnitOfWork;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** Runs each write off the caller's thread as one unit of work, so it lands whole or not at all. */
final class Writer {
    private final UnitOfWork unitOfWork;
    private final Executor executor;
    private final Origin asker;

    /** @param asker who the changes come from, unless a call says otherwise */
    Writer(UnitOfWork unitOfWork, Executor executor, Origin asker) {
        this.unitOfWork = unitOfWork;
        this.executor = executor;
        this.asker = asker;
    }

    /** A change whoever these services work for asked for. */
    CompletableFuture<Void> run(Runnable work) {
        return run(asker, work);
    }

    CompletableFuture<Void> run(Origin origin, Runnable work) {
        return CompletableFuture.runAsync(() -> unitOfWork.run(origin, work), executor);
    }

    /** A change whoever these services work for asked for. */
    <T> CompletableFuture<T> call(Supplier<T> work) {
        return call(asker, work);
    }

    <T> CompletableFuture<T> call(Origin origin, Supplier<T> work) {
        return CompletableFuture.supplyAsync(() -> unitOfWork.call(origin, work::get), executor);
    }
}
