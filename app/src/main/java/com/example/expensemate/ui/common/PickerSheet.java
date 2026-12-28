package com.example.expensemate.ui.common;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.expensemate.R;
import com.example.expensemate.data.Account;
import com.example.expensemate.data.Fund;
import com.example.expensemate.databinding.SheetPickerBinding;
import com.example.expensemate.util.CurrencyTotals;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Shows every choice at once, as a grid of tiles or a list, and closes when one is tapped. */
public final class PickerSheet {
    private static final int COLUMNS = 3;
    private static final int SEARCH_FROM = 10; // Fewer choices than this are quicker to look through

    /** One choice. The key is what it stands for: a fund's or account's id, or a category's name. */
    public static final class Option {
        final Object key;
        final String label;
        final int icon;
        final String detail;
        final boolean negative;

        private Option(Object key, String label, @DrawableRes int icon, @Nullable String detail, boolean negative) {
            this.key = key;
            this.label = label;
            this.icon = icon;
            this.detail = detail;
            this.negative = negative;
        }

        public static List<Option> categories(Collection<String> names) {
            List<Option> options = new ArrayList<>();
            for (String name : names) {
                if (name != null) { // A captured row can have none yet
                    options.add(new Option(name, name, TransactionText.categoryIcon(name), null, false));
                }
            }
            return options;
        }

        /** @param balances what each fund holds, or null until that is known */
        public static List<Option> funds(List<Fund> funds, @Nullable Map<Long, CurrencyTotals> balances,
                String mainCurrency) {
            List<Option> options = new ArrayList<>();
            for (Fund fund : funds) {
                options.add(money(fund.getId(), fund.getName(), R.drawable.ic_wallet, balances, mainCurrency,
                        mainCurrency));
            }
            return options;
        }

        /** @param balances what each account holds, or null until that is known */
        public static List<Option> accounts(List<Account> accounts, @Nullable Map<Long, CurrencyTotals> balances,
                String mainCurrency) {
            List<Option> options = new ArrayList<>();
            for (Account account : accounts) {
                options.add(money(account.getId(), account.getName(), R.drawable.ic_bank_small, balances,
                        mainCurrency, account.getCurrency() != null ? account.getCurrency() : mainCurrency));
            }
            return options;
        }

        private static Option money(long id, String name, int icon, @Nullable Map<Long, CurrencyTotals> balances,
                String mainCurrency, String whenZero) {
            if (balances == null) {
                return new Option(id, name, icon, null, false);
            }
            CurrencyTotals held = balances.get(id);
            if (held == null) {
                held = new CurrencyTotals();
            }
            return new Option(id, name, icon, held.format(mainCurrency, whenZero), held.allNegative());
        }
    }

    private PickerSheet() {
    }

    static void show(Context context, String title, List<Option> options, boolean grid, @Nullable Object selected,
            Consumer<Option> onPicked) {
        SheetPickerBinding binding = SheetPickerBinding.inflate(LayoutInflater.from(context));
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        dialog.setContentView(binding.getRoot());
        BottomSheetBehavior<?> behavior = dialog.getBehavior();
        behavior.setSkipCollapsed(true);
        behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        binding.tvTitle.setText(title);
        Adapter adapter = new Adapter(options, grid, selected, option -> {
            dialog.dismiss();
            onPicked.accept(option);
        });
        binding.list.setLayoutManager(grid ? new GridLayoutManager(context, COLUMNS) : new LinearLayoutManager(context));
        // A tile has its own margin
        int side = Math.round((grid ? 16 : 20) * context.getResources().getDisplayMetrics().density);
        binding.list.setPadding(side, 0, side, binding.list.getPaddingBottom());
        binding.list.setAdapter(adapter);
        binding.list.scrollToPosition(Math.max(0, adapter.selectedPosition()));

        binding.etSearch.setVisibility(options.size() >= SEARCH_FROM ? View.VISIBLE : View.GONE);
        binding.etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                adapter.filter(s.toString());
                binding.tvNone.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
            }
        });
        dialog.show();
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView name;
        final TextView detail; // Only in a list
        final View check;

        Holder(View view) {
            super(view);
            icon = view.findViewById(R.id.ivIcon);
            name = view.findViewById(R.id.tvName);
            detail = view.findViewById(R.id.tvDetail);
            check = view.findViewById(R.id.ivCheck);
        }
    }

    private static final class Adapter extends RecyclerView.Adapter<Holder> {
        private final List<Option> all;
        private final List<Option> shown;
        private final boolean grid;
        private final Object selected;
        private final Consumer<Option> onPicked;

        Adapter(List<Option> options, boolean grid, @Nullable Object selected, Consumer<Option> onPicked) {
            all = new ArrayList<>(options);
            shown = new ArrayList<>(options);
            this.grid = grid;
            this.selected = selected;
            this.onPicked = onPicked;
        }

        int selectedPosition() {
            for (int i = 0; i < shown.size(); i++) {
                if (shown.get(i).key.equals(selected)) {
                    return i;
                }
            }
            return -1;
        }

        void filter(String text) {
            String wanted = text.trim().toLowerCase(Locale.getDefault());
            shown.clear();
            for (Option option : all) {
                if (option.label.toLowerCase(Locale.getDefault()).contains(wanted)) {
                    shown.add(option);
                }
            }
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(grid ? R.layout.item_picker_tile : R.layout.item_picker_option, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Option option = shown.get(position);
            Context context = holder.itemView.getContext();
            boolean chosen = option.key.equals(selected);
            holder.icon.setImageResource(option.icon);
            holder.name.setText(option.label);
            holder.name.setTextColor(context.getColor(chosen ? R.color.on_primary_container : R.color.on_surface));
            if (!grid) {
                boolean first = position == 0;
                boolean last = position == shown.size() - 1;
                holder.itemView.setBackgroundResource(first && last ? R.drawable.bg_row_single
                        : first ? R.drawable.bg_row_top : last ? R.drawable.bg_row_bottom : R.drawable.bg_row_middle);
                // A hairline of the sheet shows between rows
                ((ViewGroup.MarginLayoutParams) holder.itemView.getLayoutParams()).bottomMargin = last ? 0
                        : Math.round(context.getResources().getDisplayMetrics().density);
                holder.detail.setText(option.detail);
                holder.detail.setTextColor(context.getColor(option.negative ? R.color.alert
                        : chosen ? R.color.on_primary_container : R.color.on_surface));
                holder.check.setVisibility(chosen ? View.VISIBLE : View.GONE);
            }
            holder.itemView.setBackgroundTintList(ColorStateList.valueOf(
                    context.getColor(chosen ? R.color.primary_container : R.color.field)));
            holder.itemView.setSelected(chosen);
            holder.itemView.setOnClickListener(v -> onPicked.accept(option));
        }
    }
}
