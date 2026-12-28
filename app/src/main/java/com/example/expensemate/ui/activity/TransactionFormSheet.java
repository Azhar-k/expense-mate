package com.example.expensemate.ui.activity;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;

import com.example.expensemate.R;
import com.example.expensemate.data.Account;
import com.example.expensemate.AppServices;
import com.example.expensemate.domain.ReceiptService;
import com.example.expensemate.data.Category;
import com.example.expensemate.data.Fund;
import com.example.expensemate.data.Receipt;
import com.example.expensemate.data.RecurringPayment;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.TransactionKeys;
import com.example.expensemate.data.Transfers;
import com.example.expensemate.databinding.SheetTransactionFormBinding;
import com.example.expensemate.ui.common.ExpandedSheet;
import com.example.expensemate.ui.common.PickRow;
import com.example.expensemate.ui.common.PickerSheet;
import com.example.expensemate.ui.common.Pickers;
import com.example.expensemate.ui.common.ReceiptStrip;
import com.example.expensemate.ui.sms.MessagePaste;
import com.example.expensemate.ui.common.Ui;
import com.example.expensemate.util.BillLedger;
import com.example.expensemate.util.Bills;
import com.example.expensemate.util.Currencies;
import com.example.expensemate.util.CurrencyTotals;
import com.example.expensemate.util.Dates;
import com.example.expensemate.util.Money;
import com.example.expensemate.util.Receipts;
import com.example.expensemate.viewmodel.AccountViewModel;
import com.example.expensemate.viewmodel.CategoryViewModel;
import com.example.expensemate.viewmodel.FundViewModel;
import com.example.expensemate.viewmodel.RecurringPaymentsViewModel;
import com.example.expensemate.viewmodel.TransactionViewModel;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The one place to add or edit an expense, an income, a move between funds or a transfer between accounts. */
public class TransactionFormSheet extends ExpandedSheet {
    private static final String ARG_EDIT_ID = "edit_id";
    private static final String ARG_AMOUNT = "amount";
    private static final String ARG_MESSAGE = "message";
    private static final String ARG_SENDER = "sender";
    // What a pattern read from the message, filled in before the person checks and saves it
    private static final String ARG_READ = "read";
    private static final String ARG_TYPE = "type";
    private static final String ARG_FUND = "fund";
    private static final String ARG_ACCOUNT = "account";
    private static final String ARG_CATEGORY = "category";
    private static final String ARG_RECEIVER = "receiver";
    private static final String ARG_EXCLUDED = "excluded";
    private static final String ARG_DATE = "date";
    private static final String ARG_DATE_WRITTEN = "date_written";
    private static final String ARG_PAIR = "pair";
    private static final String ARG_FROM_FUND = "from_fund";
    private static final String ARG_FROM_ACCOUNT = "from_account";
    private static final String NO_BILL = "None";
    private static final String PREFS = "transaction_form";
    private static final String PREF_LAST_PAIR = "last_pair"; // "move" or "transfer"

    private SheetTransactionFormBinding binding;
    private TransactionViewModel viewModel;
    private RecurringPaymentsViewModel billsViewModel;

    private final Calendar date = Calendar.getInstance();
    private final SimpleDateFormat dateFormat = Dates.withTime(Dates.DAY_MONTH_YEAR);
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    // What the money is for, and where it is; transfers have both on each side
    private PickRow<String> category;
    private PickRow<Long> fund;
    private PickRow<Long> account;
    private PickRow<Long> fromFund;
    private PickRow<Long> toFund;
    private PickRow<Long> fromAccount;
    private PickRow<Long> toAccount;
    private List<Fund> funds = new ArrayList<>();
    private List<Account> accounts = new ArrayList<>();
    private Map<Long, CurrencyTotals> fundBalances; // Null until they are known
    private Map<Long, CurrencyTotals> accountBalances;
    private List<Category> categories = new ArrayList<>();
    private List<RecurringPayment> bills = new ArrayList<>();
    private BillLedger billLedger = BillLedger.EMPTY;
    private String selectedCategory;
    // Guessed from past transactions for a row still waiting for review; shown picked, saved only if kept
    private String suggestedCategory;
    private Long suggestedBillId;
    private Transaction editing;
    private Transaction editingDebit;
    private Transaction editingCredit;
    private final Map<Long, Account> accountsById = new HashMap<>();
    private String mainCurrency = Currencies.fromLocale();
    private boolean manyCurrencies; // A move asks for its account only when accounts differ in currency
    private boolean editingChangesFund; // An older transfer that changed both fund and account
    private final ReceiptStrip receiptStrip = new ReceiptStrip(this, this::addPendingReceipt);
    private Context appContext;
    private List<Receipt> savedReceipts = new ArrayList<>();
    private final List<Receipt> addedReceipts = new ArrayList<>();
    private final Set<Long> removedReceiptIds = new HashSet<>();
    private boolean receiptsCommitted;

    /** Adds an expense or an income. */
    public static void showAdd(FragmentActivity activity) {
        new TransactionFormSheet().show(activity.getSupportFragmentManager(), "transaction_form");
    }

    /**
     * Adds a move between funds or a transfer between accounts, which have their own sheet so the everyday
     * one stays short. Opened from a fund it starts as a move out of it; from an account, a transfer out of
     * it; otherwise as whichever was used last.
     */
    public static void showMoveOrTransfer(FragmentActivity activity, @Nullable Long fromFundId,
            @Nullable Long fromAccountId) {
        Bundle args = new Bundle();
        args.putBoolean(ARG_PAIR, true);
        if (fromFundId != null) {
            args.putLong(ARG_FROM_FUND, fromFundId);
        }
        if (fromAccountId != null) {
            args.putLong(ARG_FROM_ACCOUNT, fromAccountId);
        }
        TransactionFormSheet sheet = new TransactionFormSheet();
        sheet.setArguments(args);
        sheet.show(activity.getSupportFragmentManager(), "transaction_form");
    }

    public static void showEdit(FragmentActivity activity, long transactionId) {
        Bundle args = new Bundle();
        args.putLong(ARG_EDIT_ID, transactionId);
        TransactionFormSheet sheet = new TransactionFormSheet();
        sheet.setArguments(args);
        sheet.show(activity.getSupportFragmentManager(), "transaction_form");
    }

    /**
     * Opens Add for a message no pattern could read, with the amount it seems to give, keeping the
     * message with the transaction.
     *
     * @param date when the message arrived or says it happened, or null for now
     */
    public static void showAddFromMessage(FragmentActivity activity, @Nullable Double amount, String message,
            @Nullable String sender, @Nullable Date date) {
        Bundle args = new Bundle();
        if (amount != null) {
            args.putDouble(ARG_AMOUNT, amount);
        }
        args.putString(ARG_MESSAGE, message);
        args.putString(ARG_SENDER, sender);
        if (date != null) {
            args.putLong(ARG_DATE, date.getTime());
            args.putBoolean(ARG_DATE_WRITTEN, true);
        }
        show(activity, args);
    }

    /**
     * Opens Add filled in with what a pattern read from a message, to be checked before it is saved.
     *
     * @param dateWritten whether the message said when it happened; if not, the date is today's
     */
    public static void showFromMessage(FragmentActivity activity, Transaction read, boolean dateWritten) {
        Bundle args = new Bundle();
        args.putBoolean(ARG_READ, true);
        args.putDouble(ARG_AMOUNT, read.getAmount());
        args.putString(ARG_MESSAGE, read.getSmsBody());
        args.putString(ARG_SENDER, read.getSmsSender());
        args.putString(ARG_TYPE, read.getTransactionType());
        if (read.getFundId() != null) {
            args.putLong(ARG_FUND, read.getFundId());
        }
        if (read.getAccountId() != null) {
            args.putLong(ARG_ACCOUNT, read.getAccountId());
        }
        args.putString(ARG_CATEGORY, read.getCategory());
        args.putString(ARG_RECEIVER, read.getReceiverName());
        args.putBoolean(ARG_EXCLUDED, read.isExcludedFromSummary());
        args.putLong(ARG_DATE, read.getDate().getTime());
        args.putBoolean(ARG_DATE_WRITTEN, dateWritten);
        show(activity, args);
    }

    private static void show(FragmentActivity activity, Bundle args) {
        if (activity.isFinishing() || activity.getSupportFragmentManager().isStateSaved()) {
            return;
        }
        TransactionFormSheet sheet = new TransactionFormSheet();
        sheet.setArguments(args);
        sheet.show(activity.getSupportFragmentManager(), "transaction_form");
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        binding = SheetTransactionFormBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        ViewModelProvider provider = new ViewModelProvider(requireActivity());
        viewModel = provider.get(TransactionViewModel.class);
        billsViewModel = provider.get(RecurringPaymentsViewModel.class);
        AccountViewModel accountViewModel = provider.get(AccountViewModel.class);
        FundViewModel fundViewModel = provider.get(FundViewModel.class);
        CategoryViewModel categoryViewModel = provider.get(CategoryViewModel.class);

        category = PickRow.category(binding.pickCategory);
        category.setOnPick(name -> selectedCategory = name);
        fund = PickRow.fund(binding.pickFund, "Fund");
        account = PickRow.account(binding.pickAccount, "Account");
        fromFund = PickRow.fund(binding.pickFromFund, "From fund");
        toFund = PickRow.fund(binding.pickToFund, "To fund");
        fromAccount = PickRow.account(binding.pickFromAccount, "From account");
        toAccount = PickRow.account(binding.pickToAccount, "To account");
        account.setOnChange(this::onCurrencyChanged);
        fromAccount.setOnChange(this::onCurrencyChanged);
        toAccount.setOnChange(this::onCurrencyChanged);
        binding.etReceived.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                binding.tilReceived.setError(null);
                updateSaveLabel();
            }
        });
        // Two sheets in one: expense or income, or a move or transfer. An edit is put in the right one once it loads
        showPairChoices(isPairSheet());
        boolean income = getArguments() != null && "CREDIT".equals(getArguments().getString(ARG_TYPE));
        binding.typeToggle.check(isPairSheet() ? firstPairButton() : income ? R.id.btnIncome : R.id.btnExpense);
        binding.typeToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                onTypeChanged();
            }
        });
        binding.rowDate.ivIcon.setImageResource(R.drawable.ic_calendar);
        binding.rowDate.tvLabel.setText("Date");
        showDate();
        binding.rowDate.getRoot().setOnClickListener(v -> Pickers.pickDateTime(getChildFragmentManager(), date,
                () -> {
                    showDate();
                    showBills();
                }));
        binding.rowMore.ivIcon.setImageResource(R.drawable.ic_add);
        binding.rowMore.tvValue.setText("More details");
        binding.rowMore.getRoot().setOnClickListener(v -> showMore());
        appContext = requireContext().getApplicationContext();
        receiptStrip.bind(binding.receipts, this::removeReceipt);
        receiptStrip.setVisible(!isPairMode());
        showReceipts();
        if (isEditing()) {
            loadReceipts(getArguments().getLong(ARG_EDIT_ID));
        }
        binding.etAmount.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                binding.tvAmountError.setVisibility(View.GONE);
                updateSaveLabel();
            }
        });
        binding.btnSave.setOnClickListener(v -> save());
        binding.etBill.setText(NO_BILL, false);

        Bundle args = getArguments();
        if (args != null && args.containsKey(ARG_AMOUNT)) {
            binding.etAmount.setText(Money.plain(args.getDouble(ARG_AMOUNT)));
        }
        showMessage(args);
        binding.btnPaste.setVisibility(!isEditing() && !isPairSheet() && !isFromMessage() ? View.VISIBLE : View.GONE);
        binding.btnPaste.setOnClickListener(v -> {
            FragmentActivity activity = requireActivity();
            dismiss();
            MessagePaste.fromClipboard(activity);
        });

        fundViewModel.getAllFunds().observe(getViewLifecycleOwner(), list -> {
            boolean firstFill = fund.selected() == null;
            funds = list;
            showFunds();
            if (!isEditing() && firstFill) {
                for (Fund each : list) {
                    if (each.isDefault()) {
                        fund.select(each.getId());
                        fromFund.select(each.getId());
                    }
                }
                if (args != null && args.containsKey(ARG_FROM_FUND)) {
                    fromFund.select(args.getLong(ARG_FROM_FUND));
                }
                if (args != null && args.containsKey(ARG_FUND)) {
                    fund.select(args.getLong(ARG_FUND));
                }
            }
            fillAccountsForEdit();
        });
        accountViewModel.getAllAccounts().observe(getViewLifecycleOwner(), list -> {
            for (Account each : list) {
                accountsById.put(each.getId(), each);
            }
            mainCurrency = Currencies.main(list);
            manyCurrencies = Currencies.inUse(list).size() > 1;
            boolean firstFill = account.selected() == null;
            accounts = list;
            showFunds(); // Their balances put the main currency first
            showAccounts();
            if (!isEditing() && firstFill) {
                // The account it goes to is left for the person to pick: the default would only be refused
                for (Account each : list) {
                    if (each.isDefault()) {
                        account.select(each.getId());
                        fromAccount.select(each.getId());
                    }
                }
                if (args != null && args.containsKey(ARG_FROM_ACCOUNT)) {
                    fromAccount.select(args.getLong(ARG_FROM_ACCOUNT));
                }
                if (args != null && args.containsKey(ARG_ACCOUNT)) {
                    account.select(args.getLong(ARG_ACCOUNT));
                }
            }
            fillAccountsForEdit();
            onTypeChanged();
        });
        fundViewModel.getBalances().observe(getViewLifecycleOwner(), list -> {
            fundBalances = CurrencyTotals.byId(list);
            showFunds();
        });
        accountViewModel.getBalances().observe(getViewLifecycleOwner(), list -> {
            accountBalances = CurrencyTotals.byId(list);
            showAccounts();
        });
        categoryViewModel.getAllCategories().observe(getViewLifecycleOwner(), list -> {
            categories = list;
            showCategories();
        });
        billsViewModel.getRecurringPayments().observe(getViewLifecycleOwner(), list -> {
            bills = list;
            showBills();
            fillBillForEdit();
        });
        billsViewModel.getPayments().observe(getViewLifecycleOwner(), payments -> {
            billLedger = BillLedger.of(payments);
            showBills();
        });

        if (isEditing()) {
            showMore();
            Ui.observeOnce(viewModel.getTransaction(args.getLong(ARG_EDIT_ID)), getViewLifecycleOwner(), this::loadForEdit);
        }
        if (!isEditing() && binding.etAmount.getText().length() == 0) {
            binding.etAmount.requestFocus();
        }
        onTypeChanged();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (binding.etAmount.hasFocus() && getDialog() != null && getDialog().getWindow() != null) {
            getDialog().getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }

    private void showDate() {
        boolean today = android.text.format.DateUtils.isToday(date.getTimeInMillis());
        binding.rowDate.tvValue.setText(today ? "Today, " + timeFormat.format(date.getTime())
                : dateFormat.format(date.getTime()));
    }

    private void showMore() {
        binding.groupMore.setVisibility(View.VISIBLE);
        binding.rowMore.getRoot().setVisibility(View.GONE);
    }

    private void showFunds() {
        List<PickerSheet.Option> options = PickerSheet.Option.funds(funds, fundBalances, mainCurrency);
        fund.setOptions(options);
        fromFund.setOptions(options);
        toFund.setOptions(options);
    }

    private void showAccounts() {
        List<PickerSheet.Option> options = PickerSheet.Option.accounts(accounts, accountBalances, mainCurrency);
        account.setOptions(options);
        fromAccount.setOptions(options);
        toAccount.setOptions(options);
    }

    private boolean isEditing() {
        return getArguments() != null && getArguments().containsKey(ARG_EDIT_ID);
    }

    /** Opened for a pasted, shared or scanned message, which is kept with the transaction. */
    private boolean isFromMessage() {
        return getArguments() != null && getArguments().getString(ARG_MESSAGE) != null;
    }

    /**
     * Shows the message above the form, so what was filled in can be checked against it. A message
     * no pattern reads offers to make one, so the next message like it is read without help.
     */
    private void showMessage(@Nullable Bundle args) {
        if (args == null || !isFromMessage()) {
            return;
        }
        String message = args.getString(ARG_MESSAGE).trim();
        boolean read = args.getBoolean(ARG_READ);
        binding.groupMessage.setVisibility(View.VISIBLE);
        binding.tvMessageTitle.setText(read ? "Read from your message" : "No pattern reads this message");
        binding.tvMessage.setText(message);
        binding.tvMessage.setOnClickListener(v -> binding.tvMessage.setMaxLines(
                binding.tvMessage.getMaxLines() == 3 ? Integer.MAX_VALUE : 3));
        binding.btnMakePattern.setVisibility(read ? View.GONE : View.VISIBLE);
        binding.btnMakePattern.setOnClickListener(v -> {
            if (requireActivity() instanceof com.example.expensemate.MainActivity) {
                ((com.example.expensemate.MainActivity) requireActivity()).openNewPattern(message);
            }
            dismiss();
        });

        if (args.containsKey(ARG_DATE)) {
            date.setTimeInMillis(args.getLong(ARG_DATE));
            showDate();
        }
        if (!args.getBoolean(ARG_DATE_WRITTEN)) {
            binding.tvMessageHint.setText("The message doesn't say when, so the date is today's. Change it if needed.");
            binding.tvMessageHint.setVisibility(View.VISIBLE);
        }
        if (read) {
            suggestedCategory = args.getString(ARG_CATEGORY);
            String receiver = args.getString(ARG_RECEIVER);
            if (receiver != null && !receiver.isEmpty()) {
                binding.etReceiver.setText(receiver);
                showMore();
            }
        }
    }

    private boolean isPairSheet() {
        return getArguments() != null && getArguments().getBoolean(ARG_PAIR);
    }

    /** Shows Move and Transfer, or Expense and Income: never all four, which crowded the sheet. */
    private void showPairChoices(boolean pair) {
        binding.btnExpense.setVisibility(pair ? View.GONE : View.VISIBLE);
        binding.btnIncome.setVisibility(pair ? View.GONE : View.VISIBLE);
        binding.btnMove.setVisibility(pair ? View.VISIBLE : View.GONE);
        binding.btnTransfer.setVisibility(pair ? View.VISIBLE : View.GONE);
    }

    // Opened from an account, a transfer out of it; from a fund, a move; otherwise as last time
    private int firstPairButton() {
        Bundle args = getArguments();
        if (args.containsKey(ARG_FROM_ACCOUNT)) {
            return R.id.btnTransfer;
        }
        if (args.containsKey(ARG_FROM_FUND)) {
            return R.id.btnMove;
        }
        String last = requireContext().getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
                .getString(PREF_LAST_PAIR, "move");
        return "transfer".equals(last) ? R.id.btnTransfer : R.id.btnMove;
    }

    private void loadForEdit(Transaction transaction) {
        if (transaction == null) {
            dismiss();
            return;
        }
        editing = transaction;
        binding.etAmount.setText(Money.plain(transaction.getAmount()));
        date.setTime(transaction.getDate());
        showDate();
        showBills();
        binding.etNote.setText(transaction.getDescription());
        binding.etReceiver.setText(transaction.getReceiverName());
        if (transaction.isTransfer()) {
            // Either kind can be turned into the other, but not into an expense or income
            showPairChoices(true);
            binding.typeToggle.check(R.id.btnTransfer);
            Ui.observeOnce(viewModel.getTransferLegs(transaction.getTransferGroupId()), getViewLifecycleOwner(), legs -> {
                for (Transaction leg : legs) {
                    if ("DEBIT".equals(leg.getTransactionType())) {
                        editingDebit = leg;
                    } else {
                        editingCredit = leg;
                    }
                }
                // A transfer saved before the two were told apart may change fund too, so it keeps both
                editingChangesFund = !Transfers.isMove(editingDebit, editingCredit)
                        && !Transfers.staysInFund(editingDebit, editingCredit);
                binding.typeToggle.check(Transfers.isMove(editingDebit, editingCredit) ? R.id.btnMove : R.id.btnTransfer);
                // The amount is what left; the row tapped may be the side that arrived, in another currency
                if (editingDebit != null) {
                    binding.etAmount.setText(Money.plain(editingDebit.getAmount()));
                }
                if (editingCredit != null && editingDebit != null
                        && !editingCredit.getCurrency().equals(editingDebit.getCurrency())) {
                    binding.etReceived.setText(Money.plain(editingCredit.getAmount()));
                }
                fillAccountsForEdit();
                onCurrencyChanged();
            });
        } else {
            binding.typeToggle.check("CREDIT".equals(transaction.getTransactionType())
                    ? R.id.btnIncome : R.id.btnExpense);
            if (!transaction.isNeedsReview()) {
                selectedCategory = transaction.getCategory();
            } else {
                suggestedCategory = transaction.getCategory();
            }
            showCategories();
            fillAccountsForEdit();
            fillBillForEdit();
            if (transaction.isNeedsReview() && transaction.getLinkedRecurringPaymentId() == null) {
                viewModel.suggestBill(transaction, billId -> {
                    if (binding != null && editing == transaction) {
                        suggestedBillId = billId;
                        fillBillForEdit();
                    }
                });
            }
        }
    }

    private void fillAccountsForEdit() {
        if (editing == null) {
            return;
        }
        if (editing.isTransfer()) {
            if (editingDebit != null && editingCredit != null) {
                fromFund.select(editingDebit.getFundId());
                toFund.select(editingCredit.getFundId());
                fromAccount.select(editingDebit.getAccountId());
                toAccount.select(editingCredit.getAccountId());
                account.select(editingDebit.getAccountId());
                fund.select(editingDebit.getFundId());
            }
        } else {
            fund.select(editing.getFundId());
            account.select(editing.getAccountId());
        }
    }

    /** Bills still owed come first, nearest due first, then ones done this month, latest paid first. */
    private void showBills() {
        List<String> names = new ArrayList<>();
        names.add(NO_BILL);
        for (RecurringPayment bill : Bills.sortForLinking(bills, billLedger, date)) {
            names.add(bill.getName());
        }
        Ui.setDropdownItems(binding.etBill, names);
    }

    private void fillBillForEdit() {
        if (editing == null) {
            return;
        }
        Long billId = editing.getLinkedRecurringPaymentId();
        // A suggestion never replaces a bill someone already picked
        if (billId == null && selectedBill() == null) {
            billId = suggestedBillId;
        }
        if (billId == null) {
            return;
        }
        for (RecurringPayment bill : bills) {
            if (bill.getId() == billId) {
                binding.etBill.setText(bill.getName(), false);
            }
        }
    }

    /** Between funds, inside one account. */
    private boolean isMoveMode() {
        return binding.typeToggle.getCheckedButtonId() == R.id.btnMove;
    }

    /** Between accounts. */
    private boolean isTransferMode() {
        return binding.typeToggle.getCheckedButtonId() == R.id.btnTransfer;
    }

    /** Either: saved as a debit and a credit. */
    private boolean isPairMode() {
        return isMoveMode() || isTransferMode();
    }

    private boolean isIncomeMode() {
        return binding.typeToggle.getCheckedButtonId() == R.id.btnIncome;
    }

    /**
     * Each kind asks only for what it changes. A move picks two funds; its account only sets the
     * currency, so it shows when accounts hold more than one. A transfer picks two accounts; the fund
     * stays the same on both sides, so it is not asked for.
     */
    private void onTypeChanged() {
        boolean move = isMoveMode();
        boolean transfer = isTransferMode();
        boolean pair = move || transfer;
        binding.pickCategory.getRoot().setVisibility(pair ? View.GONE : View.VISIBLE);
        binding.pickFund.getRoot().setVisibility(pair ? View.GONE : View.VISIBLE);
        binding.pickAccount.getRoot().setVisibility(!pair || (move && manyCurrencies) ? View.VISIBLE : View.GONE);
        boolean fundsShown = move || editingChangesFund;
        binding.pickFromFund.getRoot().setVisibility(fundsShown ? View.VISIBLE : View.GONE);
        binding.pickToFund.getRoot().setVisibility(fundsShown ? View.VISIBLE : View.GONE);
        binding.pickFromAccount.getRoot().setVisibility(transfer ? View.VISIBLE : View.GONE);
        binding.pickToAccount.getRoot().setVisibility(transfer ? View.VISIBLE : View.GONE);
        binding.tilReceiver.setVisibility(pair ? View.GONE : View.VISIBLE);
        binding.tilBill.setVisibility(pair ? View.GONE : View.VISIBLE);
        binding.rowMore.tvLabel.setText(pair ? "Note"
                : isIncomeMode() ? "Received from, note, bill, receipt" : "Paid to, note, bill, receipt");
        // A transfer is two rows, so a receipt would belong to only one side of it
        receiptStrip.setVisible(!pair);
        binding.tilReceiver.setHint(isIncomeMode() ? "Received from" : "Paid to");
        selectedCategoryStillValid();
        showCategories();
        onCurrencyChanged();
    }

    /** What an account holds, or the main currency when none is picked or it has none. */
    private String currencyOf(Long accountId) {
        Account picked = accountId != null ? accountsById.get(accountId) : null;
        String currency = picked != null ? picked.getCurrency() : null;
        return currency != null ? currency : mainCurrency;
    }

    /** The amount is in the currency of the account it comes from. */
    private String amountCurrency() {
        return currencyOf(isTransferMode() ? fromAccount.selected() : account.selected());
    }

    /** A transfer between accounts in different currencies arrives as a different amount. */
    private boolean crossCurrency() {
        return isTransferMode() && !currencyOf(fromAccount.selected()).equals(currencyOf(toAccount.selected()));
    }

    private void onCurrencyChanged() {
        if (binding == null) {
            return;
        }
        binding.tvCurrency.setText(Money.symbol(amountCurrency()));
        boolean cross = crossCurrency();
        binding.tilReceived.setVisibility(cross ? View.VISIBLE : View.GONE);
        if (cross) {
            String to = currencyOf(toAccount.selected());
            binding.tilReceived.setHint("Amount received, in " + to);
            binding.tilReceived.setPrefixText(Money.symbol(to));
        }
        updateSaveLabel();
    }

    private void selectedCategoryStillValid() {
        if (editing != null && !editing.isNeedsReview() && selectedCategory != null
                && selectedCategory.equals(editing.getCategory())) {
            return;
        }
        String type = isIncomeMode() ? "INCOME" : "EXPENSE";
        for (Category category : categories) {
            if (category.getName().equals(selectedCategory) && category.getType().equals(type)) {
                return;
            }
        }
        selectedCategory = null;
    }

    private void showCategories() {
        String type = isIncomeMode() ? "INCOME" : "EXPENSE";
        // Waits for the list so the default category, which nobody guessed, is never shown as picked
        if (suggestedCategory != null && selectedCategory == null && !categories.isEmpty()) {
            for (Category category : categories) {
                if (category.getName().equals(suggestedCategory) && category.getType().equals(type)
                        && !category.isDefault()) {
                    selectedCategory = suggestedCategory;
                }
            }
            suggestedCategory = null;
        }
        Set<String> names = new LinkedHashSet<>();
        for (Category category : categories) {
            if (category.getType().equals(type)) {
                names.add(category.getName());
            }
        }
        // A row saved under a category of the other type keeps it until someone changes it
        if (selectedCategory != null) {
            names.add(selectedCategory);
        }
        category.setOptions(PickerSheet.Option.categories(names));
        category.select(selectedCategory);
    }

    private void updateSaveLabel() {
        Double amount = Money.parse(binding.etAmount.getText().toString());
        if (isPairMode() && !isEditing() && amount != null) {
            binding.btnSave.setText((isMoveMode() ? "Move " : "Transfer ") + Money.format(amount, amountCurrency()));
        } else {
            binding.btnSave.setText("Save");
        }
    }

    private void save() {
        Double amount = Money.parse(binding.etAmount.getText().toString());
        if (amount == null) {
            binding.tvAmountError.setVisibility(View.VISIBLE);
            return;
        }
        if (isPairMode()) {
            saveTransfer(amount);
        } else {
            saveTransaction(amount);
        }
    }

    private void saveTransfer(double amount) {
        Long fromFundId;
        Long toFundId;
        Long fromAccountId;
        Long toAccountId;
        if (isMoveMode()) {
            // Both sides stay in one account, so only the funds change
            fromFundId = fromFund.selected();
            toFundId = toFund.selected();
            fromAccountId = account.selected();
            toAccountId = fromAccountId;
            boolean same = fromFundId != null && fromFundId.equals(toFundId);
            fromFund.setError(fromFundId == null ? "Choose the fund it comes from" : null);
            toFund.setError(toFundId == null ? "Choose the fund it goes to"
                    : same ? "Pick another fund" : null);
            account.setError(fromAccountId == null ? "Choose the account it sits in" : null);
            if (fromFundId == null || toFundId == null || fromAccountId == null || same) {
                return;
            }
        } else {
            fromAccountId = fromAccount.selected();
            toAccountId = toAccount.selected();
            boolean same = fromAccountId != null && fromAccountId.equals(toAccountId);
            fromAccount.setError(fromAccountId == null ? "Choose the account it leaves" : null);
            toAccount.setError(toAccountId == null ? "Choose the account it reaches"
                    : same ? "Pick another account" : null);
            if (editingChangesFund) {
                fromFundId = fromFund.selected();
                toFundId = toFund.selected();
            } else {
                // The money keeps its purpose: the fund it had, or everyday money for a new transfer
                fromFundId = fund.selected();
                toFundId = fromFundId;
            }
            if (fromAccountId == null || toAccountId == null || same || fromFundId == null || toFundId == null) {
                return;
            }
        }
        double received = amount;
        if (crossCurrency()) {
            Double typed = Money.parse(binding.etReceived.getText() == null ? null : binding.etReceived.getText().toString());
            binding.tilReceived.setError(typed == null ? "Enter what arrived" : null);
            if (typed == null) {
                return;
            }
            received = typed;
        }
        String note = binding.etNote.getText().toString().trim();
        if (editing != null) {
            if (editingDebit == null || editingCredit == null) {
                return;
            }
            viewModel.updateTransfer(updatedLeg(editingDebit, amount, fromFundId, fromAccountId, note),
                    updatedLeg(editingCredit, received, toFundId, toAccountId, note));
        } else {
            Transaction[] legs = Transfers.newPair(amount, fromFundId, toFundId, date.getTime(), note);
            legs[0].setAccountId(fromAccountId);
            legs[1].setAccountId(toAccountId);
            legs[1].setAmount(received);
            viewModel.insertTransfer(legs[0], legs[1]);
            requireContext().getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit()
                    .putString(PREF_LAST_PAIR, isMoveMode() ? "move" : "transfer").apply();
        }
        dismiss();
    }

    private Transaction updatedLeg(Transaction leg, double amount, long fundId, long accountId, String note) {
        Transaction copy = leg.copy();
        copy.setAmount(amount);
        copy.setFundId(fundId);
        copy.setAccountId(accountId);
        copy.setDescription(note);
        copy.setDate(date.getTime());
        return copy;
    }

    private void saveTransaction(double amount) {
        Long fundId = fund.selected();
        Long accountId = account.selected();
        fund.setError(fundId == null ? "Choose a fund" : null);
        account.setError(accountId == null ? "Choose an account" : null);
        if (fundId == null || accountId == null) {
            return;
        }
        if (selectedCategory == null) {
            category.setError("Choose a category");
            return;
        }

        Transaction row = editing != null ? editing.copy() : new Transaction();
        row.setAmount(amount);
        row.setTransactionType(isIncomeMode() ? "CREDIT" : "DEBIT");
        row.setDate(date.getTime());
        row.setCategory(selectedCategory);
        row.setFundId(fundId);
        row.setAccountId(accountId);
        row.setDescription(binding.etNote.getText().toString().trim());
        row.setReceiverName(binding.etReceiver.getText().toString().trim());
        row.setNeedsReview(false);

        RecurringPayment bill = selectedBill();
        row.setLinkedRecurringPaymentId(bill != null ? bill.getId() : null);

        // Receipts picked or removed here only count once the transaction is saved
        Context app = appContext;
        List<Receipt> toAttach = new ArrayList<>(addedReceipts);
        List<Receipt> toRemove = removedReceipts();
        receiptsCommitted = true;
        if (editing != null) {
            viewModel.updateTransaction(row);
            long id = editing.getId();
            Receipts.background(() -> commitReceipts(app, id, toAttach, toRemove));
        } else {
            Bundle args = getArguments();
            if (args != null && args.getString(ARG_MESSAGE) != null) {
                String message = args.getString(ARG_MESSAGE);
                row.setSmsBody(message);
                row.setSmsSender(args.getString(ARG_SENDER));
                row.setDedupKey(TransactionKeys.bodyKey(message));
                row.setMessageTime(date.getTimeInMillis());
                row.setSource(TransactionKeys.SOURCE_PASTE);
                row.setMatchKey(TransactionKeys.matchKey(amount, row.getTransactionType(), row.getReceiverName()));
                if (args.getBoolean(ARG_EXCLUDED)) {
                    row.setExcludedFromSummary(true);
                }
                // Like a captured message, the row reads as its message until a note says otherwise
                if (row.getDescription().isEmpty()) {
                    row.setDescription(message);
                }
            }
            if (toAttach.isEmpty()) {
                viewModel.insertTransaction(row);
            } else {
                viewModel.insertTransaction(row, id -> commitReceipts(app, id, toAttach, toRemove));
            }
        }
        dismiss();
    }

    private static void commitReceipts(Context app, long transactionId, List<Receipt> toAttach,
            List<Receipt> toRemove) {
        ReceiptService receipts = AppServices.get(app).receipts();
        if (!toAttach.isEmpty()) {
            Receipts.attach(receipts, transactionId, toAttach);
        }
        for (Receipt receipt : toRemove) {
            Receipts.remove(app, receipts, receipt);
        }
    }

    /****************************************************************************************************/
    // Receipts

    private void loadReceipts(long transactionId) {
        Ui.observeOnce(AppServices.get(appContext).receipts().forTransaction(transactionId),
                getViewLifecycleOwner(), list -> {
                    savedReceipts = list;
                    showReceipts();
                });
    }

    // Can arrive after the sheet has closed; then the file is not wanted
    private void addPendingReceipt(Receipt receipt) {
        if (binding == null || receiptsCommitted) {
            Context app = appContext;
            Receipts.background(() -> Receipts.discard(app, receipt));
            return;
        }
        addedReceipts.add(receipt);
        showReceipts();
    }

    private void removeReceipt(Receipt receipt) {
        if (addedReceipts.remove(receipt)) {
            Context app = appContext;
            Receipts.background(() -> Receipts.discard(app, receipt));
        } else {
            removedReceiptIds.add(receipt.getId());
        }
        showReceipts();
    }

    private List<Receipt> removedReceipts() {
        List<Receipt> removed = new ArrayList<>();
        for (Receipt receipt : savedReceipts) {
            if (removedReceiptIds.contains(receipt.getId())) {
                removed.add(receipt);
            }
        }
        return removed;
    }

    private void showReceipts() {
        List<Receipt> shown = new ArrayList<>();
        for (Receipt receipt : savedReceipts) {
            if (!removedReceiptIds.contains(receipt.getId())) {
                shown.add(receipt);
            }
        }
        shown.addAll(addedReceipts);
        receiptStrip.show(shown);
    }

    private RecurringPayment selectedBill() {
        String name = binding.etBill.getText().toString();
        for (RecurringPayment bill : bills) {
            if (bill.getName().equals(name)) {
                return bill;
            }
        }
        return null;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        receiptStrip.unbind();
        // Closed without saving: photos picked here go with it
        if (!receiptsCommitted && !addedReceipts.isEmpty()) {
            Context app = appContext;
            List<Receipt> unused = new ArrayList<>(addedReceipts);
            Receipts.background(() -> {
                for (Receipt receipt : unused) {
                    Receipts.discard(app, receipt);
                }
            });
            addedReceipts.clear();
        }
        binding = null;
    }
}
