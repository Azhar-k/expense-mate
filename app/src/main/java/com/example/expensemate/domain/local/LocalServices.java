package com.example.expensemate.domain.local;

import com.example.expensemate.data.store.Origin;
import com.example.expensemate.data.store.Stores;
import com.example.expensemate.domain.AccountService;
import com.example.expensemate.domain.AuditService;
import com.example.expensemate.domain.BillService;
import com.example.expensemate.domain.BudgetService;
import com.example.expensemate.domain.CaptureService;
import com.example.expensemate.domain.CategoryService;
import com.example.expensemate.domain.FundService;
import com.example.expensemate.domain.LoanService;
import com.example.expensemate.domain.PatternService;
import com.example.expensemate.domain.ReceiptService;
import com.example.expensemate.domain.Services;
import com.example.expensemate.domain.TransactionService;

import java.util.concurrent.Executor;

/** The rules run on the phone, over whichever stores they are given. */
public final class LocalServices implements Services {
    private final TransactionService transactions;
    private final CaptureService capture;
    private final AccountService accounts;
    private final FundService funds;
    private final CategoryService categories;
    private final LoanService loans;
    private final BillService bills;
    private final PatternService patterns;
    private final BudgetService budgets;
    private final ReceiptService receipts;
    private final AuditService audit;

    /** @param executor runs the writes; pass a direct executor to finish them on the calling thread */
    public LocalServices(Stores stores, Executor executor) {
        this(stores, executor, Origin.USER);
    }

    /**
     * @param asker who the changes come from in the audit log. Services for different askers over the same data
     *              need the same stores and executor, so their writes stay in one queue
     */
    public LocalServices(Stores stores, Executor executor, Origin asker) {
        Writer writer = new Writer(stores.unitOfWork(), executor, asker);
        TransactionRules rules = new TransactionRules(stores.funds(), stores.accounts(), stores.categories(),
                stores.counterpartyCategories(), stores.bills(), stores.transactions());
        transactions = new LocalTransactionService(stores.transactions(), rules, writer);
        patterns = new LocalPatternService(stores.patterns(), writer);
        capture = new LocalCaptureService(stores.transactions(), rules, stores.unitOfWork(), patterns);
        accounts = new LocalAccountService(stores.accounts(), stores.transactions(), writer);
        funds = new LocalFundService(stores.funds(), stores.transactions(), stores.bills(), writer);
        categories = new LocalCategoryService(stores.categories(), writer);
        loans = new LocalLoanService(stores.loans(), writer);
        bills = new LocalBillService(stores.bills(), stores.transactions(), rules, writer);
        budgets = new LocalBudgetService(stores.budgets(), writer);
        receipts = new LocalReceiptService(stores.receipts(), writer);
        audit = new LocalAuditService(stores.audit(), writer, System::currentTimeMillis);
    }

    @Override
    public TransactionService transactions() {
        return transactions;
    }

    @Override
    public CaptureService capture() {
        return capture;
    }

    @Override
    public AccountService accounts() {
        return accounts;
    }

    @Override
    public FundService funds() {
        return funds;
    }

    @Override
    public CategoryService categories() {
        return categories;
    }

    @Override
    public LoanService loans() {
        return loans;
    }

    @Override
    public BillService bills() {
        return bills;
    }

    @Override
    public PatternService patterns() {
        return patterns;
    }

    @Override
    public BudgetService budgets() {
        return budgets;
    }

    @Override
    public ReceiptService receipts() {
        return receipts;
    }

    @Override
    public AuditService audit() {
        return audit;
    }
}
