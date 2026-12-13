package com.example.expensemate.data.store;

/** Every store of one database, plus the unit of work that spans them. */
public interface Stores {
    TransactionStore transactions();

    AccountStore accounts();

    FundStore funds();

    CategoryStore categories();

    CounterpartyCategoryStore counterpartyCategories();

    LoanStore loans();

    BillStore bills();

    PatternStore patterns();

    BudgetStore budgets();

    ReceiptStore receipts();

    AuditStore audit();

    UnitOfWork unitOfWork();
}
