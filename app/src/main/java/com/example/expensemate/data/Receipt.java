package com.example.expensemate.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * A photo or PDF kept with a transaction. The bytes live in the app's own files, under
 * {@link com.example.expensemate.util.Receipts#dir}; the row only names the file.
 */
@Entity(tableName = "receipts", indices = { @Index("transactionId") })
public class Receipt {
    static final String CREATE_TABLE = "CREATE TABLE IF NOT EXISTS `receipts` ("
            + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
            + "`transactionId` INTEGER NOT NULL, "
            + "`fileName` TEXT NOT NULL, "
            + "`displayName` TEXT, "
            + "`mimeType` TEXT NOT NULL, "
            + "`size` INTEGER NOT NULL, "
            + "`addedAt` INTEGER NOT NULL)";
    static final String CREATE_INDEX = "CREATE INDEX IF NOT EXISTS `index_receipts_transactionId` "
            + "ON `receipts` (`transactionId`)";

    public static final String JPEG = "image/jpeg";
    public static final String PDF = "application/pdf";

    @PrimaryKey(autoGenerate = true)
    private long id;
    private long transactionId;
    @NonNull
    private String fileName = "";
    private String displayName; // What the file was called where it came from, if anything
    @NonNull
    private String mimeType = JPEG;
    private long size;
    private long addedAt;

    public Receipt() {
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getTransactionId() { return transactionId; }
    public void setTransactionId(long transactionId) { this.transactionId = transactionId; }
    @NonNull
    public String getFileName() { return fileName; }
    public void setFileName(@NonNull String fileName) { this.fileName = fileName; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    @NonNull
    public String getMimeType() { return mimeType; }
    public void setMimeType(@NonNull String mimeType) { this.mimeType = mimeType; }
    public long getSize() { return size; }
    public void setSize(long size) { this.size = size; }
    public long getAddedAt() { return addedAt; }
    public void setAddedAt(long addedAt) { this.addedAt = addedAt; }

    public boolean isPdf() {
        return PDF.equals(mimeType);
    }
}
