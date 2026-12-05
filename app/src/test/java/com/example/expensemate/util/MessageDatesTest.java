package com.example.expensemate.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Calendar;
import java.util.Date;

/** When a pasted message says the money moved. */
public class MessageDatesTest {
    // 5 Dec 2026, 18:00 local time
    private static final Date NOW = at(2026, 12, 5, 18, 0, 0);

    private static Date at(int year, int month, int day, int hour, int minute, int second) {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(year, month - 1, day, hour, minute, second);
        return calendar.getTime();
    }

    @Test
    public void namedMonthWithShortYear_isNoonWhenNoTime() {
        assertEquals(at(2026, 10, 3, 12, 0, 0), MessageDates.find(
                "Rs 1,23,000.00 spent on ICICI Bank Card XX3333 on 03-Oct-26 at TEST HOSPITAL. "
                        + "Avl Lmt: Rs 2,00,000.00.", NOW));
    }

    @Test
    public void isoDateJoinedToItsTime() {
        assertEquals(at(2026, 10, 31, 9, 35, 42), MessageDates.find(
                "Spent Rs.250.50 On HDFC Bank Card 1111 At TESTSHOP10580 On 2026-10-31:09:35:42.", NOW));
    }

    @Test
    public void dayFirstNumericDateWithTwelveHourTime() {
        assertEquals(at(2026, 12, 4, 22, 15, 0), MessageDates.find(
                "INR 500.00 debited from A/c XX12 on 04/12/2026 10:15 PM. Avl Bal INR 9,000.00", NOW));
    }

    @Test
    public void timeWithoutLeadingZeros() {
        assertEquals(at(2026, 12, 1, 9, 5, 0), MessageDates.find(
                "Rs.120.00 spent from Pluxee Meal Card wallet at CAFE on 01-12-2026 9:5", NOW));
    }

    @Test
    public void dayAndMonthOnly_isTheLastTimeThatDayCameRound() {
        assertEquals(at(2026, 12, 2, 12, 0, 0), MessageDates.find("Rs 300 credited on 2 Dec to a/c XX9", NOW));
        assertEquals(at(2025, 12, 28, 12, 0, 0), MessageDates.find("Rs 300 credited on 28 Dec to a/c XX9", NOW));
    }

    @Test
    public void laterToday_isNow() {
        assertEquals(NOW, MessageDates.find("Rs 300 debited on 05-12-26 at 23:10", NOW));
    }

    @Test
    public void noDate() {
        assertNull(MessageDates.find("Rs.500 debited from a/c XX12 to SWIGGY. Avl Bal Rs 1,000.50", NOW));
        assertNull(MessageDates.find(null, NOW));
    }

    @Test
    public void datesThatCannotBeThePayment() {
        assertNull(MessageDates.find("Rs 300 debited on 05-12-2028", NOW));
        assertNull(MessageDates.find("Rs 300 debited on 05-12-2024", NOW));
        assertNull(MessageDates.find("Rs 300 debited on 31-04-2026", NOW));
    }

    @Test
    public void amountsAndBalancesAreNotDates() {
        assertNull(MessageDates.find("Rs 1.20.30 sent. Bal 12,03,2026.00", NOW));
    }
}
