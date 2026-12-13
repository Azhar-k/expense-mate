package com.example.expensemate.ui.audit;

import android.content.Context;

import androidx.annotation.Nullable;

import com.example.expensemate.R;
import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.util.Dates;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Words for audit log entries: what changed, and each column's values in a form a person reads. */
public final class AuditText {
    /** Columns that say which row it is, shown for an added or deleted row, best first. */
    private static final List<String> NAMING = Arrays.asList("name", "receiverName", "description", "amount",
            "category", "displayName", "period");
    private static final int NAMING_SHOWN = 3;
    private static final int LONGEST_VALUE = 60;

    private final Context context;

    public AuditText(Context context) {
        this.context = context;
    }

    public String table(String table) {
        switch (table) {
            case "transactions":
                return context.getString(R.string.audit_table_transaction);
            case "accounts":
                return context.getString(R.string.audit_table_account);
            case "funds":
                return context.getString(R.string.audit_table_fund);
            case "categories":
                return context.getString(R.string.audit_table_category);
            case "recurring_payments":
                return context.getString(R.string.audit_table_bill);
            case "bill_payments":
                return context.getString(R.string.audit_table_bill_month);
            case "loans":
                return context.getString(R.string.audit_table_loan);
            case "budgets":
                return context.getString(R.string.audit_table_budget);
            case "budget_categories":
                return context.getString(R.string.audit_table_budget_category);
            case "message_patterns":
                return context.getString(R.string.audit_table_pattern);
            case "receipts":
                return context.getString(R.string.audit_table_receipt);
            default:
                return table;
        }
    }

    /** "Changed transaction 42". */
    public String title(AuditEntry entry) {
        if (AuditEntry.RESTORE.equals(entry.getAction())) {
            return context.getString(R.string.audit_restored);
        }
        int verb;
        switch (entry.getAction()) {
            case AuditEntry.INSERT:
                verb = R.string.audit_added;
                break;
            case AuditEntry.DELETE:
                verb = R.string.audit_deleted;
                break;
            default:
                verb = R.string.audit_changed;
        }
        return context.getString(verb, table(entry.getTableName()).toLowerCase(Locale.getDefault()),
                entry.getRowKey());
    }

    /**
     * The title of an entry in one transaction's history, where the transaction goes without saying: "Changed",
     * or "Added receipt" for one of its receipts.
     *
     * @param putBack whether the row had been deleted before, so adding it again was an undo
     */
    public String inTransaction(AuditEntry entry, boolean putBack) {
        boolean receipt = "receipts".equals(entry.getTableName());
        switch (entry.getAction()) {
            case AuditEntry.INSERT:
                return context.getString(receipt ? R.string.audit_receipt_added
                        : putBack ? R.string.audit_put_back : R.string.audit_created);
            case AuditEntry.DELETE:
                return context.getString(receipt ? R.string.audit_receipt_removed : R.string.audit_removed);
            default:
                return context.getString(receipt ? R.string.audit_receipt_changed : R.string.audit_edited);
        }
    }

    /** One line per changed column for an update, or the row's naming columns for an add or delete. */
    public List<String> details(AuditEntry entry) {
        List<String> lines = new ArrayList<>();
        JSONObject now = parse(entry.getNewValues());
        JSONObject old = parse(entry.getOldValues());
        if (AuditEntry.RESTORE.equals(entry.getAction())) {
            for (Iterator<String> tables = now.keys(); tables.hasNext(); ) {
                String table = tables.next();
                lines.add(table(table) + ": " + now.optLong(table));
            }
        } else if (AuditEntry.UPDATE.equals(entry.getAction())) {
            for (Iterator<String> columns = now.keys(); columns.hasNext(); ) {
                String column = columns.next();
                lines.add(label(column) + ": " + value(column, old.opt(column)) + " → "
                        + value(column, now.opt(column)));
            }
        } else {
            JSONObject row = AuditEntry.INSERT.equals(entry.getAction()) ? now : old;
            for (String column : NAMING) {
                Object value = row.opt(column);
                if (value != null && value != JSONObject.NULL && !String.valueOf(value).isEmpty()) {
                    lines.add(label(column) + ": " + value(column, value));
                    if (lines.size() == NAMING_SHOWN) {
                        break;
                    }
                }
            }
        }
        return lines;
    }

    public String origin(String origin) {
        // The names of data.store.Origin, which screens do not see
        switch (origin) {
            case "USER":
                return context.getString(R.string.audit_origin_user);
            case "CAPTURE":
                return context.getString(R.string.audit_origin_capture);
            case "RESTORE":
                return context.getString(R.string.audit_origin_restore);
            case "SYSTEM":
                return context.getString(R.string.audit_origin_system);
            default:
                return origin;
        }
    }

    public String when(long at) {
        return Dates.withTime(Dates.DAY_MONTH_YEAR).format(new Date(at));
    }

    /** "receiverName" reads "Receiver name". */
    static String label(String column) {
        String spaced = column.replaceAll("([a-z0-9])([A-Z])", "$1 $2").toLowerCase(Locale.ROOT);
        if (spaced.startsWith("is ")) {
            spaced = spaced.substring(3);
        }
        return spaced.isEmpty() ? column : Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }

    /** Dates as dates, flags as yes or no, nothing as a dash, and long text cut short. */
    String value(String column, @Nullable Object value) {
        if (value == null || value == JSONObject.NULL) {
            return "—";
        }
        if (value instanceof Number && isFlag(column)) {
            return context.getString(((Number) value).longValue() != 0 ? R.string.audit_yes : R.string.audit_no);
        }
        if (value instanceof Number && isTime(column) && ((Number) value).longValue() > 100_000_000_000L) {
            return when(((Number) value).longValue());
        }
        String text = String.valueOf(value).replace('\n', ' ');
        return text.length() > LONGEST_VALUE ? text.substring(0, LONGEST_VALUE - 1) + "…" : text;
    }

    private static boolean isFlag(String column) {
        return column.matches("is[A-Z].*") || column.equals("needsReview") || column.equals("active");
    }

    private static boolean isTime(String column) {
        String lower = column.toLowerCase(Locale.ROOT);
        return lower.equals("date") || lower.endsWith("date") || lower.endsWith("at") || lower.endsWith("on")
                || lower.endsWith("time");
    }

    private static JSONObject parse(@Nullable String json) {
        if (json == null) {
            return new JSONObject();
        }
        try {
            return new JSONObject(json);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }
}
