package com.example.expensemate.ui.common;

import android.content.Context;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;

import com.example.expensemate.R;
import com.example.expensemate.databinding.ItemPickRowBinding;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * A row showing one choice, which opens a PickerSheet with all of them. One row holds only funds, only
 * accounts or only categories, since a fund's and an account's ids can be equal.
 *
 * @param <K> what a choice is known by: an id, or a category's name
 */
public final class PickRow<K> {
    private final ItemPickRowBinding row;
    private final String label;
    private final String prompt;
    private final int icon;
    private List<PickerSheet.Option> options = new ArrayList<>();
    private K selected;
    private String unconfirmed;
    private String error;
    private Runnable onChange = () -> { };
    private Consumer<K> onPick = key -> { };

    private PickRow(ItemPickRowBinding row, String label, String prompt, @DrawableRes int icon, boolean grid) {
        this.row = row;
        this.label = label;
        this.prompt = prompt;
        this.icon = icon;
        row.getRoot().setOnClickListener(v -> {
            hideKeyboard(v);
            PickerSheet.show(v.getContext(), prompt, options, grid, selected, this::picked);
        });
        render();
    }

    public static PickRow<String> category(ItemPickRowBinding row) {
        return new PickRow<>(row, "Category", "Choose a category", R.drawable.ic_tag, true);
    }

    public static PickRow<Long> fund(ItemPickRowBinding row, String label) {
        return new PickRow<>(row, label, "Choose a fund", R.drawable.ic_wallet, false);
    }

    public static PickRow<Long> account(ItemPickRowBinding row, String label) {
        return new PickRow<>(row, label, "Choose an account", R.drawable.ic_bank_small, false);
    }

    /** Takes the choices, keeping the current one if it is still among them. */
    public void setOptions(List<PickerSheet.Option> options) {
        this.options = options;
        select(selected);
    }

    /** Chooses from code; something not among the choices leaves none chosen. */
    public void select(@Nullable K key) {
        change(optionFor(key) != null ? key : null);
    }

    @Nullable
    public K selected() {
        return selected;
    }

    /** Shows a guess that nobody has confirmed. It is not chosen, so picking it still counts as a choice. */
    public void showUnconfirmed(String value) {
        change(null);
        unconfirmed = value;
        render();
    }

    /** Runs whenever the choice changes, whether tapped or set from code. */
    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    /** Runs only when the person picks something new. */
    public void setOnPick(Consumer<K> onPick) {
        this.onPick = onPick;
    }

    /** Shows the problem in the row until something else is chosen. */
    public void setError(@Nullable String error) {
        this.error = error;
        render();
    }

    @SuppressWarnings("unchecked") // Each row is only ever given options of its own kind
    private void picked(PickerSheet.Option option) {
        K key = (K) option.key;
        if (Objects.equals(key, selected)) {
            return;
        }
        change(key);
        onPick.accept(key);
    }

    private void change(@Nullable K key) {
        boolean changed = !Objects.equals(key, selected);
        selected = key;
        unconfirmed = null;
        if (changed) {
            error = null;
        }
        render();
        if (changed) {
            onChange.run();
        }
    }

    @Nullable
    private PickerSheet.Option optionFor(@Nullable Object key) {
        for (PickerSheet.Option option : options) {
            if (option.key.equals(key)) {
                return option;
            }
        }
        return null;
    }

    private void render() {
        PickerSheet.Option option = optionFor(selected);
        if (option != null) {
            // The choice itself is the problem, so it stays in view
            show(error != null ? error : label, error != null ? R.color.alert : R.color.on_surface_variant,
                    option.label, R.color.on_surface, option.icon);
        } else if (unconfirmed != null) {
            show(label + " · tap to confirm", R.color.warning, unconfirmed, R.color.on_surface,
                    TransactionText.categoryIcon(unconfirmed));
        } else {
            show(label, R.color.on_surface_variant, error != null ? error : prompt,
                    error != null ? R.color.alert : R.color.on_surface_variant, icon);
        }
    }

    private void show(String top, int topColor, String value, int valueColor, int drawable) {
        Context context = row.getRoot().getContext();
        row.tvLabel.setText(top);
        row.tvLabel.setTextColor(context.getColor(topColor));
        row.tvValue.setText(value);
        row.tvValue.setTextColor(context.getColor(valueColor));
        row.ivIcon.setImageResource(drawable);
    }

    // Otherwise the amount's keyboard comes back over the form once the picker closes
    private static void hideKeyboard(View view) {
        View focused = view.getRootView().findFocus();
        if (focused != null) {
            focused.clearFocus();
        }
        InputMethodManager keyboard = view.getContext().getSystemService(InputMethodManager.class);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(view.getWindowToken(), 0);
        }
    }
}
