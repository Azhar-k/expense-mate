package com.example.expensemate.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * One row that changed: which table and row, how, and its column values before and after as JSON objects.
 * An insert has only new values, a delete only old ones, and an update only the columns that changed.
 * Entries written by one unit of work share a {@link #getBatch() batch}, so one tap reads as one change.
 */
@Entity(tableName = "audit_log", indices = { @Index("at"), @Index({ "tableName", "rowKey" }) })
public class AuditEntry {
    static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS `audit_log` ("
            + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
            + "`at` INTEGER NOT NULL, "
            + "`batch` INTEGER NOT NULL, "
            + "`origin` TEXT NOT NULL, "
            + "`tableName` TEXT NOT NULL, "
            + "`rowKey` TEXT NOT NULL, "
            + "`action` TEXT NOT NULL, "
            + "`oldValues` TEXT, "
            + "`newValues` TEXT)";
    static final String CREATE_INDEX_AT = "CREATE INDEX IF NOT EXISTS `index_audit_log_at` ON `audit_log` (`at`)";
    static final String CREATE_INDEX_ROW = "CREATE INDEX IF NOT EXISTS `index_audit_log_tableName_rowKey` "
            + "ON `audit_log` (`tableName`, `rowKey`)";

    public static final String INSERT = "INSERT";
    public static final String UPDATE = "UPDATE";
    public static final String DELETE = "DELETE";
    /** A backup replaced everything; {@link #getNewValues()} holds the row count of each table. */
    public static final String RESTORE = "RESTORE";
    /** The table name of a restore's entry. */
    public static final String ALL_TABLES = "all";

    @PrimaryKey(autoGenerate = true)
    private long id;
    private long at;
    private long batch;
    @NonNull
    private String origin = "";
    @NonNull
    private String tableName = "";
    @NonNull
    private String rowKey = "";
    @NonNull
    private String action = "";
    private String oldValues;
    private String newValues;

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    /** When, in milliseconds since the epoch. */
    public long getAt() {
        return at;
    }

    public void setAt(long at) {
        this.at = at;
    }

    public long getBatch() {
        return batch;
    }

    public void setBatch(long batch) {
        this.batch = batch;
    }

    /** What started the change: one of {@link com.example.expensemate.data.store.Origin}'s names. */
    @NonNull
    public String getOrigin() {
        return origin;
    }

    public void setOrigin(@NonNull String origin) {
        this.origin = origin;
    }

    @NonNull
    public String getTableName() {
        return tableName;
    }

    public void setTableName(@NonNull String tableName) {
        this.tableName = tableName;
    }

    /** The row's primary key; columns of a composite key are joined with a slash. */
    @NonNull
    public String getRowKey() {
        return rowKey;
    }

    public void setRowKey(@NonNull String rowKey) {
        this.rowKey = rowKey;
    }

    @NonNull
    public String getAction() {
        return action;
    }

    public void setAction(@NonNull String action) {
        this.action = action;
    }

    public String getOldValues() {
        return oldValues;
    }

    public void setOldValues(String oldValues) {
        this.oldValues = oldValues;
    }

    public String getNewValues() {
        return newValues;
    }

    public void setNewValues(String newValues) {
        this.newValues = newValues;
    }
}
