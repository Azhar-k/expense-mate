package com.example.expensemate.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.example.expensemate.data.BillPayment;
import com.example.expensemate.data.RecurringPayment;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;

public class BillRemindersTest {
    private static final Calendar TODAY = new GregorianCalendar(2026, Calendar.OCTOBER, 12, 9, 0);
    private static final Date FAR_FUTURE = new GregorianCalendar(2030, Calendar.JANUARY, 1).getTime();
    private static long nextId = 1;

    private static RecurringPayment bill(String name, int dueDay) {
        return bill(name, dueDay, 202610);
    }

    private static RecurringPayment bill(String name, int dueDay, int startPeriod) {
        RecurringPayment bill = new RecurringPayment(name, 100, dueDay, FAR_FUTURE);
        bill.setId(nextId++);
        bill.setStartPeriod(startPeriod);
        return bill;
    }

    private static List<BillReminders.Reminder> on(BillLedger ledger, RecurringPayment... bills) {
        return BillReminders.on(Arrays.asList(bills), ledger, TODAY, 3);
    }

    @Test
    public void remindsAheadOnTheDayAndWhileOverdue() {
        List<BillReminders.Reminder> reminders = on(BillLedger.EMPTY,
                bill("Ahead", 15), bill("Today", 12), bill("Late", 11), bill("Not yet", 16), bill("Long late", 5));
        assertEquals(4, reminders.size());
        assertEquals(BillReminders.Kind.AHEAD, reminders.get(0).kind);
        assertEquals("Ahead is due in 3 days", BillReminders.title(reminders.get(0)));
        assertEquals("Today is due today", BillReminders.title(reminders.get(1)));
        assertEquals("Late was due yesterday", BillReminders.title(reminders.get(2)));
        assertEquals(BillReminders.Kind.OVERDUE, reminders.get(3).kind);
        assertEquals("Long late is 7 days overdue", BillReminders.title(reminders.get(3)));
    }

    @Test
    public void anOverdueBillIsRemindedOnceForItsOldestUnpaidMonth() {
        RecurringPayment rent = bill("Rent", 12, 202608); // August and September unpaid, October due today
        List<BillReminders.Reminder> reminders = on(BillLedger.EMPTY, rent);
        assertEquals(1, reminders.size());
        assertEquals(BillReminders.Kind.OVERDUE, reminders.get(0).kind);
        assertEquals(202608, reminders.get(0).period);
        assertEquals(2, reminders.get(0).monthsOverdue);
    }

    @Test
    public void overdueRemindersComeBackEachDay() {
        RecurringPayment rent = bill("Rent", 5);
        Calendar tomorrow = (Calendar) TODAY.clone();
        tomorrow.add(Calendar.DAY_OF_MONTH, 1);
        String todayKey = on(BillLedger.EMPTY, rent).get(0).key();
        String tomorrowKey = BillReminders.on(Collections.singletonList(rent), BillLedger.EMPTY, tomorrow, 3).get(0)
                .key();
        assertNotEquals(todayKey, tomorrowKey);
    }

    @Test
    public void paidSkippedAndTopUpsGetNone() {
        RecurringPayment paid = bill("Paid", 12);
        RecurringPayment skipped = bill("Skipped", 5);
        RecurringPayment topUp = bill("Savings", 5);
        topUp.setFromFundId(1L);
        topUp.setToFundId(2L);
        BillLedger ledger = BillLedger.of(Arrays.asList(
                BillPayment.paid(paid, 202610, new Date(), null), BillPayment.skipped(skipped, 202610)));
        assertTrue(on(ledger, paid, skipped, topUp).isEmpty());
    }

    @Test
    public void aDueDateEarlyNextMonthIsRemindedThisMonth() {
        Calendar endOfMonth = new GregorianCalendar(2026, Calendar.OCTOBER, 30, 9, 0);
        RecurringPayment rent = bill("Rent", 2);
        List<BillReminders.Reminder> reminders = BillReminders.on(Collections.singletonList(rent),
                BillLedger.of(Collections.singletonList(BillPayment.paid(rent, 202610, new Date(), null))),
                endOfMonth, 3);
        assertEquals(1, reminders.size());
        assertEquals(BillReminders.Kind.AHEAD, reminders.get(0).kind);
        assertEquals(202611, reminders.get(0).period);
    }

    @Test
    public void onlyOnTheDueDayWhenNoDaysAhead() {
        assertTrue(BillReminders.on(Collections.singletonList(bill("Ahead", 15)), BillLedger.EMPTY, TODAY, 0)
                .isEmpty());
    }
}
