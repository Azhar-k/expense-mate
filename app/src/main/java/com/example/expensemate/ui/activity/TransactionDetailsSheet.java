package com.example.expensemate.ui.activity;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;

import com.example.expensemate.R;
import com.example.expensemate.data.Account;
import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.AppServices;
import com.example.expensemate.data.Receipt;
import com.example.expensemate.data.Category;
import com.example.expensemate.data.Fund;
import com.example.expensemate.data.LoanSummary;
import com.example.expensemate.data.RecurringPayment;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.Transfers;
import com.example.expensemate.databinding.ItemAuditEntryBinding;
import com.example.expensemate.databinding.SheetTransactionDetailsBinding;
import com.example.expensemate.ui.audit.AuditNames;
import com.example.expensemate.ui.audit.AuditText;
import com.example.expensemate.ui.common.ExpandedSheet;
import com.example.expensemate.ui.common.ReceiptStrip;
import com.example.expensemate.ui.common.TransactionText;
import com.example.expensemate.ui.common.Ui;
import com.example.expensemate.ui.loans.LoanActions;
import com.example.expensemate.ui.loans.LoanDetailsSheet;
import com.example.expensemate.ui.loans.LoanForm;
import com.example.expensemate.util.Dates;
import com.example.expensemate.util.Money;
import com.example.expensemate.util.Receipts;
import com.example.expensemate.viewmodel.AccountViewModel;
import com.example.expensemate.viewmodel.CategoryViewModel;
import com.example.expensemate.viewmodel.FundViewModel;
import com.example.expensemate.viewmodel.LoanViewModel;
import com.example.expensemate.viewmodel.RecurringPaymentsViewModel;
import com.example.expensemate.viewmodel.TransactionViewModel;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Everything about one transaction, and every action on it, in one place. */
public class TransactionDetailsSheet extends ExpandedSheet {
    private static final String ARG_ID = "id";
    private static final String STATE_EDITED = "edited";

    private SheetTransactionDetailsBinding binding;
    private TransactionViewModel viewModel;
    private Transaction transaction;
    private List<Transaction> legs = new ArrayList<>();
    private List<Category> categories = new ArrayList<>();
    private List<RecurringPayment> bills = new ArrayList<>();
    // Fund and account ids can be equal, so each kind keeps its own list and names
    private Map<Long, String> fundNames = new HashMap<>();
    private Map<Long, String> accountNames = new HashMap<>();
    private List<Fund> funds = new ArrayList<>();
    private List<Account> accounts = new ArrayList<>();
    private List<LoanSummary> loans = new ArrayList<>();
    private LoanViewModel loanViewModel;
    private final SimpleDateFormat whenFormat = Dates.withTime(Dates.DAY_MONTH_YEAR);
    // Saved as soon as it is picked: the sheet has no Save button
    private final ReceiptStrip receipts = new ReceiptStrip(this, this::attachReceipt);
    private Context appContext;
    private AuditText auditText;
    private final AuditNames historyNames = new AuditNames();
    private List<AuditEntry> history = new ArrayList<>();
    private boolean historyOpen;
    private boolean edited;

    public static void show(FragmentActivity activity, long transactionId) {
        Bundle args = new Bundle();
        args.putLong(ARG_ID, transactionId);
        TransactionDetailsSheet sheet = new TransactionDetailsSheet();
        sheet.setArguments(args);
        sheet.show(activity.getSupportFragmentManager(), "transaction_details");
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        binding = SheetTransactionDetailsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        ViewModelProvider provider = new ViewModelProvider(requireActivity());
        viewModel = provider.get(TransactionViewModel.class);

        binding.btnEdit.setOnClickListener(v -> {
            FragmentActivity activity = requireActivity();
            long id = transaction.getId();
            dismiss();
            TransactionFormSheet.showEdit(activity, id);
        });
        binding.btnDelete.setOnClickListener(v -> {
            FragmentActivity activity = requireActivity();
            Transaction toDelete = transaction;
            dismiss();
            Ui.deleteWithUndo(activity, viewModel, toDelete);
        });
        binding.btnOk.setOnClickListener(v -> dismiss());
        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_EDITED)) {
            markEdited();
        }
        binding.switchCount.setOnClickListener(v -> edit(() -> viewModel.setExcludedFromSummary(transaction.getId(),
                !binding.switchCount.isChecked())));

        Context app = requireContext().getApplicationContext();
        appContext = app;
        receipts.bind(binding.receipts, receipt -> edit(() -> Receipts.background(
                () -> Receipts.remove(app, AppServices.get(app).receipts(), receipt))));
        receipts.setVisible(false); // Until the row is known not to be a transfer
        AppServices.get(app).receipts().forTransaction(requireArguments().getLong(ARG_ID))
                .observe(getViewLifecycleOwner(), receipts::show);
        auditText = new AuditText(app);
        auditText.setNames(historyNames);
        binding.tvHistory.setOnClickListener(v -> {
            historyOpen = !historyOpen;
            renderHistory();
        });
        AppServices.get(app).audit().transactionHistory(requireArguments().getLong(ARG_ID))
                .observe(getViewLifecycleOwner(), list -> {
                    history = list;
                    renderHistory();
                });

        provider.get(AccountViewModel.class).getAllAccounts().observe(getViewLifecycleOwner(), accounts -> {
            Map<Long, String> names = new HashMap<>();
            for (Account account : accounts) {
                names.put(account.getId(), account.getName());
            }
            accountNames = names;
            this.accounts = accounts;
            historyNames.setAccounts(accounts);
            render();
        });
        provider.get(FundViewModel.class).getAllFunds().observe(getViewLifecycleOwner(), funds -> {
            Map<Long, String> names = new HashMap<>();
            for (Fund fund : funds) {
                names.put(fund.getId(), fund.getName());
            }
            fundNames = names;
            this.funds = funds;
            historyNames.setFunds(funds);
            render();
        });
        provider.get(CategoryViewModel.class).getAllCategories().observe(getViewLifecycleOwner(), list -> {
            categories = list;
            render();
        });
        provider.get(RecurringPaymentsViewModel.class).getRecurringPayments().observe(getViewLifecycleOwner(), list -> {
            bills = list;
            historyNames.setBills(list);
            render();
        });
        loanViewModel = provider.get(LoanViewModel.class);
        loanViewModel.getLoans().observe(getViewLifecycleOwner(), list -> {
            loans = list;
            historyNames.setLoans(list);
            render();
        });
        viewModel.getTransaction(requireArguments().getLong(ARG_ID)).observe(getViewLifecycleOwner(), row -> {
            if (row == null) {
                dismissAllowingStateLoss();
                return;
            }
            boolean firstLoad = transaction == null;
            transaction = row;
            if (firstLoad && row.isTransfer()) {
                viewModel.getTransferLegs(row.getTransferGroupId()).observe(getViewLifecycleOwner(), list -> {
                    legs = list;
                    render();
                });
            }
            render();
        });
    }

    /** Closed, it only counts the changes; open, it lists them oldest first, each with when and who. */
    private void renderHistory() {
        if (binding == null) {
            return;
        }
        int count = history.size();
        binding.tvHistory.setText(count == 0 ? getString(R.string.audit_history)
                : count == 1 ? getString(R.string.audit_history_one) : getString(R.string.audit_history_count, count));
        binding.historyList.removeAllViews();
        binding.historyList.setVisibility(historyOpen ? View.VISIBLE : View.GONE);
        if (!historyOpen) {
            return;
        }
        if (history.isEmpty()) {
            addHistoryRow(null, getString(R.string.audit_history_none));
            return;
        }
        boolean deleted = false;
        for (int i = history.size() - 1; i >= 0; i--) {
            AuditEntry entry = history.get(i);
            boolean own = !"receipts".equals(entry.getTableName());
            String title = auditText.inTransaction(entry, own && deleted) + " \u00b7 "
                    + auditText.origin(entry.getOrigin());
            if (own) {
                deleted = AuditEntry.DELETE.equals(entry.getAction());
            }
            List<String> lines = new ArrayList<>();
            lines.add(auditText.when(entry.getAt()));
            lines.addAll(auditText.details(entry));
            addHistoryRow(title, android.text.TextUtils.join("\n", lines));
        }
    }

    private void addHistoryRow(@Nullable String title, String details) {
        ItemAuditEntryBinding row = ItemAuditEntryBinding.inflate(getLayoutInflater(), binding.historyList, false);
        row.tvTitle.setVisibility(title == null ? View.GONE : View.VISIBLE);
        row.tvTitle.setText(title);
        row.tvDetails.setText(details);
        binding.historyList.addView(row.getRoot());
    }

    private void render() {
        if (transaction == null || binding == null) {
            return;
        }
        binding.tvWhen.setText(whenFormat.format(transaction.getDate()));
        binding.details.removeAllViews();
        // A transfer is two rows, so a receipt would belong to only one side of it
        receipts.setVisible(!transaction.isTransfer());
        if (transaction.isTransfer()) {
            renderTransfer();
        } else {
            renderTransaction();
        }
    }

    private void renderTransfer() {
        Transaction debit = null;
        Transaction credit = null;
        for (Transaction leg : legs) {
            if ("DEBIT".equals(leg.getTransactionType())) {
                debit = leg;
            } else {
                credit = leg;
            }
        }
        boolean move = Transfers.isMove(debit, credit);
        Ui.styleIconTile(binding.ivIcon, move ? R.drawable.ic_move : R.drawable.ic_swap,
                R.color.transfer_container, R.color.transfer);
        binding.tvTitle.setText(TransactionText.transferRoute(fundNames, accountNames, debit, credit));
        binding.tvAmount.setText(TransactionText.transferAmount(transaction, debit, credit));
        binding.tvAmount.setTextColor(requireContext().getColor(R.color.transfer));
        binding.groupCategory.setVisibility(View.GONE);
        binding.rowLoan.setVisibility(View.GONE);
        binding.rowCount.setVisibility(View.GONE);
        binding.tvMessage.setVisibility(View.GONE);
        if (move) {
            Ui.addKeyValue(binding.details, "Type", "Move between funds");
            Ui.addKeyValue(binding.details, "From fund", TransactionText.fundName(fundNames, debit.getFundId()));
            Ui.addKeyValue(binding.details, "To fund", TransactionText.fundName(fundNames, credit.getFundId()));
            Ui.addKeyValue(binding.details, "Account", TransactionText.accountName(accountNames, debit.getAccountId()));
        } else if (debit != null && credit != null) {
            Ui.addKeyValue(binding.details, "Type", "Transfer between accounts");
            Ui.addKeyValue(binding.details, "From account", TransactionText.accountName(accountNames, debit.getAccountId()));
            Ui.addKeyValue(binding.details, "To account", TransactionText.accountName(accountNames, credit.getAccountId()));
            if (Transfers.staysInFund(debit, credit)) {
                Ui.addKeyValue(binding.details, "Fund", TransactionText.fundName(fundNames, debit.getFundId()));
            } else {
                Ui.addKeyValue(binding.details, "From fund", TransactionText.fundName(fundNames, debit.getFundId()));
                Ui.addKeyValue(binding.details, "To fund", TransactionText.fundName(fundNames, credit.getFundId()));
            }
        }
        if (TransactionText.hasText(transaction.getDescription())) {
            Ui.addKeyValue(binding.details, "Note", transaction.getDescription());
        }
        Ui.addKeyValue(binding.details, "In your totals", move
                ? "No, it only changes what the money is for. Your account balance stays the same."
                : "No, it only moves your own money between accounts");
    }

    private void renderTransaction() {
        boolean credit = "CREDIT".equals(transaction.getTransactionType());
        Ui.styleIconTile(binding.ivIcon, TransactionText.categoryIcon(transaction.getCategory()),
                credit ? R.color.primary_container : R.color.surface_variant,
                credit ? R.color.primary : R.color.on_surface);
        binding.tvTitle.setText(TransactionText.title(transaction));
        binding.tvAmount.setText(credit ? Money.credit(transaction.getAmount(), transaction.getCurrency()) : Money.debit(transaction.getAmount(), transaction.getCurrency()));
        binding.tvAmount.setTextColor(requireContext().getColor(credit ? R.color.credit : R.color.on_surface));

        binding.groupCategory.setVisibility(View.VISIBLE);
        buildCategoryChips(credit);
        buildFundChips(transaction.getFundId());
        buildAccountChips(transaction.getAccountId());

        if (TransactionText.hasText(transaction.getReceiverName())) {
            Ui.addKeyValue(binding.details, credit ? "Received from" : "Paid to", transaction.getReceiverName());
        }
        Ui.addKeyValue(binding.details, "Linked bill", linkedBillName());
        renderLoan(credit);

        binding.rowCount.setVisibility(View.VISIBLE);
        binding.switchCount.setChecked(!transaction.isExcludedFromSummary());

        String message = transaction.getSmsBody();
        boolean hasMessage = TransactionText.hasText(message);
        binding.tvMessage.setVisibility(hasMessage ? View.VISIBLE : View.GONE);
        if (hasMessage) {
            binding.tvMessage.setText("From your message: " + message);
        } else if (TransactionText.hasText(transaction.getDescription())) {
            Ui.addKeyValue(binding.details, "Note", transaction.getDescription());
        }
    }

    // A debit can start a loan; a credit can pay one back
    private void renderLoan(boolean credit) {
        binding.rowLoan.setVisibility(View.VISIBLE);
        LoanSummary linked = linkedLoan();
        binding.btnLoanUnlink.setVisibility(linked != null ? View.VISIBLE : View.GONE);
        if (linked != null) {
            binding.tvLoan.setText((credit ? "Return from " : "Lent to ") + linked.loan.getPerson());
            binding.btnLoan.setText("Open");
            binding.btnLoan.setOnClickListener(v -> {
                FragmentActivity activity = requireActivity();
                dismiss();
                LoanDetailsSheet.show(activity, linked.loan.getId());
            });
            binding.btnLoanUnlink.setOnClickListener(v -> edit(() -> loanViewModel.unlink(transaction.getId())));
        } else if (credit) {
            binding.tvLoan.setText("Did someone pay you back?");
            binding.btnLoan.setText("Mark as a return");
            binding.btnLoan.setOnClickListener(
                    v -> LoanActions.pickLoanForReturn(requireActivity(), transaction, loans));
        } else {
            binding.tvLoan.setText("Lent this to someone?");
            binding.btnLoan.setText("Track as lent");
            binding.btnLoan.setOnClickListener(v -> {
                FragmentActivity activity = requireActivity();
                Transaction from = transaction;
                dismiss();
                LoanForm.showFromTransaction(activity, from);
            });
        }
    }

    @Nullable
    private LoanSummary linkedLoan() {
        Long loanId = transaction.getLoanId();
        if (loanId != null) {
            for (LoanSummary summary : loans) {
                if (summary.loan.getId() == loanId) {
                    return summary;
                }
            }
        }
        return null;
    }

    private String linkedBillName() {
        Long billId = transaction.getLinkedRecurringPaymentId();
        if (billId != null) {
            for (RecurringPayment bill : bills) {
                if (bill.getId() == billId) {
                    return bill.getName();
                }
            }
        }
        return "None";
    }

    private void buildCategoryChips(boolean credit) {
        binding.chipsCategory.removeAllViews();
        String type = credit ? "INCOME" : "EXPENSE";
        Set<String> names = new LinkedHashSet<>();
        // A row waiting for review shows its default first, unselected until someone confirms it
        names.add(transaction.getCategory());
        for (Category category : categories) {
            if (category.getType().equals(type)) {
                names.add(category.getName());
            }
        }
        for (String name : names) {
            Chip chip = new Chip(requireContext(), null, com.google.android.material.R.attr.chipStyle);
            chip.setText(name);
            chip.setCheckable(true);
            chip.setCheckedIconVisible(false);
            chip.setChecked(!transaction.isNeedsReview() && name.equals(transaction.getCategory()));
            chip.setOnClickListener(v -> edit(() -> viewModel.setCategory(transaction, name)));
            binding.chipsCategory.addView(chip);
        }
    }

    // The current choice comes first, so it is in view without scrolling
    private void buildFundChips(Long selected) {
        ChipGroup group = binding.chipsFund;
        group.removeAllViews();
        for (Fund fund : funds) {
            if (selected != null && fund.getId() == selected) {
                addChip(group, fund.getName(), true, () -> viewModel.setFund(transaction.getId(), fund.getId()));
            }
        }
        for (Fund fund : funds) {
            if (selected == null || fund.getId() != selected) {
                addChip(group, fund.getName(), false, () -> viewModel.setFund(transaction.getId(), fund.getId()));
            }
        }
    }

    private void buildAccountChips(Long selected) {
        ChipGroup group = binding.chipsAccount;
        group.removeAllViews();
        for (Account account : accounts) {
            if (selected != null && account.getId() == selected) {
                addChip(group, account.getName(), true,
                        () -> viewModel.setAccount(transaction.getId(), account.getId()));
            }
        }
        for (Account account : accounts) {
            if (selected == null || account.getId() != selected) {
                addChip(group, account.getName(), false,
                        () -> viewModel.setAccount(transaction.getId(), account.getId()));
            }
        }
    }

    private void addChip(ChipGroup group, String name, boolean checked, Runnable onPick) {
        Chip chip = new Chip(requireContext(), null, com.google.android.material.R.attr.chipStyle);
        chip.setText(name);
        chip.setCheckable(true);
        chip.setCheckedIconVisible(false);
        chip.setChecked(checked);
        chip.setOnClickListener(v -> edit(onPick));
        group.addView(chip);
    }

    // Can arrive after the sheet has closed, so it needs nothing from the view
    private void attachReceipt(Receipt receipt) {
        if (binding != null) {
            markEdited();
        }
        Context app = appContext;
        long id = requireArguments().getLong(ARG_ID);
        Receipts.background(() -> Receipts.attach(AppServices.get(app).receipts(), id, List.of(receipt)));
    }

    /** Every change in the sheet saves at once; the first one also offers OK to close it. */
    private void edit(Runnable change) {
        change.run();
        markEdited();
    }

    private void markEdited() {
        edited = true;
        binding.btnOk.setVisibility(View.VISIBLE);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_EDITED, edited);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        receipts.unbind();
        binding = null;
    }
}
