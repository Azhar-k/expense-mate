package com.example.expensemate.util;

import com.example.expensemate.data.Transaction;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every transaction as a CSV file that a spreadsheet opens, so people can take their data elsewhere.
 * Dates are ISO and amounts use a point, whatever the phone's language, so any tool reads them the same.
 */
public final class CsvExport {
    static final String[] HEADER = { "Date", "Type", "Amount", "Currency", "Category", "Counterparty",
            "Description", "Account", "Fund", "Transfer", "Left out of totals", "Needs review", "Message" };
    // Lets Excel see the file is UTF-8, so ₹ and names in other scripts come through
    private static final String BOM = "﻿";

    private CsvExport() {
    }

    public static String build(List<Transaction> transactions, Map<Long, String> accountNames,
            Map<Long, String> fundNames) {
        SimpleDateFormat date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT);
        StringBuilder csv = new StringBuilder(BOM);
        row(csv, HEADER);
        for (Transaction t : transactions) {
            row(csv, new String[] {
                    t.getDate() != null ? date.format(t.getDate()) : "",
                    "CREDIT".equals(t.getTransactionType()) ? "Credit" : "Debit",
                    BigDecimal.valueOf(t.getAmount()).stripTrailingZeros().toPlainString(),
                    t.getCurrency(),
                    t.getCategory(),
                    t.getReceiverName(),
                    t.getDescription(),
                    t.getAccountId() != null ? accountNames.get(t.getAccountId()) : null,
                    t.getFundId() != null ? fundNames.get(t.getFundId()) : null,
                    t.getTransferGroupId() != null ? "Yes" : "No",
                    t.isExcludedFromSummary() ? "Yes" : "No",
                    t.isNeedsReview() ? "Yes" : "No",
                    t.getSmsBody(),
            });
        }
        return csv.toString();
    }

    private static void row(StringBuilder csv, String[] cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                csv.append(',');
            }
            csv.append(cell(cells[i], i == 2));
        }
        csv.append("\r\n");
    }

    static String cell(String value, boolean number) {
        if (value == null) {
            return "";
        }
        String text = value;
        // A spreadsheet would run a merchant name such as "=HYPERLINK(...)" as a formula
        if (!number && !text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            text = "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
