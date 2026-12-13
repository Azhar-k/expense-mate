package com.example.expensemate.data.store;

import java.util.concurrent.Callable;

/**
 * Runs several store calls as one all-or-nothing change. The audit log groups the rows a unit of work
 * changed into one batch, and records what started it.
 */
public interface UnitOfWork {
    void run(Origin origin, Runnable work);

    <T> T call(Origin origin, Callable<T> work);

    /** Someone using the app. */
    default void run(Runnable work) {
        run(Origin.USER, work);
    }

    /** Someone using the app. */
    default <T> T call(Callable<T> work) {
        return call(Origin.USER, work);
    }
}
