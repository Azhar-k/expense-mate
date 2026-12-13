package com.example.expensemate.data;

import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import java.io.File;
import java.io.FileWriter;
import java.util.Date;
import java.util.List;

import androidx.annotation.NonNull;
import com.example.expensemate.data.room.AuditTrail;
import com.example.expensemate.util.Currencies;

@Database(entities = {Transaction.class, Category.class, RecurringPayment.class, Account.class, CounterpartyCategory.class, Loan.class, MessagePattern.class, Budget.class, BudgetCategory.class, Fund.class, BillPayment.class, Receipt.class, AuditEntry.class}, version = 25, exportSchema = false)
@TypeConverters(Converters.class)
public abstract class AppDatabase extends RoomDatabase {
    private static volatile AppDatabase INSTANCE;

    private static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // Create accounts table
            database.execSQL(
                    "CREATE TABLE IF NOT EXISTS `accounts` (" +
                            "`id` INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT, " +
                            "`name` TEXT NOT NULL, " +
                            "`accountNumber` TEXT, " +
                            "`bank` TEXT, " +
                            "`expiryDate` INTEGER, " +
                            "`description` TEXT" +
                            ")");
        }
    };

    private static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // Add isDefault column to accounts table
            database.execSQL("ALTER TABLE accounts ADD COLUMN isDefault INTEGER NOT NULL DEFAULT 0");
        }
    };

    private static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // Add accountId column to transactions table
            database.execSQL("ALTER TABLE transactions ADD COLUMN accountId INTEGER");
        }
    };

    private static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {

            // Add isExcludedFromSummary column to transactions table
            database.execSQL("ALTER TABLE transactions ADD COLUMN isExcludedFromSummary INTEGER NOT NULL DEFAULT 0");
        }
    };

    private static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // Add fromAccountId and toAccountId columns to recurring_payments table
            database.execSQL("ALTER TABLE recurring_payments ADD COLUMN fromAccountId INTEGER");
            database.execSQL("ALTER TABLE recurring_payments ADD COLUMN toAccountId INTEGER");
        }
    };

    static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // Add the columns used to recognise one payment across entry paths
            database.execSQL("ALTER TABLE transactions ADD COLUMN dedupKey TEXT");
            database.execSQL("ALTER TABLE transactions ADD COLUMN matchKey TEXT");
            database.execSQL("ALTER TABLE transactions ADD COLUMN messageTime INTEGER");
            database.execSQL("ALTER TABLE transactions ADD COLUMN source TEXT");

            try (Cursor cursor = database.query("SELECT id, amount, date, description, transactionType, "
                    + "receiverName, smsBody FROM transactions")) {
                while (cursor.moveToNext()) {
                    Transaction row = new Transaction();
                    row.setAmount(cursor.getDouble(1));
                    row.setDate(cursor.isNull(2) ? null : new Date(cursor.getLong(2)));
                    row.setDescription(cursor.getString(3));
                    row.setTransactionType(cursor.getString(4));
                    row.setReceiverName(cursor.getString(5));
                    row.setSmsBody(cursor.getString(6));
                    if (row.getSmsBody() == null) {
                        continue;
                    }
                    TransactionKeys.fillLegacyKeys(row);
                    database.execSQL(
                            "UPDATE transactions SET dedupKey = ?, matchKey = ?, messageTime = ?, source = ? WHERE id = ?",
                            new Object[] { row.getDedupKey(), row.getMatchKey(), row.getMessageTime(),
                                    row.getSource(), cursor.getLong(0) });
                }
            }

            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_dedupKey_messageTime` "
                    + "ON `transactions` (`dedupKey`, `messageTime`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_matchKey_messageTime` "
                    + "ON `transactions` (`matchKey`, `messageTime`)");
        }
    };

    static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE transactions ADD COLUMN transferGroupId TEXT");
            database.execSQL("ALTER TABLE transactions ADD COLUMN needsReview INTEGER NOT NULL DEFAULT 0");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_transferGroupId` "
                    + "ON `transactions` (`transferGroupId`)");

            int linked = LegacySchema.linkLegacyPairs(database);
            Log.i("AppDatabase", "Linked " + linked + " existing transfers");

            // Recent captured rows that never got a category start in the review list. Older
            // ones stay out of it, so the first launch does not open with years of chores.
            long reviewFrom = System.currentTimeMillis() - REVIEW_BACKFILL_MS;
            database.execSQL("UPDATE transactions SET needsReview = 1 WHERE category = 'Default' "
                            + "AND source IS NOT NULL AND isExcludedFromSummary = 0 AND transferGroupId IS NULL "
                            + "AND date >= ?",
                    new Object[] { reviewFrom });
        }
    };

    static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `counterparty_categories` ("
                    + "`counterparty` TEXT NOT NULL, "
                    + "`transactionType` TEXT NOT NULL, "
                    + "`categoryId` INTEGER NOT NULL, "
                    + "PRIMARY KEY(`counterparty`, `transactionType`))");
            CounterpartyCategory.rebuildBeforeDefaultFlag(database);
        }
    };

    static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE categories ADD COLUMN isDefault INTEGER NOT NULL DEFAULT 0");
            Category.ensureDefaults(database);
        }
    };

    static final Migration MIGRATION_10_11 = new Migration(10, 11) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            // Every account so far is virtual
            database.execSQL("ALTER TABLE accounts ADD COLUMN type TEXT NOT NULL DEFAULT 'VIRTUAL'");
            database.execSQL("ALTER TABLE transactions ADD COLUMN realAccountId INTEGER");
            LegacySchema.ensureDefaultRealAccount(database);
        }
    };

    // Zero everywhere keeps the alphabetical order until someone reorders a list
    static final Migration MIGRATION_11_12 = new Migration(11, 12) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE accounts ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE categories ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0");
        }
    };

    static final Migration MIGRATION_12_13 = new Migration(12, 13) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `loans` ("
                    + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`person` TEXT NOT NULL, "
                    + "`amount` REAL NOT NULL, "
                    + "`date` INTEGER, "
                    + "`note` TEXT, "
                    + "`returnedManually` REAL NOT NULL, "
                    + "`closedManually` INTEGER NOT NULL, "
                    + "`closedDate` INTEGER)");
            database.execSQL("ALTER TABLE transactions ADD COLUMN loanId INTEGER");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_loanId` ON `transactions` (`loanId`)");
        }
    };

    // Date ranges and newest-first lists are on every screen, and each captured message is checked
    // against smsHash. The dropped indexes came from early migrations and no query used them.
    static final Migration MIGRATION_13_14 = new Migration(13, 14) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            for (String unused : new String[] { "index_transactions_category_month_year",
                    "index_transactions_expense_month_year", "index_transactions_income_month_year",
                    "index_categories_name", "index_categories_type", "index_recurring_payments_isCompleted_dueDay",
                    "index_recurring_payments_amount", "index_accounts_name" }) {
                database.execSQL("DROP INDEX IF EXISTS `" + unused + "`");
            }
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_date` ON `transactions` (`date`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_smsHash` ON `transactions` (`smsHash`)");
        }
    };

    // Every amount so far was in rupees. Funds get no currency: they can hold money in any.
    static final Migration MIGRATION_14_15 = new Migration(14, 15) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE accounts ADD COLUMN currency TEXT");
            LegacySchema.ensureRealAccountCurrencies(database, Currencies.LEGACY);
            database.execSQL("ALTER TABLE transactions ADD COLUMN currency TEXT NOT NULL DEFAULT '"
                    + Currencies.LEGACY + "'");
            database.execSQL("ALTER TABLE loans ADD COLUMN currency TEXT NOT NULL DEFAULT '"
                    + Currencies.LEGACY + "'");
            database.execSQL("ALTER TABLE recurring_payments ADD COLUMN currency TEXT NOT NULL DEFAULT '"
                    + Currencies.LEGACY + "'");
        }
    };

    // Message patterns move from code into the database, so the user can edit them and add their own.
    // Every phone starts with the set the app read until now, in the same order.
    static final Migration MIGRATION_15_16 = new Migration(15, 16) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL(MessagePattern.CREATE_TABLE);
            database.execSQL(MessagePattern.CREATE_INDEX);
            MessagePattern.ensureBuiltIns(database);
        }
    };

    // Virtual accounts become funds, which can save towards a target. Budgets are new: monthly limits on
    // everyday spending in chosen categories.
    static final Migration MIGRATION_16_17 = new Migration(16, 17) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE accounts ADD COLUMN target REAL");
            database.execSQL("ALTER TABLE accounts ADD COLUMN targetDate INTEGER");
            database.execSQL(Budget.CREATE_TABLE);
            database.execSQL(BudgetCategory.CREATE_TABLE);
        }
    };

    // Funds and accounts get a table each. Every row keeps its id, so transactions, bills and transfer
    // legs still point at the same fund and account. SQLite cannot drop or rename columns on every
    // phone, so accounts, transactions and bills are rebuilt and copied across.
    static final Migration MIGRATION_17_18 = new Migration(17, 18) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `funds` ("
                    + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`name` TEXT NOT NULL, "
                    + "`description` TEXT, "
                    + "`isDefault` INTEGER NOT NULL, "
                    + "`sortOrder` INTEGER NOT NULL DEFAULT 0, "
                    + "`target` REAL, "
                    + "`targetDate` INTEGER)");
            // Funds used to show their bank as a note when they had none of their own
            database.execSQL("INSERT INTO funds (id, name, description, isDefault, sortOrder, target, targetDate) "
                    + "SELECT id, COALESCE(name, ''), "
                    + "CASE WHEN COALESCE(description, '') = '' THEN bank ELSE description END, "
                    + "isDefault, sortOrder, target, targetDate FROM accounts WHERE type <> 'REAL'");

            database.execSQL("CREATE TABLE `accounts_new` ("
                    + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`name` TEXT, "
                    + "`accountNumber` TEXT, "
                    + "`bank` TEXT, "
                    + "`expiryDate` INTEGER, "
                    + "`description` TEXT, "
                    + "`isDefault` INTEGER NOT NULL, "
                    + "`sortOrder` INTEGER NOT NULL DEFAULT 0, "
                    + "`currency` TEXT)");
            database.execSQL("INSERT INTO accounts_new (id, name, accountNumber, bank, expiryDate, description, "
                    + "isDefault, sortOrder, currency) SELECT id, name, accountNumber, bank, expiryDate, description, "
                    + "isDefault, sortOrder, currency FROM accounts WHERE type = 'REAL'");
            database.execSQL("DROP TABLE accounts");
            database.execSQL("ALTER TABLE accounts_new RENAME TO accounts");

            database.execSQL("CREATE TABLE `transactions_new` ("
                    + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`amount` REAL NOT NULL, "
                    + "`description` TEXT, "
                    + "`date` INTEGER, "
                    + "`transactionType` TEXT, "
                    + "`receiverName` TEXT, "
                    + "`smsBody` TEXT, "
                    + "`smsSender` TEXT, "
                    + "`category` TEXT, "
                    + "`linkedRecurringPaymentId` INTEGER, "
                    + "`smsHash` TEXT, "
                    + "`fundId` INTEGER, "
                    + "`accountId` INTEGER, "
                    + "`isExcludedFromSummary` INTEGER NOT NULL, "
                    + "`dedupKey` TEXT, "
                    + "`matchKey` TEXT, "
                    + "`messageTime` INTEGER, "
                    + "`source` TEXT, "
                    + "`transferGroupId` TEXT, "
                    + "`needsReview` INTEGER NOT NULL, "
                    + "`loanId` INTEGER, "
                    + "`currency` TEXT NOT NULL DEFAULT '" + Currencies.LEGACY + "')");
            String kept = "amount, description, date, transactionType, receiverName, smsBody, smsSender, category, "
                    + "linkedRecurringPaymentId, smsHash, isExcludedFromSummary, dedupKey, matchKey, messageTime, "
                    + "source, transferGroupId, needsReview, loanId, currency";
            database.execSQL("INSERT INTO transactions_new (id, fundId, accountId, " + kept + ") "
                    + "SELECT id, accountId, realAccountId, " + kept + " FROM transactions");
            database.execSQL("DROP TABLE transactions");
            database.execSQL("ALTER TABLE transactions_new RENAME TO transactions");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_dedupKey_messageTime` "
                    + "ON `transactions` (`dedupKey`, `messageTime`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_matchKey_messageTime` "
                    + "ON `transactions` (`matchKey`, `messageTime`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_transferGroupId` "
                    + "ON `transactions` (`transferGroupId`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_loanId` ON `transactions` (`loanId`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_date` ON `transactions` (`date`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_smsHash` ON `transactions` (`smsHash`)");

            database.execSQL("CREATE TABLE `recurring_payments_new` ("
                    + "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`name` TEXT, "
                    + "`amount` REAL NOT NULL, "
                    + "`dueDay` INTEGER NOT NULL, "
                    + "`expiryDate` INTEGER, "
                    + "`isCompleted` INTEGER NOT NULL, "
                    + "`lastCompletedDate` INTEGER, "
                    + "`fromFundId` INTEGER, "
                    + "`toFundId` INTEGER, "
                    + "`currency` TEXT NOT NULL DEFAULT '" + Currencies.LEGACY + "')");
            database.execSQL("INSERT INTO recurring_payments_new (id, name, amount, dueDay, expiryDate, isCompleted, "
                    + "lastCompletedDate, fromFundId, toFundId, currency) SELECT id, name, amount, dueDay, expiryDate, "
                    + "isCompleted, lastCompletedDate, fromAccountId, toAccountId, currency FROM recurring_payments");
            database.execSQL("DROP TABLE recurring_payments");
            database.execSQL("ALTER TABLE recurring_payments_new RENAME TO recurring_payments");

            Fund.ensureDefault(database);
            Account.ensureDefault(database);
            Account.ensureCurrencies(database, Currencies.LEGACY);
        }
    };

    // Bills keep a row for every month they were paid or skipped in, instead of only the latest one
    static final Migration MIGRATION_18_19 = new Migration(18, 19) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL(BillPayment.CREATE_TABLE);
            database.execSQL(BillPayment.CREATE_INDEX);
            database.execSQL("ALTER TABLE recurring_payments ADD COLUMN startPeriod INTEGER NOT NULL DEFAULT 0");
            BillPayment.backfill(database, com.example.expensemate.util.Periods.current());
        }
    };

    // Photos and PDFs kept with a transaction
    static final Migration MIGRATION_19_20 = new Migration(19, 20) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL(Receipt.CREATE_TABLE);
            database.execSQL(Receipt.CREATE_INDEX);
        }
    };

    // The Pluxee spend pattern missed times without leading zeros, and the catch-all debit pattern
    // then took the wallet's name as the merchant. The pattern is fixed where nobody edited it, and
    // the rows it misread get their merchant back.
    static final Migration MIGRATION_20_21 = new Migration(20, 21) {
        private static final String WALLET = "Meal Card wallet";

        @Override
        public void migrate(SupportSQLiteDatabase database) {
            MessagePattern fixed = DefaultMessagePatterns.byKey("pluxee_debit");
            database.execSQL("UPDATE message_patterns SET pattern = ? WHERE builtinKey = 'pluxee_debit' AND pattern = ?",
                    new Object[] { fixed.getPattern(), DefaultMessagePatterns.PLUXEE_DEBIT_UNTIL_20 });

            try (Cursor rows = database.query("SELECT id, smsBody, smsSender FROM transactions "
                    + "WHERE receiverName = ? AND smsBody LIKE '%spent from Pluxee%'", new Object[] { WALLET })) {
                while (rows.moveToNext()) {
                    Transaction read = com.example.expensemate.util.SmsTransactionHandler.readWith(fixed,
                            rows.getString(1), rows.getString(2));
                    if (read == null || read.getReceiverName() == null || read.getReceiverName().isEmpty()) {
                        continue;
                    }
                    database.execSQL("UPDATE transactions SET receiverName = ?, matchKey = ? WHERE id = ?",
                            new Object[] { read.getReceiverName(), TransactionKeys.matchKey(read.getAmount(),
                                    read.getTransactionType(), read.getReceiverName()), rows.getLong(0) });
                }
            }
            // The category remembered for the wallet's name came from many different shops
            database.execSQL("DELETE FROM counterparty_categories WHERE counterparty = ?",
                    new Object[] { TransactionKeys.counterpartyKey(WALLET) });
        }
    };

    // Federal Bank's newer UPI debit wording and IDFC FASTag charges were not read at all
    static final Migration MIGRATION_21_22 = new Migration(21, 22) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            MessagePattern.insertBeforeFallbacks(database, "federal_upi_debit", "idfc_fastag");
        }
    };

    // Keys that recognise one payment reported by both a message and an email
    static final Migration MIGRATION_22_23 = new Migration(22, 23) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE transactions ADD COLUMN refKey TEXT");
            database.execSQL("ALTER TABLE transactions ADD COLUMN cardKey TEXT");
            database.execSQL("ALTER TABLE transactions ADD COLUMN alsoSeenVia TEXT");
            database.execSQL("ALTER TABLE transactions ADD COLUMN alsoSeenKey TEXT");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_messageTime` "
                    + "ON `transactions` (`messageTime`)");

            try (Cursor cursor = database.query("SELECT id, smsBody FROM transactions WHERE smsBody IS NOT NULL")) {
                while (cursor.moveToNext()) {
                    String body = cursor.getString(1);
                    String refKey = TransactionKeys.referenceKey(body);
                    String cardKey = TransactionKeys.cardKey(body);
                    if (refKey != null || cardKey != null) {
                        database.execSQL("UPDATE transactions SET refKey = ?, cardKey = ? WHERE id = ?",
                                new Object[] { refKey, cardKey, cursor.getLong(0) });
                    }
                }
            }
        }
    };

    static final Migration MIGRATION_23_24 = new Migration(23, 24) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            MessagePattern.insertBeforeFallbacks(database, "icici_card_email");
        }
    };

    static final Migration MIGRATION_24_25 = new Migration(24, 25) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL(AuditEntry.CREATE_TABLE);
            database.execSQL(AuditEntry.CREATE_INDEX_AT);
            database.execSQL(AuditEntry.CREATE_INDEX_ROW);
        }
    };

    private static final long REVIEW_BACKFILL_MS = 30L * 24 * 60 * 60 * 1000;

    public abstract TransactionDao transactionDao();
    public abstract CategoryDao categoryDao();
    public abstract RecurringPaymentDao recurringPaymentDao();
    public abstract AccountDao accountDao();
    public abstract LoanDao loanDao();
    public abstract MessagePatternDao messagePatternDao();
    public abstract BudgetDao budgetDao();
    public abstract FundDao fundDao();
    public abstract ReceiptDao receiptDao();
    public abstract AuditDao auditDao();

    private volatile AuditTrail audit;

    /** Where every write records what it changed. One per database, so batches are shared by all writers. */
    public AuditTrail audit() {
        if (audit == null) {
            synchronized (this) {
                if (audit == null) {
                    audit = new AuditTrail(this);
                }
            }
        }
        return audit;
    }

    private static void insertDefaultCategories(CategoryDao categoryDao) {
        // Insert default expense categories
        String[] defaultExpenseCategories = {
            "Default", "Food", "Household", "Fuel", "Entertainment", "Personal", "Others"
        };

        for (String category : defaultExpenseCategories) {
            insertDefaultCategory(categoryDao, category, "EXPENSE");
        }

        // Insert default income categories
        String[] defaultIncomeCategories = {
            "Default", "Salary", "Others"
        };

        for (String category : defaultIncomeCategories) {
            insertDefaultCategory(categoryDao, category, "INCOME");
        }
    }

    @AuditExempt("a new install's starting data, before anyone has changed anything")
    private static void insertDefaultCategory(CategoryDao categoryDao, String name, String type) {
        Category category = new Category(name, type);
        category.setDefault("Default".equals(name));
        categoryDao.insertCategory(category);
    }

    @AuditExempt("a new install's starting data, before anyone has changed anything")
    private static void insertDefaultFundAndAccount(AppDatabase database) {
        Fund everyday = new Fund(Fund.DEFAULT_NAME, "Day-to-day money; budgets track spending from it");
        everyday.setDefault(true);
        database.fundDao().insert(everyday);

        Account account = new Account(Account.DEFAULT_NAME, "", "", null, "");
        account.setCurrency(Currencies.fromLocale());
        account.setDefault(true);
        database.accountDao().insert(account);
    }

    public static AppDatabase getDatabase(final Context context) {
        if (INSTANCE == null) {
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(context.getApplicationContext(),
                            AppDatabase.class, "expense_mate_database")
                            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25)
                            .addCallback(new RoomDatabase.Callback() {
                                @Override
                                public void onCreate(@NonNull SupportSQLiteDatabase db) {
                                    super.onCreate(db);
                                    // Right away, not on the thread below, so the first message can be read
                                    MessagePattern.ensureBuiltIns(db);
                                    // Insert default data when database is created
                                    new Thread(() -> {
                                        insertDefaultCategories(INSTANCE.categoryDao());
                                        insertDefaultFundAndAccount(INSTANCE);
                                    }).start();
                                }

                                @Override
                                public void onOpen(@NonNull SupportSQLiteDatabase db) {
                                    super.onOpen(db);
                                    // Check if default data exists and insert if they don't
                                    new Thread(() -> {
//                                        List<Category> categories = INSTANCE.categoryDao().getAllCategoriesSync();
//                                        if (categories == null || categories.isEmpty()) {
//                                            insertDefaultCategories(INSTANCE.categoryDao());
//                                        }
//
//                                        List<Account> accounts = INSTANCE.accountDao().getAllAccountsSync();
//                                        if (accounts == null || accounts.isEmpty()) {
//                                            insertDefaultFundAndAccount(INSTANCE);
//                                        }
                                    }).start();
                                }
                            })
                            .build();
                    new Thread(()-> BackupDataLoader.deleteOldLocalExports(context)).start();
                }
            }
        }
        return INSTANCE;
    }
} 
