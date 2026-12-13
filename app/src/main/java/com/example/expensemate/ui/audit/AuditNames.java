package com.example.expensemate.ui.audit;

import androidx.annotation.Nullable;

import com.example.expensemate.data.Account;
import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.data.Category;
import com.example.expensemate.data.Fund;
import com.example.expensemate.data.LoanSummary;
import com.example.expensemate.data.RecurringPayment;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.ui.common.TransactionText;
import com.example.expensemate.util.Dates;
import com.example.expensemate.util.Money;
import com.example.expensemate.util.Periods;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Names for the rows the audit log points at, so a change reads "Changed transaction: Cafe · −₹120 · 5 Nov 2026"
 * and "Fund: Daily → Travel" rather than ids. Rows that still exist are named from the database; deleted ones from
 * the values their own add or delete recorded. Ids nothing can name stay ids.
 */
public class AuditNames {
    // Keyed by table, then row id; ids of different tables can be equal
    private final Map<String, Map<String, String>> current = new HashMap<>();
    private final Map<String, Map<String, JSONObject>> recorded = new HashMap<>();

    public void setTransactions(List<Transaction> transactions) {
        Map<String, String> names = new HashMap<>();
        for (Transaction transaction : transactions) {
            names.put(String.valueOf(transaction.getId()), transaction(transaction));
        }
        current.put("transactions", names);
    }

    public void setAccounts(List<Account> accounts) {
        Map<String, String> names = new HashMap<>();
        for (Account account : accounts) {
            names.put(String.valueOf(account.getId()), account.getName());
        }
        current.put("accounts", names);
    }

    public void setFunds(List<Fund> funds) {
        Map<String, String> names = new HashMap<>();
        for (Fund fund : funds) {
            names.put(String.valueOf(fund.getId()), fund.getName());
        }
        current.put("funds", names);
    }

    public void setCategories(List<Category> categories) {
        Map<String, String> names = new HashMap<>();
        for (Category category : categories) {
            names.put(String.valueOf(category.getId()), category.getName());
        }
        current.put("categories", names);
    }

    public void setBills(List<RecurringPayment> bills) {
        Map<String, String> names = new HashMap<>();
        for (RecurringPayment bill : bills) {
            names.put(String.valueOf(bill.getId()), bill.getName());
        }
        current.put("recurring_payments", names);
    }

    public void setLoans(List<LoanSummary> loans) {
        Map<String, String> names = new HashMap<>();
        for (LoanSummary summary : loans) {
            names.put(String.valueOf(summary.loan.getId()),
                    summary.loan.getPerson() + " · " + Money.format(summary.loan.getAmount(), summary.loan.getCurrency()));
        }
        current.put("loans", names);
    }

    /** Remembers what each added or deleted row was, for naming it once it is gone. */
    public void learn(List<AuditEntry> entries) {
        recorded.clear();
        for (AuditEntry entry : entries) {
            String values = AuditEntry.INSERT.equals(entry.getAction()) ? entry.getNewValues()
                    : AuditEntry.DELETE.equals(entry.getAction()) ? entry.getOldValues() : null;
            if (values != null) {
                recorded.computeIfAbsent(entry.getTableName(), t -> new HashMap<>())
                        .put(entry.getRowKey(), parse(values));
            }
        }
    }

    /** The row's name, or null when nothing names it. */
    @Nullable
    public String row(String table, String rowKey) {
        Map<String, String> names = current.get(table);
        String name = names != null ? names.get(rowKey) : null;
        if (name == null) {
            // Named when asked, as the names its columns point at may have arrived since
            Map<String, JSONObject> rows = recorded.get(table);
            JSONObject values = rows != null ? rows.get(rowKey) : null;
            name = values != null ? fromRow(table, values) : null;
        }
        return name;
    }

    /** A name from a row's recorded columns, with the names of what they point at. */
    @Nullable
    public String fromRow(String table, JSONObject row) {
        String name = fromValues(table, row);
        if ("bill_payments".equals(table)) {
            String bill = reference("billId", row.opt("billId"));
            if (bill != null) {
                name = name != null ? bill + " · " + name : bill;
            }
        }
        return name;
    }

    /** The name a column's id points to, such as a fund's for fundId, or null when it is not an id or unknown. */
    @Nullable
    public String reference(String column, Object value) {
        String table = referencedTable(column);
        if (table == null || !(value instanceof Number)) {
            return null;
        }
        return row(table, String.valueOf(((Number) value).longValue()));
    }

    @Nullable
    static String referencedTable(String column) {
        switch (column) {
            case "fundId":
            case "fromFundId":
            case "toFundId":
                return "funds";
            case "accountId":
                return "accounts";
            case "linkedRecurringPaymentId":
            case "billId":
                return "recurring_payments";
            case "loanId":
                return "loans";
            case "transactionId":
                return "transactions";
            default:
                return null;
        }
    }

    /** "Cafe · −₹120 · 5 Nov 2026". */
    static String transaction(Transaction transaction) {
        String amount = "CREDIT".equals(transaction.getTransactionType())
                ? Money.credit(transaction.getAmount(), transaction.getCurrency())
                : Money.debit(transaction.getAmount(), transaction.getCurrency());
        String name = TransactionText.title(transaction) + " · " + amount;
        return transaction.getDate() != null
                ? name + " · " + Dates.format(Dates.DAY_MONTH_YEAR, transaction.getDate()) : name;
    }

    /** A name from a row's recorded columns, the way the screens would name it. */
    @Nullable
    static String fromValues(String table, JSONObject row) {
        if ("transactions".equals(table)) {
            String title = firstText(row, "receiverName", "description", "category");
            if (title == null) {
                return null;
            }
            if (row.opt("amount") instanceof Number) {
                double amount = ((Number) row.opt("amount")).doubleValue();
                String currency = text(row, "currency");
                if (currency != null) {
                    title += " · " + ("CREDIT".equals(text(row, "transactionType"))
                            ? Money.credit(amount, currency) : Money.debit(amount, currency));
                }
            }
            if (row.opt("date") instanceof Number) {
                title += " · " + Dates.format(Dates.DAY_MONTH_YEAR,
                        new java.util.Date(((Number) row.opt("date")).longValue()));
            }
            return title;
        }
        if ("loans".equals(table)) {
            return firstText(row, "person");
        }
        if ("bill_payments".equals(table)) {
            // The month; fromRow puts the bill's name, which needs the database, before it
            return row.opt("period") instanceof Number
                    ? Periods.name(((Number) row.opt("period")).intValue()) : null;
        }
        if ("receipts".equals(table)) {
            return firstText(row, "displayName");
        }
        if ("message_patterns".equals(table)) {
            return firstText(row, "name", "counterparty");
        }
        return firstText(row, "name", "category");
    }

    @Nullable
    private static String firstText(JSONObject row, String... columns) {
        for (String column : columns) {
            String value = text(row, column);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    @Nullable
    private static String text(JSONObject row, String column) {
        Object value = row.opt(column);
        if (value == null || value == JSONObject.NULL) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    static JSONObject parse(@Nullable String json) {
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
