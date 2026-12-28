package com.example.expensemate.assistant;

import com.example.expensemate.data.Account;
import com.example.expensemate.data.Category;
import com.example.expensemate.data.CategorySum;
import com.example.expensemate.data.SummaryTotals;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.TransactionKeys;
import com.example.expensemate.domain.Services;
import com.example.expensemate.domain.TransactionQuery;
import com.example.expensemate.util.Money;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * What a linked AI assistant can do here. Requests come from outside the phone, so everything in them is checked
 * again even though the relay has a schema for them.
 *
 * <p>Message text never leaves the phone. A captured transaction's description is the message itself, so
 * descriptions go out only for transactions entered by hand; see {@link #note}.
 */
public final class AssistantTools {
    public static final String LIST_TRANSACTIONS = "list_transactions";
    public static final String SPENDING_SUMMARY = "get_spending_summary";
    public static final String ADD_TRANSACTION = "add_transaction";

    static final int MAX_ROWS = 50;
    private static final int DEFAULT_ROWS = 20;
    private static final int DEFAULT_DAYS = 30;
    private static final int MAX_TEXT = 200;
    private static final double MAX_AMOUNT = 1e12;

    private final Services services;
    private final Clock clock;

    public AssistantTools(Services services) {
        this(services, Clock.systemDefaultZone());
    }

    AssistantTools(Services services, Clock clock) {
        this.services = services;
        this.clock = clock;
    }

    /** Runs one tool. Blocks, so not for the main thread. */
    public ToolResult run(String tool, JSONObject arguments) {
        try {
            switch (tool) {
                case LIST_TRANSACTIONS:
                    return listTransactions(arguments);
                case SPENDING_SUMMARY:
                    return spendingSummary(arguments);
                case ADD_TRANSACTION:
                    return addTransaction(arguments);
                default:
                    return ToolResult.error("This version of Expense Mate has no tool called " + tool);
            }
        } catch (BadRequest e) {
            return ToolResult.error(e.getMessage());
        } catch (Exception e) {
            // The message could quote data, so only the kind of failure goes out
            return ToolResult.error("Expense Mate could not do this (" + e.getClass().getSimpleName() + ")");
        }
    }

    /****************************************************************************************************/
    // Tools

    private ToolResult listTransactions(JSONObject arguments) throws Exception {
        LocalDate today = LocalDate.now(clock);
        LocalDate to = date(arguments, "to", today);
        LocalDate from = date(arguments, "from", to.minusDays(DEFAULT_DAYS));
        checkOrder(from, to);
        List<Account> accounts = services.accounts().findAll();
        String category = text(arguments, "category");
        String search = text(arguments, "search");
        String type = text(arguments, "type");
        String account = text(arguments, "account");
        int limit = wholeNumber(arguments, "limit", DEFAULT_ROWS, 1, MAX_ROWS);
        int offset = wholeNumber(arguments, "offset", 0, 0, Integer.MAX_VALUE);

        TransactionQuery query = new TransactionQuery();
        query.fromMillis = startOf(from);
        query.toMillis = startOf(to.plusDays(1)) - 1;
        query.transactionType = type != null ? transactionType(type) : null;
        query.category = category != null ? findCategory(category, query.transactionType) : null;
        query.accountId = account != null ? findAccount(accounts, account).getId() : null;

        Map<Long, String> accountNames = new HashMap<>();
        for (Account each : accounts) {
            accountNames.put(each.getId(), each.getName());
        }
        // Not query.search: that looks inside message text, and what matched would give the text away
        List<Transaction> found = new ArrayList<>();
        for (Transaction row : LiveReads.first(services.transactions().find(query))) {
            if (search == null || matches(row, search)) {
                found.add(row);
            }
        }
        JSONArray rows = new JSONArray();
        for (int i = offset; i < found.size() && rows.length() < limit; i++) {
            rows.put(describe(found.get(i), accountNames));
        }
        JSONObject body = new JSONObject()
                .put("from", from.toString())
                .put("to", to.toString())
                .put("total_matching", found.size())
                .put("transactions", rows);
        if (offset + rows.length() < found.size()) {
            body.put("next_offset", offset + rows.length());
        }
        return ToolResult.ok(body, "Read " + rows.length() + (rows.length() == 1 ? " transaction" : " transactions"));
    }

    private ToolResult spendingSummary(JSONObject arguments) throws Exception {
        LocalDate today = LocalDate.now(clock);
        LocalDate to = date(arguments, "to", today);
        LocalDate from = date(arguments, "from", to.withDayOfMonth(1));
        checkOrder(from, to);
        Date start = new Date(startOf(from));
        Date end = new Date(startOf(to.plusDays(1)));

        JSONArray currencies = new JSONArray();
        for (SummaryTotals totals : LiveReads.first(services.transactions().summary(start, end, null, null))) {
            currencies.put(new JSONObject()
                    .put("currency", totals.currency)
                    .put("spent", totals.expense)
                    .put("income", totals.income)
                    .put("spent_by_category", categories("DEBIT", totals.currency, start, end))
                    .put("income_by_category", categories("CREDIT", totals.currency, start, end)));
        }
        JSONObject body = new JSONObject()
                .put("from", from.toString())
                .put("to", to.toString())
                .put("by_currency", currencies)
                .put("leaves_out", "Transfers, and transactions the user excluded from summaries");
        return ToolResult.ok(body, "Read your spending summary");
    }

    private JSONArray categories(String type, String currency, Date start, Date end) throws Exception {
        JSONArray result = new JSONArray();
        for (CategorySum sum : LiveReads.first(services.transactions()
                .categoryTotals(type, currency, start, end, null, null))) {
            result.put(new JSONObject().put("category", sum.getCategory()).put("total", sum.getTotal()));
        }
        return result;
    }

    private ToolResult addTransaction(JSONObject arguments) throws Exception {
        double amount = arguments.optDouble("amount", Double.NaN);
        if (Double.isNaN(amount) || amount <= 0 || amount > MAX_AMOUNT) {
            throw new BadRequest("amount must be a number above zero");
        }
        String type = text(arguments, "type");
        if (type == null) {
            throw new BadRequest("type is needed: expense or income");
        }
        String transactionType = transactionType(type);
        String category = text(arguments, "category");
        if (category == null) {
            throw new BadRequest("category is needed. " + choices(transactionType));
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate day = date(arguments, "date", today);
        // Today's goes in at this moment; another day's in the middle of it, as its time is not known
        LocalDateTime at = day.equals(today) ? LocalDateTime.now(clock) : day.atTime(LocalTime.NOON);
        List<Account> accounts = services.accounts().findAll();
        String account = text(arguments, "account");

        Transaction row = new Transaction();
        row.setAmount(amount);
        row.setTransactionType(transactionType);
        row.setCategory(findCategory(category, transactionType));
        row.setDate(new Date(at.atZone(zone()).toInstant().toEpochMilli()));
        row.setReceiverName(orEmpty(text(arguments, "counterparty")));
        row.setDescription(orEmpty(text(arguments, "note")));
        if (account != null) {
            row.setAccountId(findAccount(accounts, account).getId());
        }
        // The rules fill in the default fund and account, and the currency that account holds
        services.transactions().add(row).get(20, TimeUnit.SECONDS);

        Map<Long, String> accountNames = new HashMap<>();
        for (Account each : accounts) {
            accountNames.put(each.getId(), each.getName());
        }
        JSONObject body = new JSONObject().put("added", describe(row, accountNames));
        return ToolResult.ok(body, "Added " + Money.format(amount, row.getCurrency()) + " to " + row.getCategory());
    }

    /****************************************************************************************************/
    // What goes out

    private JSONObject describe(Transaction row, Map<Long, String> accountNames) throws JSONException {
        JSONObject json = new JSONObject()
                .put("id", row.getId())
                .put("date", row.getDate().toInstant().atZone(zone()).toLocalDate().toString())
                .put("amount", row.getAmount())
                .put("currency", row.getCurrency())
                .put("type", row.getTransferGroupId() != null ? "transfer" : typeName(row.getTransactionType()))
                .put("category", row.getCategory())
                .put("counterparty", orEmpty(row.getReceiverName()))
                .put("account", orEmpty(accountNames.get(row.getAccountId())));
        if (row.getTransferGroupId() != null) {
            json.put("direction", "DEBIT".equals(row.getTransactionType()) ? "out" : "in");
        }
        if (row.isExcludedFromSummary()) {
            json.put("excluded_from_summary", true);
        }
        String note = note(row);
        if (!note.isEmpty()) {
            json.put("note", note);
        }
        return json;
    }

    /**
     * The description, if someone typed it. A row that shows any sign of a message behind it has none here, and
     * neither does a transfer, whose sides can carry a note copied from a captured payment.
     */
    static String note(Transaction row) {
        boolean fromMessage = TransactionKeys.hasMessageText(row.getSmsBody()) || row.getSmsSender() != null
                || row.getSmsHash() != null || row.getSource() != null || row.getDedupKey() != null
                || row.getMatchKey() != null || row.getMessageTime() != null || row.getAlsoSeenVia() != null;
        return fromMessage || row.getTransferGroupId() != null ? "" : orEmpty(row.getDescription());
    }

    private static boolean matches(Transaction row, String search) {
        String wanted = search.toLowerCase(Locale.ROOT);
        return orEmpty(row.getReceiverName()).toLowerCase(Locale.ROOT).contains(wanted)
                || orEmpty(row.getCategory()).toLowerCase(Locale.ROOT).contains(wanted)
                || note(row).toLowerCase(Locale.ROOT).contains(wanted);
    }

    private static String typeName(String transactionType) {
        return "CREDIT".equals(transactionType) ? "income" : "expense";
    }

    /****************************************************************************************************/
    // What comes in

    /** The request cannot be done as asked; the message says how to put it right. */
    private static final class BadRequest extends Exception {
        BadRequest(String message) {
            super(message);
        }
    }

    private static String transactionType(String type) throws BadRequest {
        switch (type.toLowerCase(Locale.ROOT)) {
            case "expense":
                return "DEBIT";
            case "income":
                return "CREDIT";
            default:
                throw new BadRequest("type must be expense or income");
        }
    }

    /** The category's own spelling. A null type looks among both kinds. */
    private String findCategory(String name, String transactionType) throws Exception {
        for (Category category : categoriesFor(transactionType)) {
            if (category.getName().equalsIgnoreCase(name)) {
                return category.getName();
            }
        }
        throw new BadRequest("There is no category called \"" + name + "\". " + choices(transactionType));
    }

    private List<Category> categoriesFor(String transactionType) throws Exception {
        return LiveReads.first(transactionType == null ? services.categories().categories()
                : services.categories().byType("CREDIT".equals(transactionType) ? "INCOME" : "EXPENSE"));
    }

    private String choices(String transactionType) throws Exception {
        List<String> names = new ArrayList<>();
        for (Category category : categoriesFor(transactionType)) {
            if (!names.contains(category.getName())) {
                names.add(category.getName());
            }
        }
        return "Choose one of: " + String.join(", ", names);
    }

    private static Account findAccount(List<Account> accounts, String name) throws BadRequest {
        Account found = null;
        List<String> names = new ArrayList<>();
        for (Account account : accounts) {
            names.add(account.getName());
            if (name.equalsIgnoreCase(account.getName())) {
                if (found != null) {
                    throw new BadRequest("More than one account is called \"" + name + "\"");
                }
                found = account;
            }
        }
        if (found == null) {
            throw new BadRequest("There is no account called \"" + name + "\". Choose one of: "
                    + String.join(", ", names));
        }
        return found;
    }

    /** Trimmed, or null when it is missing or blank. */
    private static String text(JSONObject arguments, String key) throws BadRequest {
        if (arguments.isNull(key)) {
            return null;
        }
        String value = arguments.optString(key).trim();
        if (value.length() > MAX_TEXT) {
            throw new BadRequest(key + " can be at most " + MAX_TEXT + " characters");
        }
        return value.isEmpty() ? null : value;
    }

    private static LocalDate date(JSONObject arguments, String key, LocalDate missing) throws BadRequest {
        String value = text(arguments, key);
        if (value == null) {
            return missing;
        }
        LocalDate date;
        try {
            date = LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new BadRequest(key + " must be a date like 2026-12-28");
        }
        if (date.getYear() < 1970 || date.getYear() > 2200) {
            throw new BadRequest(key + " is too far away");
        }
        return date;
    }

    private static void checkOrder(LocalDate from, LocalDate to) throws BadRequest {
        if (from.isAfter(to)) {
            throw new BadRequest("from must not be after to");
        }
    }

    private static int wholeNumber(JSONObject arguments, String key, int missing, int least, int most)
            throws BadRequest {
        if (arguments.isNull(key)) {
            return missing;
        }
        double value = arguments.optDouble(key, Double.NaN);
        if (value != Math.rint(value) || value < least || value > most) {
            throw new BadRequest(key + " must be a whole number from " + least
                    + (most == Integer.MAX_VALUE ? " up" : " to " + most));
        }
        return (int) value;
    }

    private long startOf(LocalDate day) {
        return day.atStartOfDay(zone()).toInstant().toEpochMilli();
    }

    private ZoneId zone() {
        return clock.getZone();
    }

    private static String orEmpty(String text) {
        return text != null ? text : "";
    }
}
