package com.example.expensemate.util;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DatesTest {
    private Locale original;
    private Date fourthOfDecember;

    @Before
    public void setUp() {
        original = Locale.getDefault();
        Calendar day = Calendar.getInstance();
        day.clear();
        day.set(2026, Calendar.DECEMBER, 4, 14, 5);
        fourthOfDecember = day.getTime();
    }

    @After
    public void tearDown() {
        Locale.setDefault(original);
    }

    @Test
    public void dayAndMonthFollowThePhonesOrder() {
        Locale.setDefault(new Locale("en", "IN"));
        assertEquals("4 Dec", Dates.format(Dates.DAY_MONTH, fourthOfDecember));
        Locale.setDefault(Locale.US);
        assertEquals("Dec 4", Dates.format(Dates.DAY_MONTH, fourthOfDecember));
    }

    @Test
    public void aMonthAndYearUseTheNominative() {
        Locale.setDefault(new Locale("ru", "RU"));
        // Not "декабря", which is what "MMMM yyyy" gave; the space before г. is a narrow no-break one
        assertEquals("декабрь 2026 г.",
                Dates.format(Dates.MONTH_YEAR, fourthOfDecember).replaceAll("[  ]", " "));
        assertEquals("декабрь", Dates.format(Dates.MONTH, fourthOfDecember));
    }

    @Test
    public void timesStayOnTheTwentyFourHourClock() {
        Locale.setDefault(Locale.US);
        assertEquals("Dec 4, 2026, 14:05", Dates.withTime(Dates.DAY_MONTH_YEAR).format(fourthOfDecember));
    }

    @Test
    public void withoutAndroidTheOldPatternsAreUsed() {
        assertEquals("d MMM", Dates.fallback(Dates.DAY_MONTH));
        assertEquals("LLLL yyyy", Dates.fallback(Dates.MONTH_YEAR));
    }
}
