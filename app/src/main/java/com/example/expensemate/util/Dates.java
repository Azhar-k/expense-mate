package com.example.expensemate.util;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Date formats in the order and grammar of the phone's language: "4 Dec" in India, "Dec 4" in the US,
 * and the nominative "декабрь 2026" in Russian rather than "декабря 2026". Each format names its parts
 * (a skeleton) and Android picks the pattern. Times stay on the 24-hour clock the app has always used.
 */
public final class Dates {
    /** Day and short month: "4 Dec". */
    public static final String DAY_MONTH = "dMMM";
    /** Day, short month and year: "4 Dec 2026". */
    public static final String DAY_MONTH_YEAR = "dMMMyyyy";
    /** Day and full month: "4 December". */
    public static final String DAY_FULL_MONTH = "dMMMM";
    /** Day, full month and year: "4 December 2026". */
    public static final String DAY_FULL_MONTH_YEAR = "dMMMMyyyy";
    /** Full month and year: "December 2026". */
    public static final String MONTH_YEAR = "MMMMyyyy";
    /** Short month and year: "Dec 2026". */
    public static final String SHORT_MONTH_YEAR = "MMMyyyy";
    /** The month on its own: "December". */
    public static final String MONTH = "LLLL";
    /** The short month on its own: "Dec". */
    public static final String SHORT_MONTH = "LLL";

    private static final String TIME = "HH:mm";

    private Dates() {
    }

    public static SimpleDateFormat format(String skeleton) {
        return new SimpleDateFormat(pattern(skeleton, Locale.getDefault()), Locale.getDefault());
    }

    /** The date as the skeleton says, then the time: "4 Dec 2026, 14:05". */
    public static SimpleDateFormat withTime(String skeleton) {
        return new SimpleDateFormat(pattern(skeleton, Locale.getDefault()) + ", " + TIME, Locale.getDefault());
    }

    public static String format(String skeleton, Date date) {
        return format(skeleton).format(date);
    }

    static String pattern(String skeleton, Locale locale) {
        try {
            String best = android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton);
            if (best != null && !best.isEmpty()) {
                return best;
            }
        } catch (RuntimeException e) {
            // Plain JVM unit tests have no Android behind this
        }
        return fallback(skeleton);
    }

    // The patterns the app used before, for when Android cannot be asked
    static String fallback(String skeleton) {
        switch (skeleton) {
            case DAY_MONTH:
                return "d MMM";
            case DAY_MONTH_YEAR:
                return "d MMM yyyy";
            case DAY_FULL_MONTH:
                return "d MMMM";
            case DAY_FULL_MONTH_YEAR:
                return "d MMMM yyyy";
            case MONTH_YEAR:
                return "LLLL yyyy";
            case SHORT_MONTH_YEAR:
                return "LLL yyyy";
            default:
                return skeleton;
        }
    }
}
