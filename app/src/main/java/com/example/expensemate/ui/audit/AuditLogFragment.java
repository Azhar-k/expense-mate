package com.example.expensemate.ui.audit;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.expensemate.R;
import com.example.expensemate.data.AuditEntry;
import com.example.expensemate.databinding.FragmentAuditLogBinding;
import com.example.expensemate.databinding.ItemAuditBatchBinding;
import com.example.expensemate.databinding.ItemAuditEntryBinding;
import com.example.expensemate.domain.AuditService;
import com.example.expensemate.viewmodel.AccountViewModel;
import com.example.expensemate.viewmodel.AuditViewModel;
import com.example.expensemate.viewmodel.CategoryViewModel;
import com.example.expensemate.viewmodel.FundViewModel;
import com.example.expensemate.viewmodel.LoanViewModel;
import com.example.expensemate.viewmodel.RecurringPaymentsViewModel;
import com.google.android.material.chip.Chip;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Every change to the app's data, newest first, one card per change someone or something made. */
public class AuditLogFragment extends Fragment {
    /** The tables a chip can narrow the list to, in the order the chips show. */
    private static final List<String> TABLES = Arrays.asList("transactions", "accounts", "funds", "categories",
            "recurring_payments", "bill_payments", "loans", "budgets", "message_patterns", "receipts");

    private FragmentAuditLogBinding binding;
    private AuditViewModel viewModel;
    private AuditText text;
    private final Adapter adapter = new Adapter();
    private final AuditNames names = new AuditNames();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        binding = FragmentAuditLogBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        viewModel = new ViewModelProvider(this).get(AuditViewModel.class);
        text = new AuditText(requireContext());
        binding.list.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.list.setAdapter(adapter);

        addChip(null, getString(R.string.audit_all));
        for (String table : TABLES) {
            addChip(table, text.table(table));
        }
        binding.chipsTable.setOnCheckedStateChangeListener((group, checked) -> applyFilter());

        binding.btnClearSearch.setOnClickListener(v -> binding.etSearch.setText(""));
        binding.etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                binding.btnClearSearch.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                applyFilter();
            }
        });

        viewModel.getEntries().observe(getViewLifecycleOwner(), this::show);

        // Each list that names rows redraws the cards as it arrives
        text.setNames(names);
        ViewModelProvider shared = new ViewModelProvider(requireActivity());
        viewModel.getTransactions().observe(getViewLifecycleOwner(), list -> {
            names.setTransactions(list);
            adapter.notifyDataSetChanged();
        });
        shared.get(AccountViewModel.class).getAllAccounts().observe(getViewLifecycleOwner(), list -> {
            names.setAccounts(list);
            adapter.notifyDataSetChanged();
        });
        shared.get(FundViewModel.class).getAllFunds().observe(getViewLifecycleOwner(), list -> {
            names.setFunds(list);
            adapter.notifyDataSetChanged();
        });
        shared.get(CategoryViewModel.class).getAllCategories().observe(getViewLifecycleOwner(), list -> {
            names.setCategories(list);
            adapter.notifyDataSetChanged();
        });
        shared.get(RecurringPaymentsViewModel.class).getRecurringPayments().observe(getViewLifecycleOwner(), list -> {
            names.setBills(list);
            adapter.notifyDataSetChanged();
        });
        shared.get(LoanViewModel.class).getLoans().observe(getViewLifecycleOwner(), list -> {
            names.setLoans(list);
            adapter.notifyDataSetChanged();
        });
    }

    private void addChip(@Nullable String table, String label) {
        Chip chip = (Chip) getLayoutInflater().inflate(R.layout.item_filter_chip, binding.chipsTable, false);
        chip.setId(View.generateViewId());
        chip.setText(label);
        chip.setTag(table);
        binding.chipsTable.addView(chip);
        if (TextUtils.equals(table, viewModel.getTable())) {
            chip.setChecked(true);
        }
    }

    private void applyFilter() {
        int checked = binding.chipsTable.getCheckedChipId();
        View chip = checked == View.NO_ID ? null : binding.chipsTable.findViewById(checked);
        String table = chip == null ? null : (String) chip.getTag();
        viewModel.setFilter(table, binding.etSearch.getText().toString());
    }

    private void show(List<AuditEntry> entries) {
        names.learn(entries);
        List<List<AuditEntry>> batches = new ArrayList<>();
        List<AuditEntry> batch = null;
        for (AuditEntry entry : entries) {
            if (batch == null || batch.get(0).getBatch() != entry.getBatch()) {
                batch = new ArrayList<>();
                batches.add(batch);
            }
            batch.add(entry);
        }
        adapter.batches = batches;
        adapter.footer = entries.size() >= AuditService.SHOWN
                ? getString(R.string.audit_more_hidden, AuditService.SHOWN) : null;
        adapter.notifyDataSetChanged();
        boolean filtered = binding.chipsTable.getCheckedChipId() != View.NO_ID
                && binding.chipsTable.findViewById(binding.chipsTable.getCheckedChipId()).getTag() != null
                || binding.etSearch.length() > 0;
        binding.tvEmpty.setText(filtered ? R.string.audit_empty_filtered : R.string.audit_empty);
        binding.tvEmpty.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    /****************************************************************************************************/

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        List<List<AuditEntry>> batches = new ArrayList<>();
        @Nullable
        String footer;

        @Override
        public int getItemCount() {
            return batches.size() + (footer == null ? 0 : 1);
        }

        @Override
        public int getItemViewType(int position) {
            return position < batches.size() ? 0 : 1;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == 1) {
                View note = inflater.inflate(R.layout.item_audit_entry, parent, false);
                return new RecyclerView.ViewHolder(note) {
                };
            }
            ItemAuditBatchBinding card = ItemAuditBatchBinding.inflate(inflater, parent, false);
            card.getRoot().setTag(card);
            return new RecyclerView.ViewHolder(card.getRoot()) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (position >= batches.size()) {
                ItemAuditEntryBinding note = ItemAuditEntryBinding.bind(holder.itemView);
                note.tvTitle.setVisibility(View.GONE);
                note.tvDetails.setText(footer);
                note.getRoot().setPadding(4, 24, 4, 0);
                return;
            }
            List<AuditEntry> batch = batches.get(position);
            ItemAuditBatchBinding card = (ItemAuditBatchBinding) holder.itemView.getTag();
            AuditEntry first = batch.get(0);
            card.tvWhen.setText(text.when(first.getAt()) + " · " + text.origin(first.getOrigin()));
            card.entries.removeAllViews();
            for (AuditEntry entry : batch) {
                ItemAuditEntryBinding row = ItemAuditEntryBinding.inflate(getLayoutInflater(), card.entries, false);
                row.tvTitle.setText(text.title(entry));
                List<String> details = text.details(entry);
                row.tvDetails.setText(TextUtils.join("\n", details));
                row.tvDetails.setVisibility(details.isEmpty() ? View.GONE : View.VISIBLE);
                card.entries.addView(row.getRoot());
            }
        }
    }
}
