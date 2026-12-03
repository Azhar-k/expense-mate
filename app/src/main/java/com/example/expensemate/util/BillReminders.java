package com.example.expensemate.util;

import com.example.expensemate.data.RecurringPayment;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * Which bills to remind about on a given day: one still owed that is due in {@code daysAhead} days,
 * due today, or overdue. Overdue bills are reminded every day until paid or skipped, going back
 * {@value Bills#LOOK_BACK_MONTHS} months. Fund top-ups are moves of your own money, so they get none.
 */
public final class BillReminders {
    public enum Kind { AHEAD, TODAY, OVERDUE }

    private BillReminders() {
    }

    public static final class Reminder {
        public final RecurringPayment bill;
        public final int period;
        public final Kind kind;
        public final int days; // Until the due date; negative once it has passed
        public final int monthsOverdue; // How many months of this bill are overdue, for OVERDUE
        private final int day; // The day the reminder is for, as yyyyMMdd

        Reminder(RecurringPayment bill, int period, Kind kind, int days, int monthsOverdue, int day) {
            this.bill = bill;
            this.period = period;
            this.kind = kind;
            this.days = days;
            this.monthsOverdue = monthsOverdue;
            this.day = day;
        }

        /**
         * Tells one reminder from another, so the same one is not sent twice. Overdue ones carry the
         * day too, so they come back each morning.
         */
        public String key() {
            String key = bill.getId() + ":" + period + ":" + kind;
            return kind == Kind.OVERDUE ? key + ":" + day : key;
        }
    }

    /** The day as yyyyMMdd. */
    public static int dayOf(Calendar day) {
        return day.get(Calendar.YEAR) * 10000 + (day.get(Calendar.MONTH) + 1) * 100 + day.get(Calendar.DAY_OF_MONTH);
    }

    /** At most one reminder per bill: its oldest overdue month if any, else one coming due. */
    public static List<Reminder> on(List<RecurringPayment> bills, BillLedger ledger, Calendar today, int daysAhead) {
        List<Reminder> reminders = new ArrayList<>();
        int current = Periods.of(today);
        int day = dayOf(today);
        for (RecurringPayment bill : bills) {
            if (Bills.isTransfer(bill)) {
                continue;
            }
            int oldestLate = 0;
            int monthsOverdue = 0;
            for (int back = Bills.LOOK_BACK_MONTHS; back >= 0; back--) {
                int period = Periods.plus(current, -back);
                if (Bills.statusOf(bill, ledger, period, today) == Bills.Status.LATE) {
                    monthsOverdue++;
                    if (oldestLate == 0) {
                        oldestLate = period;
                    }
                }
            }
            if (oldestLate != 0) {
                reminders.add(new Reminder(bill, oldestLate, Kind.OVERDUE,
                        Bills.daysUntilDue(bill, oldestLate, today), monthsOverdue, day));
                continue;
            }
            // A due date a few days off can sit in next month
            for (int period = current; period <= Periods.plus(current, 1); period = Periods.plus(period, 1)) {
                if (!Bills.isOwed(Bills.statusOf(bill, ledger, period, today))) {
                    continue;
                }
                int days = Bills.daysUntilDue(bill, period, today);
                Kind kind = days == 0 ? Kind.TODAY : daysAhead > 0 && days == daysAhead ? Kind.AHEAD : null;
                if (kind != null) {
                    reminders.add(new Reminder(bill, period, kind, days, 0, day));
                    break;
                }
            }
        }
        return reminders;
    }

    /** "Rent is due in 3 days", "Rent is due today", "Rent was due yesterday" or "Rent is 5 days overdue". */
    public static String title(Reminder reminder) {
        String name = reminder.bill.getName();
        switch (reminder.kind) {
            case TODAY:
                return name + " is due today";
            case OVERDUE:
                return reminder.days == -1 ? name + " was due yesterday"
                        : name + " is " + -reminder.days + " days overdue";
            default:
                return name + " is due " + (reminder.days == 1 ? "tomorrow" : "in " + reminder.days + " days");
        }
    }
}
