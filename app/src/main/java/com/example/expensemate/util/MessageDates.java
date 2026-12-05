package com.example.expensemate.util;

import androidx.annotation.Nullable;

import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds when a bank message says the money moved. A pasted message has no time of its own, and
 * people often paste one from days ago, so the date written in it is better than today's.
 * Numeric dates are read day first, as Indian banks write them.
 */
public final class MessageDates {
    private static final String MONTHS = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec";
    private static final Pattern ISO = Pattern.compile("(?<!\\d)(\\d{4})-(\\d{1,2})-(\\d{1,2})(?!\\d)");
    private static final Pattern NUMERIC = Pattern.compile(
            "(?<![\\d.,])(\\d{1,2})([-/.])(\\d{1,2})\\2(\\d{4}|\\d{2})(?![\\d,]|\\.\\d)");
    private static final Pattern NAMED = Pattern.compile(
            "(?<!\\d)(\\d{1,2})(?:st|nd|rd|th)?[-\\s/]?(" + MONTHS + ")[a-z]*\\.?(?:[-\\s/,]+(\\d{4}|\\d{2}))?(?![\\d:])",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TIME = Pattern.compile(
            "(?<![\\d.])(\\d{1,2}):(\\d{1,2})(?::(\\d{1,2}))?(?:\\s*([ap])\\.?m\\.?)?(?![\\d])",
            Pattern.CASE_INSENSITIVE);

    /** A date further back than this is more likely a due date or a typo than when it was paid. */
    private static final long OLDEST_MS = 400L * 24 * 60 * 60 * 1000;
    private static final long SLACK_MS = 24L * 60 * 60 * 1000;

    private MessageDates() {
    }

    /**
     * @return when the message says it happened, with its time if it gives one and noon if not,
     * or null when it names no date that could be a payment's
     */
    @Nullable
    public static Date find(@Nullable String body, Date now) {
        if (body == null) {
            return null;
        }
        Calendar day = firstDate(body, now);
        if (day == null) {
            return null;
        }
        if (!applyTime(body, day)) {
            day.set(Calendar.HOUR_OF_DAY, 12);
        }
        long when = day.getTimeInMillis();
        if (when > now.getTime() + SLACK_MS || when < now.getTime() - OLDEST_MS) {
            return null;
        }
        // Today's date with no time, or a time still to come, would sit ahead of now
        return when > now.getTime() ? now : day.getTime();
    }

    @Nullable
    private static Calendar firstDate(String body, Date now) {
        Calendar best = null;
        int bestAt = Integer.MAX_VALUE;

        Matcher iso = ISO.matcher(body);
        if (iso.find()) {
            Calendar day = day(Integer.parseInt(iso.group(3)), Integer.parseInt(iso.group(2)),
                    Integer.parseInt(iso.group(1)), now);
            if (day != null) {
                best = day;
                bestAt = iso.start();
            }
        }
        Matcher numeric = NUMERIC.matcher(body);
        while (numeric.find() && numeric.start() < bestAt) {
            Calendar day = day(Integer.parseInt(numeric.group(1)), Integer.parseInt(numeric.group(3)),
                    year(numeric.group(4)), now);
            if (day != null) {
                best = day;
                bestAt = numeric.start();
                break;
            }
        }
        Matcher named = NAMED.matcher(body);
        while (named.find() && named.start() < bestAt) {
            int month = MONTHS.indexOf(named.group(2).toLowerCase(Locale.ROOT).substring(0, 3)) / 4 + 1;
            Calendar day = named.group(3) != null
                    ? day(Integer.parseInt(named.group(1)), month, year(named.group(3)), now)
                    : dayWithoutYear(Integer.parseInt(named.group(1)), month, now);
            if (day != null) {
                best = day;
                break;
            }
        }
        return best;
    }

    private static int year(String text) {
        int year = Integer.parseInt(text);
        return text.length() == 2 ? 2000 + year : year;
    }

    // A message without a year means the last time that day came round
    @Nullable
    private static Calendar dayWithoutYear(int dayOfMonth, int month, Date now) {
        Calendar today = Calendar.getInstance();
        today.setTime(now);
        int year = today.get(Calendar.YEAR);
        Calendar day = day(dayOfMonth, month, year, now);
        if (day != null && day.getTimeInMillis() > now.getTime() + SLACK_MS) {
            day = day(dayOfMonth, month, year - 1, now);
        }
        return day;
    }

    @Nullable
    private static Calendar day(int dayOfMonth, int month, int year, Date now) {
        if (month < 1 || month > 12 || dayOfMonth < 1 || dayOfMonth > 31 || year < 2000) {
            return null;
        }
        Calendar day = Calendar.getInstance();
        day.setTime(now);
        day.setLenient(false);
        day.clear();
        day.set(year, month - 1, dayOfMonth, 0, 0, 0);
        try {
            day.getTimeInMillis();
        } catch (IllegalArgumentException e) {
            return null; // 31 April and the like
        }
        day.setLenient(true);
        return day;
    }

    private static boolean applyTime(String body, Calendar day) {
        Matcher time = TIME.matcher(body);
        // Steps one character at a time, so "2026-10-31:09:35" can still find 09:35 after turning down 31:09
        for (int from = 0; from < body.length() && time.find(from); from = time.start() + 1) {
            int hour = Integer.parseInt(time.group(1));
            int minute = Integer.parseInt(time.group(2));
            int second = time.group(3) != null ? Integer.parseInt(time.group(3)) : 0;
            String half = time.group(4);
            if (half != null) {
                if (hour < 1 || hour > 12) {
                    continue;
                }
                hour = hour % 12 + (half.equalsIgnoreCase("p") ? 12 : 0);
            }
            if (hour > 23 || minute > 59 || second > 59) {
                continue;
            }
            day.set(Calendar.HOUR_OF_DAY, hour);
            day.set(Calendar.MINUTE, minute);
            day.set(Calendar.SECOND, second);
            return true;
        }
        return false;
    }
}
