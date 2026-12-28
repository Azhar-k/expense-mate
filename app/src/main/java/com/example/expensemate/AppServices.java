package com.example.expensemate;

import android.content.Context;

import com.example.expensemate.data.AppDatabase;
import com.example.expensemate.data.room.RoomStores;
import com.example.expensemate.data.store.Origin;
import com.example.expensemate.data.store.Stores;
import com.example.expensemate.domain.Services;
import com.example.expensemate.domain.local.LocalServices;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Chooses the backend once, so screens and receivers only ever see the service interfaces. */
public final class AppServices {
    private static volatile AppServices INSTANCE;

    private final Services user;
    private final Services assistant;

    private AppServices(Context context) {
        Stores stores = new RoomStores(AppDatabase.getDatabase(context));
        // One queue for both, so their writes never run at the same time
        Executor writes = Executors.newSingleThreadExecutor();
        user = new LocalServices(stores, writes);
        assistant = new LocalServices(stores, writes, Origin.ASSISTANT);
    }

    public static Services get(Context context) {
        return instance(context).user;
    }

    /** The same data and rules, with changes recorded as made by a linked AI assistant. */
    public static Services forAssistant(Context context) {
        return instance(context).assistant;
    }

    // Built on first use, so the database opens only when something needs it
    private static AppServices instance(Context context) {
        if (INSTANCE == null) {
            synchronized (AppServices.class) {
                if (INSTANCE == null) {
                    INSTANCE = new AppServices(context);
                }
            }
        }
        return INSTANCE;
    }
}
