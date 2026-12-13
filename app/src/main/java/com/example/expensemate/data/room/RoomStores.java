package com.example.expensemate.data.room;

import com.example.expensemate.data.AppDatabase;
import com.example.expensemate.data.store.AccountStore;
import com.example.expensemate.data.store.AuditStore;
import com.example.expensemate.data.store.BillStore;
import com.example.expensemate.data.store.BudgetStore;
import com.example.expensemate.data.store.CategoryStore;
import com.example.expensemate.data.store.CounterpartyCategoryStore;
import com.example.expensemate.data.store.FundStore;
import com.example.expensemate.data.store.LoanStore;
import com.example.expensemate.data.store.Origin;
import com.example.expensemate.data.store.PatternStore;
import com.example.expensemate.data.store.ReceiptStore;
import com.example.expensemate.data.store.Stores;
import com.example.expensemate.data.store.TransactionStore;
import com.example.expensemate.data.store.UnitOfWork;

import java.util.concurrent.Callable;

/** The stores backed by the local Room database. */
public final class RoomStores implements Stores {
    private final TransactionStore transactions;
    private final AccountStore accounts;
    private final FundStore funds;
    private final CategoryStore categories;
    private final CounterpartyCategoryStore counterpartyCategories;
    private final LoanStore loans;
    private final BillStore bills;
    private final PatternStore patterns;
    private final BudgetStore budgets;
    private final ReceiptStore receipts;
    private final AuditStore auditStore;
    private final UnitOfWork unitOfWork;

    public RoomStores(AppDatabase database) {
        AuditTrail audit = database.audit();
        transactions = new RoomTransactionStore(database.transactionDao(), audit);
        accounts = new RoomAccountStore(database.accountDao(), audit);
        funds = new RoomFundStore(database.fundDao(), audit);
        categories = new RoomCategoryStore(database.categoryDao(), audit);
        counterpartyCategories = new RoomCounterpartyCategoryStore(database.transactionDao());
        loans = new RoomLoanStore(database.loanDao(), audit);
        bills = new RoomBillStore(database.recurringPaymentDao(), audit);
        patterns = new RoomPatternStore(database.messagePatternDao(), audit);
        budgets = new RoomBudgetStore(database.budgetDao(), audit);
        receipts = new RoomReceiptStore(database.receiptDao(), audit);
        auditStore = new RoomAuditStore(database.auditDao(), audit);
        unitOfWork = new UnitOfWork() {
            @Override
            public void run(Origin origin, Runnable work) {
                audit.inBatch(origin, work);
            }

            @Override
            public <T> T call(Origin origin, Callable<T> work) {
                return audit.inBatch(origin, work);
            }
        };
    }

    @Override
    public TransactionStore transactions() {
        return transactions;
    }

    @Override
    public AccountStore accounts() {
        return accounts;
    }

    @Override
    public FundStore funds() {
        return funds;
    }

    @Override
    public CategoryStore categories() {
        return categories;
    }

    @Override
    public CounterpartyCategoryStore counterpartyCategories() {
        return counterpartyCategories;
    }

    @Override
    public LoanStore loans() {
        return loans;
    }

    @Override
    public BillStore bills() {
        return bills;
    }

    @Override
    public PatternStore patterns() {
        return patterns;
    }

    @Override
    public BudgetStore budgets() {
        return budgets;
    }

    @Override
    public ReceiptStore receipts() {
        return receipts;
    }

    @Override
    public AuditStore audit() {
        return auditStore;
    }

    @Override
    public UnitOfWork unitOfWork() {
        return unitOfWork;
    }
}
