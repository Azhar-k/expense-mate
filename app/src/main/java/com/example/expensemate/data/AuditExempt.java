package com.example.expensemate.data;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks database writes that are deliberately not recorded one row at a time, and says why. The build
 * (DataAccessRulesTest) fails on any other write in the data package that does not go through
 * {@link com.example.expensemate.data.room.AuditTrail}. Keep the list short: each use is a gap in the log.
 */
@Retention(RetentionPolicy.CLASS)
@Target({ ElementType.METHOD, ElementType.CONSTRUCTOR, ElementType.TYPE })
public @interface AuditExempt {
    /** Why these writes need no entry of their own, such as "covered by the restore's single entry". */
    String value();

    /** For helpers that keep the schema's data consistent, run by migrations and after a restore. */
    String UPKEEP = "schema upkeep, run by migrations, which are not logged, and after a restore, which "
            + "records one entry for the whole backup";
}
