package com.example.expensemate.ui.common;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.expensemate.R;
import com.example.expensemate.data.Account;
import com.example.expensemate.data.Fund;
import com.example.expensemate.data.RecurringPayment;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.databinding.ItemActivityRowBinding;
import com.example.expensemate.databinding.ItemDayHeaderBinding;
import com.example.expensemate.util.Currencies;
import com.example.expensemate.util.Money;
import com.example.expensemate.viewmodel.ActivityRow;

import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Compact transaction rows grouped by day, used by Activity and by fund and account details. */
public class ActivityAdapter extends ListAdapter<ActivityRow, RecyclerView.ViewHolder> {
    private static final int TYPE_HEADER = 0;
    private static final int TYPE_ROW = 1;

    public interface OnRowClickListener {
        void onRowClick(ActivityRow row);
    }

    private final OnRowClickListener listener;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.getDefault());
    // Fund and account ids can be equal, so each kind has its own names
    private Map<Long, String> fundNames = new HashMap<>();
    private Map<Long, String> accountNames = new HashMap<>();
    private Map<Long, String> billNames = new HashMap<>();
    private String mainCurrency;

    public ActivityAdapter(OnRowClickListener listener) {
        super(new DiffUtil.ItemCallback<ActivityRow>() {
            @Override
            public boolean areItemsTheSame(@NonNull ActivityRow oldItem, @NonNull ActivityRow newItem) {
                return oldItem.sameItem(newItem);
            }

            @Override
            public boolean areContentsTheSame(@NonNull ActivityRow oldItem, @NonNull ActivityRow newItem) {
                return oldItem.sameContent(newItem);
            }
        });
        this.listener = listener;
    }

    public void setFunds(List<Fund> funds) {
        Map<Long, String> names = new HashMap<>();
        for (Fund fund : funds) {
            names.put(fund.getId(), fund.getName());
        }
        fundNames = names;
        notifyDataSetChanged();
    }

    public void setAccounts(List<Account> accounts) {
        Map<Long, String> names = new HashMap<>();
        for (Account account : accounts) {
            names.put(account.getId(), account.getName());
        }
        accountNames = names;
        mainCurrency = Currencies.main(accounts);
        notifyDataSetChanged();
    }

    public void setBills(List<RecurringPayment> bills) {
        Map<Long, String> names = new HashMap<>();
        for (RecurringPayment bill : bills) {
            names.put(bill.getId(), bill.getName());
        }
        billNames = names;
        notifyDataSetChanged();
    }

    /**
     * Shows new rows. A row's corners and divider depend on its neighbours, which can change
     * without the row itself changing, so every row is drawn again once the list has settled.
     */
    /**
     * @param scrollToTop  for a new filter, which starts the list again
     * @param revealAdded  just after the person added something, so the list goes to it wherever it landed
     */
    public void submit(List<ActivityRow> rows, boolean scrollToTop, boolean revealAdded, RecyclerView recyclerView) {
        // A row added above the top would otherwise sit just out of sight, as the list keeps its place
        boolean atTop = !recyclerView.canScrollVertically(-1);
        java.util.Set<String> before = new java.util.HashSet<>();
        for (ActivityRow row : getCurrentList()) {
            before.add(row.key());
        }
        submitList(rows, () -> {
            notifyItemRangeChanged(0, getItemCount());
            int added = firstNewRow(rows, before);
            if (scrollToTop || (atTop && added >= 0 && added <= 1)) {
                recyclerView.scrollToPosition(0);
            } else if (revealAdded && added >= 0 && !before.isEmpty()) {
                // From its day heading, so the row reads with its date
                recyclerView.smoothScrollToPosition(Math.max(0, added - 1));
            }
        });
    }

    private static int firstNewRow(List<ActivityRow> rows, java.util.Set<String> before) {
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).isHeader() && !before.contains(rows.get(i).key())) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        // Redrawing every row must not make the whole list flash
        if (recyclerView.getItemAnimator() instanceof androidx.recyclerview.widget.SimpleItemAnimator) {
            ((androidx.recyclerview.widget.SimpleItemAnimator) recyclerView.getItemAnimator())
                    .setSupportsChangeAnimations(false);
        }
    }

    public ActivityRow rowAt(int position) {
        return getItem(position);
    }

    @Override
    public int getItemViewType(int position) {
        return getItem(position).isHeader() ? TYPE_HEADER : TYPE_ROW;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderHolder(ItemDayHeaderBinding.inflate(inflater, parent, false));
        }
        return new RowHolder(ItemActivityRowBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        ActivityRow row = getItem(position);
        if (holder instanceof HeaderHolder) {
            ((HeaderHolder) holder).bind(row, mainCurrency);
        } else {
            boolean first = position == 0 || getItem(position - 1).isHeader();
            boolean last = position == getItemCount() - 1 || getItem(position + 1).isHeader();
            ((RowHolder) holder).bind(row, first, last);
        }
    }

    private static class HeaderHolder extends RecyclerView.ViewHolder {
        private final ItemDayHeaderBinding binding;

        HeaderHolder(ItemDayHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(ActivityRow row, String mainCurrency) {
            binding.tvDay.setText(row.dayLabel);
            binding.tvNet.setText(row.dayNet.signed(mainCurrency));
        }
    }

    private class RowHolder extends RecyclerView.ViewHolder {
        private final ItemActivityRowBinding binding;

        RowHolder(ItemActivityRowBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            binding.getRoot().setOnClickListener(v -> {
                int position = getAdapterPosition();
                if (position != RecyclerView.NO_POSITION) {
                    listener.onRowClick(getItem(position));
                }
            });
        }

        void bind(ActivityRow row, boolean first, boolean last) {
            Context context = itemView.getContext();
            itemView.setBackgroundResource(first && last ? R.drawable.bg_row_single
                    : first ? R.drawable.bg_row_top : last ? R.drawable.bg_row_bottom : R.drawable.bg_row_middle);
            binding.divider.setVisibility(last ? View.GONE : View.VISIBLE);
            binding.tvTag.setVisibility(View.GONE);

            Transaction transaction = row.transaction;
            String time = timeFormat.format(transaction.getDate());
            int amountColor = R.color.on_surface;

            binding.tvTime.setText(time);
            binding.tvSubtitle.setVisibility(row.isTransfer() ? View.VISIBLE : View.GONE);
            binding.pills.setVisibility(row.isTransfer() ? View.GONE : View.VISIBLE);

            if (row.isTransfer()) {
                Ui.styleIconTile(binding.ivIcon, row.isMove() ? R.drawable.ic_move : R.drawable.ic_swap,
                        R.color.transfer_container, R.color.transfer);
                binding.tvTitle.setText(transferTitle(row));
                binding.tvSubtitle.setText(TransactionText.transferKind(fundNames, row.debitLeg, row.creditLeg));
                binding.tvAmount.setText(TransactionText.transferAmount(transaction, row.debitLeg, row.creditLeg));
                amountColor = R.color.transfer;
            } else {
                binding.tvTitle.setText(TransactionText.title(transaction));
                boolean credit = "CREDIT".equals(transaction.getTransactionType());
                if (transaction.isNeedsReview()) {
                    Ui.styleIconTile(binding.ivIcon, R.drawable.ic_tag, R.color.warning_container, R.color.warning);
                    // The category is only a placeholder until someone picks one, so ask for it instead
                    binding.pillCategory.setText("Needs category");
                    binding.pillCategory.setBackgroundResource(R.drawable.bg_pill_warning);
                    binding.pillCategory.setTextColor(ContextCompat.getColor(context, R.color.warning));
                } else {
                    if (credit) {
                        Ui.styleIconTile(binding.ivIcon, TransactionText.categoryIcon(transaction.getCategory()),
                                R.color.primary_container, R.color.primary);
                    } else {
                        Ui.styleIconTile(binding.ivIcon, TransactionText.categoryIcon(transaction.getCategory()),
                                R.color.surface_variant, R.color.on_surface);
                    }
                    binding.pillCategory.setText(transaction.getCategory());
                    binding.pillCategory.setBackgroundResource(R.drawable.bg_pill_category);
                    binding.pillCategory.setTextColor(ContextCompat.getColor(context, R.color.on_primary_container));
                }
                binding.pillFund.setText(TransactionText.fundName(fundNames, transaction.getFundId()));
                Long accountId = transaction.getAccountId();
                binding.pillAccount.setVisibility(accountId != null ? View.VISIBLE : View.GONE);
                binding.pillAccount.setText(TransactionText.accountName(accountNames, accountId));
                // A link to a bill that was since deleted names nothing, so it shows no pill
                Long billId = transaction.getLinkedRecurringPaymentId();
                String billName = billId != null ? billNames.get(billId) : null;
                binding.pillBill.setVisibility(billName != null ? View.VISIBLE : View.GONE);
                binding.pillBill.setText(billName);
                binding.tvAmount.setText(credit ? Money.credit(transaction.getAmount(), transaction.getCurrency())
                        : Money.debit(transaction.getAmount(), transaction.getCurrency()));
                if (credit) {
                    amountColor = R.color.credit;
                }
                if (transaction.isExcludedFromSummary()) {
                    amountColor = R.color.on_surface_variant;
                    binding.tvTag.setVisibility(View.VISIBLE);
                }
            }
            binding.tvAmount.setTextColor(ContextCompat.getColor(context, amountColor));
        }

        private String transferTitle(ActivityRow row) {
            return TransactionText.transferRoute(fundNames, accountNames, row.debitLeg, row.creditLeg);
        }
    }
}
