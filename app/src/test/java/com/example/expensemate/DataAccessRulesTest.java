package com.example.expensemate;

import static org.junit.Assert.assertTrue;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.example.expensemate.data.AppDatabase;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaMethodReference;
import com.tngtech.archunit.core.domain.JavaStaticInitializer;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import org.junit.BeforeClass;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Where database code may live. The build runs this before every assemble (see app/build.gradle), so code that
 * goes around these rules does not build.
 *
 * <ul>
 * <li>Only the {@code data} package touches Room or SQLite. Screens, receivers and helpers ask the services in
 * {@code domain}, so every read and write has one way in.</li>
 * <li>Only the services and the startup wiring ({@link AppServices}) see the stores.</li>
 * <li>Every write inside {@code data} is recorded in the audit log through AuditTrail, or is marked
 * {@code @AuditExempt} with the reason it is not.</li>
 * </ul>
 *
 * <p>Run it alone with {@code ./gradlew dataAccessRules}.</p>
 */
public class DataAccessRulesTest {
    private static final String APP = "com.example.expensemate";
    private static final String DATA = APP + ".data..";
    private static JavaClasses classes;

    @BeforeClass
    public static void importApp() {
        classes = new ClassFileImporter()
                // The unit tests' own classes sit in a folder named for the variant, such as debugUnitTest
                .withImportOption(location -> !location.contains("UnitTest") && !location.contains("/test-classes/"))
                .importPackages(APP);
    }

    /** Room, SQLite, the database class and every DAO. */
    static final DescribedPredicate<JavaClass> DATABASE = new DescribedPredicate<JavaClass>(
            "the database, a DAO, Room or SQLite") {
        @Override
        public boolean test(JavaClass c) {
            return c.isAssignableTo(AppDatabase.class)
                    || isDao(c)
                    || c.getPackageName().startsWith("androidx.room")
                    || c.getPackageName().startsWith("androidx.sqlite")
                    || c.getPackageName().startsWith("android.database.sqlite");
        }
    };

    static boolean isDao(JavaClass c) {
        return c.isAnnotatedWith("androidx.room.Dao");
    }

    @Test
    public void onlyTheDataPackageTouchesTheDatabase() {
        noClasses().that().resideOutsideOfPackage(DATA)
                .and().doNotBelongToAnyOf(AppServices.class)
                .should().dependOnClassesThat(DATABASE)
                .because("everything outside data reads and writes through the services in domain, "
                        + "so each change has one way in and is recorded in the audit log")
                .check(classes);
    }

    @Test
    public void onlyTheServicesSeeTheStores() {
        noClasses().that().resideOutsideOfPackages(DATA, APP + ".domain..")
                .and().doNotBelongToAnyOf(AppServices.class)
                .should().dependOnClassesThat().resideInAnyPackage(APP + ".data.store..", APP + ".data.room..")
                .because("screens go through the services, which keep the rules")
                .check(classes);
    }

    /****************************************************************************************************/
    // Every write is audited

    private static final String AUDIT_TRAIL = APP + ".data.room.AuditTrail";
    private static final String EXEMPT = APP + ".data.AuditExempt";
    private static final Set<String> RECORDING = Set.of("insert", "change", "changeRow", "quietly");
    private static final Set<String> WRITE_ANNOTATIONS = Set.of("androidx.room.Insert", "androidx.room.Update",
            "androidx.room.Delete", "androidx.room.Upsert");
    private static final Pattern WRITE_SQL = Pattern.compile("^\\s*(INSERT|UPDATE|DELETE|REPLACE)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> RAW_WRITES = Set.of("execSQL", "insert", "update", "delete", "execute",
            "executeInsert", "executeUpdateDelete", "clearAllTables");

    /**
     * Each method in the data package that writes, through a DAO or with SQL, either records the write in
     * AuditTrail (the write runs inside {@code audit.insert}, {@code change}, {@code changeRow} or
     * {@code quietly}), or says why not with {@code @AuditExempt}. DAOs, Room's generated code and schema
     * migrations are left out: migrations change the shape of the data, not what someone recorded.
     */
    @Test
    public void everyWriteIsAudited() {
        Set<JavaMethod> daoWrites = daoWrites();
        assertTrue("DAO writes should be found; has Room changed its annotations?",
                daoWrites.stream().anyMatch(m -> m.getFullName().contains("AccountDao.insert"))
                        && daoWrites.stream().anyMatch(m -> m.getFullName().contains("AccountDao.clearDefaultAccount"))
                        && daoWrites.stream().anyMatch(m -> m.getFullName().contains("TransactionDao.updateRow")));

        List<String> unaudited = new ArrayList<>();
        int audited = 0;
        for (JavaClass c : classes) {
            if (!c.getPackageName().startsWith(APP + ".data") || isDao(c) || c.getName().endsWith("_Impl")
                    || c.isAssignableTo("androidx.room.migration.Migration") || c.getName().equals(AUDIT_TRAIL)
                    || c.getName().contains("_Impl$")) {
                continue;
            }
            for (JavaCodeUnit unit : c.getCodeUnits()) {
                List<String> writes = writesIn(unit, daoWrites);
                if (writes.isEmpty()) {
                    continue;
                }
                JavaCodeUnit owner = enclosing(unit);
                if (isExempt(owner) || isExempt(unit)) {
                    continue;
                }
                if (records(owner)) {
                    audited++;
                    continue;
                }
                unaudited.add(owner.getFullName() + " writes " + writes);
            }
        }
        assertTrue("Some store writes should be audited", audited > 0);
        assertTrue("These write to the database without recording it. Run the write inside AuditTrail's insert, "
                        + "change, changeRow or quietly, or mark the method @AuditExempt(\"why\"):\n  "
                        + String.join("\n  ", unaudited),
                unaudited.isEmpty());
    }

    /** DAO methods that write, including default methods that call ones that do. */
    private static Set<JavaMethod> daoWrites() {
        Set<JavaMethod> writes = new HashSet<>();
        List<JavaMethod> daoMethods = new ArrayList<>();
        for (JavaClass c : classes) {
            if (isDao(c)) {
                daoMethods.addAll(c.getMethods());
            }
        }
        for (JavaMethod m : daoMethods) {
            boolean annotated = WRITE_ANNOTATIONS.stream().anyMatch(m::isAnnotatedWith);
            boolean sql = m.tryGetAnnotationOfType("androidx.room.Query")
                    .flatMap(a -> a.get("value"))
                    .map(v -> WRITE_SQL.matcher(String.valueOf(v)).find())
                    .orElse(false);
            if (annotated || sql) {
                writes.add(m);
            }
        }
        boolean grew = true;
        while (grew) {
            grew = false;
            for (JavaMethod m : daoMethods) {
                if (!writes.contains(m) && m.getMethodCallsFromSelf().stream()
                        .anyMatch(call -> call.getTarget().resolveMember().map(writes::contains).orElse(false))) {
                    writes.add(m);
                    grew = true;
                }
            }
        }
        return writes;
    }

    private static List<String> writesIn(JavaCodeUnit unit, Set<JavaMethod> daoWrites) {
        List<String> writes = new ArrayList<>();
        for (JavaMethodCall call : unit.getMethodCallsFromSelf()) {
            Optional<JavaMethod> target = call.getTarget().resolveMember();
            if (target.map(daoWrites::contains).orElse(false) || isRawWrite(call.getTarget().getOwner(),
                    call.getTarget().getName())) {
                writes.add(call.getTarget().getOwner().getSimpleName() + "." + call.getTarget().getName());
            }
        }
        for (JavaMethodReference reference : unit.getMethodReferencesFromSelf()) {
            if (reference.getTarget().resolveMember().map(daoWrites::contains).orElse(false)) {
                writes.add(reference.getTarget().getOwner().getSimpleName() + "::" + reference.getTarget().getName());
            }
        }
        return writes;
    }

    private static boolean isRawWrite(JavaClass owner, String name) {
        return RAW_WRITES.contains(name) && (owner.isAssignableTo("androidx.sqlite.db.SupportSQLiteDatabase")
                || owner.isAssignableTo("androidx.sqlite.db.SupportSQLiteStatement")
                || owner.isAssignableTo("androidx.room.RoomDatabase")
                || owner.getPackageName().startsWith("android.database.sqlite"));
    }

    /** A lambda's body is compiled to a method of its own, named for the method that holds it. */
    private static JavaCodeUnit enclosing(JavaCodeUnit unit) {
        java.util.regex.Matcher lambda = LAMBDA.matcher(unit.getName());
        if (!lambda.matches()) {
            return unit;
        }
        String name = lambda.group(1).equals("new") ? JavaConstructor.CONSTRUCTOR_NAME
                : lambda.group(1).equals("static") ? JavaStaticInitializer.STATIC_INITIALIZER_NAME : lambda.group(1);
        for (JavaCodeUnit other : unit.getOwner().getCodeUnits()) {
            if (other.getName().equals(name)) {
                return enclosing(other);
            }
        }
        return unit;
    }

    private static final Pattern LAMBDA = Pattern.compile("lambda\\$(.+?)\\$\\d+");

    private static boolean isExempt(JavaCodeUnit unit) {
        return unit.isAnnotatedWith(EXEMPT) || unit.getOwner().isAnnotatedWith(EXEMPT);
    }

    /** Whether the method hands a write to AuditTrail; lambdas inside it count as part of it. */
    private static boolean records(JavaCodeUnit owner) {
        for (JavaCodeUnit unit : owner.getOwner().getCodeUnits()) {
            if (unit != owner && enclosing(unit) != owner) {
                continue;
            }
            for (JavaMethodCall call : unit.getMethodCallsFromSelf()) {
                if (call.getTarget().getOwner().getName().equals(AUDIT_TRAIL)
                        && RECORDING.contains(call.getTarget().getName())) {
                    return true;
                }
            }
        }
        return false;
    }
}
