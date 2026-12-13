package com.example.expensemate.data.room;

import android.database.Cursor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.example.expensemate.data.AppDatabase;
import com.example.expensemate.data.AuditDao;
import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.data.store.Origin;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Records every row a write changes in {@code audit_log}. Each write goes through {@link #insert} or
 * {@link #change}: the rows it can touch are read before and after it, in the same transaction, so an entry
 * exists exactly when the change does. Because the values are read back from the database, the log shows
 * what was stored, column by column, whatever query made the change.
 *
 * <p>Every DAO write in the data package must go through here or carry {@link com.example.expensemate.data
 * .AuditExempt}; DataAccessRulesTest fails the build otherwise.
 */
public final class AuditTrail {
    private static final String ROWID = "__audit_rowid";

    private final AppDatabase database;
    private final AuditDao dao;
    private final LongSupplier clock;
    private final AtomicLong lastBatch;
    private final Map<String, List<String>> keyColumns = new ConcurrentHashMap<>();
    private final ThreadLocal<Batch> current = new ThreadLocal<>();

    private static final class Batch {
        final long id;
        final Origin origin;
        boolean quiet;

        Batch(long id, Origin origin) {
            this.id = id;
            this.origin = origin;
        }
    }

    public AuditTrail(AppDatabase database) {
        this(database, System::currentTimeMillis);
    }

    AuditTrail(AppDatabase database, LongSupplier clock) {
        this.database = database;
        this.dao = database.auditDao();
        this.clock = clock;
        // Unique across restarts as long as fewer than a thousand batches start in a millisecond
        this.lastBatch = new AtomicLong(clock.getAsLong() * 1000);
    }

    /****************************************************************************************************/
    // Batches

    /**
     * Runs the work as one transaction, and its entries as one batch started by {@code origin}. A batch
     * already open on this thread is joined, keeping its origin.
     */
    public <T> T inBatch(Origin origin, Callable<T> work) {
        if (current.get() != null) {
            return database.runInTransaction(work);
        }
        current.set(new Batch(nextBatch(), origin));
        try {
            return database.runInTransaction(work);
        } finally {
            current.remove();
        }
    }

    public void inBatch(Origin origin, Runnable work) {
        inBatch(origin, () -> {
            work.run();
            return null;
        });
    }

    private long nextBatch() {
        return lastBatch.updateAndGet(last -> Math.max(last + 1, clock.getAsLong() * 1000));
    }

    /**
     * Runs a write that replaces too much to list row by row, such as a restore, and records it as one entry
     * instead. Writes inside it, through this class or not, add nothing of their own.
     *
     * @param values what to keep as the entry's new values, worked out after the write
     */
    public void quietly(Origin origin, String table, String action, Runnable write, Supplier<JSONObject> values) {
        inBatch(origin, () -> {
            Batch batch = current.get();
            boolean wasQuiet = batch.quiet;
            batch.quiet = true;
            try {
                write.run();
            } finally {
                batch.quiet = wasQuiet;
            }
            if (!wasQuiet) {
                add(batch, table, "", action, null, values.get().toString());
            }
            return null;
        });
    }

    /****************************************************************************************************/
    // Writes

    /**
     * Records the row an insert added.
     *
     * @param write returns the new row's id, as Room's {@code @Insert} does, or -1 if nothing was added
     * @return what the write returned
     */
    public long insert(String table, LongSupplier write) {
        return inBatch(Origin.SYSTEM, () -> {
            long rowId = write.getAsLong();
            Batch batch = current.get();
            if (rowId != -1 && !batch.quiet) {
                record(batch, table, Collections.emptyMap(), rows(table, "rowid = ?", new Object[] { rowId }));
            }
            return rowId;
        });
    }

    /**
     * Records the rows a write changed, added or removed. {@code where} must pick every row the write can
     * touch before it runs, such as the write's own WHERE clause; rows it picks afterwards are read too, so
     * an insert or replace by key is caught as well.
     */
    public void change(String table, String where, Object[] args, Runnable write) {
        inBatch(Origin.SYSTEM, () -> {
            Batch batch = current.get();
            if (batch.quiet) {
                write.run();
                return null;
            }
            Map<Long, Map<String, Object>> before = rows(table, where, args);
            write.run();
            String after = before.isEmpty() ? where
                    : "(" + where + ") OR rowid IN (" + joined(before.keySet()) + ")";
            record(batch, table, before, rows(table, after, args));
            return null;
        });
    }

    /** {@link #change} for the row with this id. */
    public void changeRow(String table, long id, Runnable write) {
        change(table, "id = ?", new Object[] { id }, write);
    }

    /**
     * Removes entries older than the given time. Not itself recorded.
     *
     * @return how many were removed
     */
    public int prune(long before) {
        return dao.deleteBefore(before);
    }

    /****************************************************************************************************/
    // Reading rows

    private SupportSQLiteDatabase db() {
        return database.getOpenHelper().getWritableDatabase();
    }

    /** The rows the clause picks, by rowid, each as its columns in table order. */
    private Map<Long, Map<String, Object>> rows(String table, String where, Object[] args) {
        Map<Long, Map<String, Object>> rows = new TreeMap<>();
        try (Cursor cursor = db().query("SELECT rowid AS " + ROWID + ", * FROM `" + table + "` WHERE " + where,
                args)) {
            while (cursor.moveToNext()) {
                Map<String, Object> row = new LinkedHashMap<>();
                for (int i = 1; i < cursor.getColumnCount(); i++) {
                    row.put(cursor.getColumnName(i), value(cursor, i));
                }
                rows.put(cursor.getLong(0), row);
            }
        }
        return rows;
    }

    @Nullable
    private static Object value(Cursor cursor, int i) {
        switch (cursor.getType(i)) {
            case Cursor.FIELD_TYPE_INTEGER:
                return cursor.getLong(i);
            case Cursor.FIELD_TYPE_FLOAT:
                return cursor.getDouble(i);
            case Cursor.FIELD_TYPE_STRING:
                return cursor.getString(i);
            case Cursor.FIELD_TYPE_BLOB:
                return "<" + cursor.getBlob(i).length + " bytes>";
            default:
                return null;
        }
    }

    /** The primary key's columns, in key order; empty if the table has none of its own. */
    private List<String> keyColumns(String table) {
        return keyColumns.computeIfAbsent(table, t -> {
            Map<Integer, String> byPosition = new TreeMap<>();
            try (Cursor cursor = db().query("PRAGMA table_info(`" + t + "`)")) {
                int name = cursor.getColumnIndexOrThrow("name");
                int pk = cursor.getColumnIndexOrThrow("pk");
                while (cursor.moveToNext()) {
                    if (cursor.getInt(pk) > 0) {
                        byPosition.put(cursor.getInt(pk), cursor.getString(name));
                    }
                }
            }
            return new ArrayList<>(byPosition.values());
        });
    }

    private String keyOf(String table, long rowId, Map<String, Object> row) {
        List<String> columns = keyColumns(table);
        if (columns.isEmpty()) {
            return String.valueOf(rowId);
        }
        StringBuilder key = new StringBuilder();
        for (String column : columns) {
            if (key.length() > 0) {
                key.append('/');
            }
            key.append(row.get(column));
        }
        return key.toString();
    }

    private static String joined(Set<Long> ids) {
        StringBuilder text = new StringBuilder();
        for (Long id : ids) {
            if (text.length() > 0) {
                text.append(',');
            }
            text.append(id);
        }
        return text.toString();
    }

    /****************************************************************************************************/
    // Writing entries

    private void record(Batch batch, String table, Map<Long, Map<String, Object>> before,
            Map<Long, Map<String, Object>> after) {
        Set<Long> ids = new LinkedHashSet<>(before.keySet());
        ids.addAll(after.keySet());
        for (Long id : ids) {
            Map<String, Object> old = before.get(id);
            Map<String, Object> now = after.get(id);
            if (old == null) {
                add(batch, table, keyOf(table, id, now), AuditEntry.INSERT, null, json(now, now.keySet()));
            } else if (now == null) {
                add(batch, table, keyOf(table, id, old), AuditEntry.DELETE, json(old, old.keySet()), null);
            } else {
                Set<String> changed = new LinkedHashSet<>();
                for (Map.Entry<String, Object> column : now.entrySet()) {
                    if (!Objects.equals(column.getValue(), old.get(column.getKey()))) {
                        changed.add(column.getKey());
                    }
                }
                if (!changed.isEmpty()) {
                    add(batch, table, keyOf(table, id, now), AuditEntry.UPDATE, json(old, changed),
                            json(now, changed));
                }
            }
        }
    }

    private void add(Batch batch, String table, String rowKey, String action, @Nullable String oldValues,
            @Nullable String newValues) {
        AuditEntry entry = new AuditEntry();
        entry.setAt(clock.getAsLong());
        entry.setBatch(batch.id);
        entry.setOrigin(batch.origin.name());
        entry.setTableName(table);
        entry.setRowKey(rowKey);
        entry.setAction(action);
        entry.setOldValues(oldValues);
        entry.setNewValues(newValues);
        dao.insert(entry);
    }

    @NonNull
    private static String json(Map<String, Object> row, Set<String> columns) {
        JSONObject object = new JSONObject();
        try {
            for (String column : columns) {
                Object value = row.get(column);
                object.put(column, value == null ? JSONObject.NULL : value);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e); // Only for NaN or infinite numbers, which SQLite does not hold
        }
        return object.toString();
    }
}
