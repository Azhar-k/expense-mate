package com.example.expensemate.ui.loans;

import com.example.expensemate.data.LoanSummary;
import com.example.expensemate.util.Dates;
import com.example.expensemate.util.Money;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** How a loan's progress reads in lists and sheets. */
public final class LoanText {
    private LoanText() {
    }

    public static String date(Date date) {
        return date == null ? "" : Dates.format(Dates.DAY_MONTH_YEAR).format(date);
    }

    public static String statusLine(LoanSummary summary) {
        String lent = "lent " + date(summary.loan.getDate());
        if (summary.isCompleted()) {
            Date completed = summary.completedDate();
            if (!summary.isFullyReturned()) {
                // Closed by hand with part of it, or none of it, back
                return "Marked returned" + (completed != null ? " " + date(completed) : "") + " · "
                        + Money.format(summary.returned, summary.loan.getCurrency()) + " of " + Money.format(summary.loan.getAmount(), summary.loan.getCurrency()) + " back";
            }
            return (completed != null ? "Returned " + date(completed) : "Returned") + " · " + lent;
        }
        if (summary.returned > 0) {
            return Money.format(summary.returned, summary.loan.getCurrency()) + " of " + Money.format(summary.loan.getAmount(), summary.loan.getCurrency()) + " back · " + lent;
        }
        return capitalise(lent);
    }

    public static int progress(LoanSummary summary) {
        double amount = summary.loan.getAmount();
        return amount > 0 ? (int) Math.min(100, Math.round(summary.returned * 100 / amount)) : 100;
    }

    /** What an open loan is listed as when picking which one a return pays back. */
    public static String pickerLine(LoanSummary summary) {
        return summary.loan.getPerson() + " · " + Money.format(summary.outstanding(), summary.loan.getCurrency()) + " to get back";
    }

    private static String capitalise(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
