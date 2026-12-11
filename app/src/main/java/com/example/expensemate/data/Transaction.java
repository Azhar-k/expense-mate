package com.example.expensemate.data;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;

import com.example.expensemate.util.Currencies;
import androidx.room.Index;
import androidx.room.PrimaryKey;
import androidx.room.TypeConverters;
import androidx.room.Ignore;
import java.util.Date;
import android.util.Log;

@Entity(tableName = "transactions", indices = {
        @Index(value = {"dedupKey", "messageTime"}),
        @Index(value = {"matchKey", "messageTime"}),
        @Index(value = {"transferGroupId"}),
        @Index(value = {"loanId"}),
        @Index(value = {"date"}),
        @Index(value = {"smsHash"}),
        @Index(value = {"messageTime"})
})
public class Transaction {
    @PrimaryKey(autoGenerate = true)
    private long id;
    private double amount;
    private String description;
    
    @TypeConverters(Converters.class)
    private Date date;
    private String transactionType; // "DEBIT" or "CREDIT"
    private String receiverName;
    private String smsBody;
    private String smsSender;
    private String category; // New field for transaction category
    private Long linkedRecurringPaymentId; // ID of the linked recurring payment, null if not linked
    private String smsHash; // Hash of SMS body and sender for duplicate detection
    private Long fundId; // What the money is for; the default fund when none is chosen
    private Long accountId; // Where the money is; its currency is the row's currency
    private boolean isExcludedFromSummary; // Whether this transaction should be excluded from summary calculations
    private String dedupKey; // Hash of the normalized message text, null for manual entries
    private String matchKey; // Amount, type and merchant, for alerts that have no full text
    private Long messageTime; // When the message arrived; date can be edited, this cannot
    private String source; // Entry path that created the row, see TransactionKeys
    private String transferGroupId; // Shared by the two sides of a transfer, null otherwise
    private boolean needsReview; // Captured from a message and still waiting for a category
    private Long loanId; // Money lent that this row gave out (a debit) or brought back (a credit)
    private String refKey; // The reference number the message gives (UPI ref, RRN, UTR), null if none
    private String cardKey; // Digits of the one masked account or card number the message shows, else null
    private String alsoSeenVia; // Source of a copy from another channel (an email for an SMS), null if none
    private String alsoSeenKey; // That copy's dedupKey, so the same copy coming again is recognised
    @NonNull
    @ColumnInfo(defaultValue = Currencies.LEGACY) // Matches the migration
    private String currency = Currencies.LEGACY; // ISO 4217 code of amount: its real account's currency

    public Transaction() {
        this.category = "Default"; // Default category
        this.date = new Date(); // Initialize with current date
        this.linkedRecurringPaymentId = null;
        this.smsHash = null;
        this.fundId = null;
        this.isExcludedFromSummary = false; // Default to included
    }

    @Ignore
    public Transaction(double amount, String description, Date date,
                      String transactionType, String receiverName,
                      String smsBody, String smsSender) {
        this.amount = amount;
        this.description = description;
        this.date = date != null ? date : new Date();
        this.transactionType = transactionType;
        this.receiverName = receiverName;
        this.smsBody = smsBody;
        this.smsSender = smsSender;
        this.category = "Default"; // Default category
        this.linkedRecurringPaymentId = null;
        this.smsHash = generateSmsHash(smsBody, smsSender, this.date);
        this.isExcludedFromSummary = false; // Default to included
    }

    // Getters and Setters
    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public double getAmount() {
        return amount;
    }

    public void setAmount(double amount) {
        this.amount = amount;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Date getDate() {
        return date;
    }

    public void setDate(Date date) {
        this.date = date != null ? date : new Date();
        if (this.smsBody != null && this.smsSender != null) {
            this.smsHash = generateSmsHash(this.smsBody, this.smsSender, this.date);
        }
    }

    public String getTransactionType() {
        return transactionType;
    }

    public void setTransactionType(String transactionType) {
        this.transactionType = transactionType;
    }

    public String getReceiverName() {
        return receiverName;
    }

    public void setReceiverName(String receiverName) {
        this.receiverName = receiverName;
    }

    public String getSmsBody() {
        return smsBody;
    }

    public void setSmsBody(String smsBody) {
        this.smsBody = smsBody;
        if (this.smsBody != null && this.smsSender != null) {
            this.smsHash = generateSmsHash(this.smsBody, this.smsSender, this.date);
        }
    }

    public String getSmsSender() {
        return smsSender;
    }

    public void setSmsSender(String smsSender) {
        this.smsSender = smsSender;
        if (this.smsBody != null && this.smsSender != null) {
            this.smsHash = generateSmsHash(this.smsBody, this.smsSender, this.date);
        }
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category != null ? category : "Default";
    }

    public Long getLinkedRecurringPaymentId() {
        return linkedRecurringPaymentId;
    }

    public void setLinkedRecurringPaymentId(Long linkedRecurringPaymentId) {
        this.linkedRecurringPaymentId = linkedRecurringPaymentId;
    }

    public String getSmsHash() {
        return smsHash;
    }

    public void setSmsHash(String smsHash) {
        this.smsHash = smsHash;
    }

    public Long getFundId() {
        return fundId;
    }

    public void setFundId(Long fundId) {
        this.fundId = fundId;
    }

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public boolean isExcludedFromSummary() {
        return isExcludedFromSummary;
    }

    public void setExcludedFromSummary(boolean excludedFromSummary) {
        isExcludedFromSummary = excludedFromSummary;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public void setDedupKey(String dedupKey) {
        this.dedupKey = dedupKey;
    }

    public String getMatchKey() {
        return matchKey;
    }

    public void setMatchKey(String matchKey) {
        this.matchKey = matchKey;
    }

    public Long getMessageTime() {
        return messageTime;
    }

    public void setMessageTime(Long messageTime) {
        this.messageTime = messageTime;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getTransferGroupId() {
        return transferGroupId;
    }

    public void setTransferGroupId(String transferGroupId) {
        this.transferGroupId = transferGroupId;
    }

    public boolean isNeedsReview() {
        return needsReview;
    }

    public void setNeedsReview(boolean needsReview) {
        this.needsReview = needsReview;
    }

    @NonNull
    public String getCurrency() {
        return currency;
    }

    public void setCurrency(@NonNull String currency) {
        this.currency = currency;
    }

    public Long getLoanId() {
        return loanId;
    }

    public void setLoanId(Long loanId) {
        this.loanId = loanId;
    }

    public String getRefKey() {
        return refKey;
    }

    public void setRefKey(String refKey) {
        this.refKey = refKey;
    }

    public String getCardKey() {
        return cardKey;
    }

    public void setCardKey(String cardKey) {
        this.cardKey = cardKey;
    }

    public String getAlsoSeenVia() {
        return alsoSeenVia;
    }

    public void setAlsoSeenVia(String alsoSeenVia) {
        this.alsoSeenVia = alsoSeenVia;
    }

    public String getAlsoSeenKey() {
        return alsoSeenKey;
    }

    public void setAlsoSeenKey(String alsoSeenKey) {
        this.alsoSeenKey = alsoSeenKey;
    }

    public boolean isTransfer() {
        return transferGroupId != null;
    }

    /** Rows are shared with list adapters, so edits work on a copy and let the database refresh the list. */
    public Transaction copy() {
        Transaction copy = new Transaction();
        copy.id = id;
        copy.amount = amount;
        copy.description = description;
        copy.date = date;
        copy.transactionType = transactionType;
        copy.receiverName = receiverName;
        copy.smsBody = smsBody;
        copy.smsSender = smsSender;
        copy.category = category;
        copy.linkedRecurringPaymentId = linkedRecurringPaymentId;
        copy.smsHash = smsHash;
        copy.fundId = fundId;
        copy.accountId = accountId;
        copy.isExcludedFromSummary = isExcludedFromSummary;
        copy.dedupKey = dedupKey;
        copy.matchKey = matchKey;
        copy.messageTime = messageTime;
        copy.source = source;
        copy.transferGroupId = transferGroupId;
        copy.needsReview = needsReview;
        copy.loanId = loanId;
        copy.currency = currency;
        copy.refKey = refKey;
        copy.cardKey = cardKey;
        copy.alsoSeenVia = alsoSeenVia;
        copy.alsoSeenKey = alsoSeenKey;
        return copy;
    }

    private String generateSmsHash(String smsBody, String smsSender, Date date) {
        if (smsBody == null || smsSender == null) {
            Log.d("Transaction", "SMS hash generation failed: null body or sender");
            return null;
        }
        // Normalize the strings by trimming and converting to lowercase
        String normalizedBody = smsBody.trim().toLowerCase();
        String normalizedSender = smsSender.trim().toLowerCase();
        String dateStr = "";
        if (date != null) {
            dateStr = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(date);
        }
        String combined = normalizedBody + "|" + normalizedSender + "|" + dateStr;
        String hash = String.valueOf(combined.hashCode());
        return hash;
    }
}