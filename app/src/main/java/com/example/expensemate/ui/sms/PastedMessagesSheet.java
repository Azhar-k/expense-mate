package com.example.expensemate.ui.sms;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;

import com.example.expensemate.R;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.databinding.ItemScanMessageBinding;
import com.example.expensemate.databinding.SheetPastedMessagesBinding;
import com.example.expensemate.ui.common.ExpandedSheet;
import com.example.expensemate.ui.common.Ui;
import com.example.expensemate.util.Dates;
import com.example.expensemate.util.Money;
import com.example.expensemate.util.SmsTransactionHandler.MessageRead;
import com.example.expensemate.viewmodel.TransactionViewModel;

import java.util.ArrayList;
import java.util.List;

/** Several messages pasted or shared at once, each read and gone through one at a time. */
public class PastedMessagesSheet extends ExpandedSheet {
    private static final String ARG_MESSAGES = "messages";

    private SheetPastedMessagesBinding binding;

    static void show(FragmentActivity activity, List<String> messages) {
        if (activity.isFinishing() || activity.getSupportFragmentManager().isStateSaved()) {
            return;
        }
        Bundle args = new Bundle();
        args.putStringArrayList(ARG_MESSAGES, new ArrayList<>(messages));
        PastedMessagesSheet sheet = new PastedMessagesSheet();
        sheet.setArguments(args);
        sheet.show(activity.getSupportFragmentManager(), "pasted_messages");
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        binding = SheetPastedMessagesBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        List<String> messages = requireArguments().getStringArrayList(ARG_MESSAGES);
        binding.tvTitle.setText(messages.size() + " messages");
        TransactionViewModel viewModel = new ViewModelProvider(requireActivity()).get(TransactionViewModel.class);
        MessagePaste.readAll(messages, viewModel.getCapture(), reads -> {
            if (getActivity() != null) {
                getActivity().runOnUiThread(() -> showReads(reads));
            }
        });
    }

    private void showReads(List<MessageRead> reads) {
        if (binding == null) {
            return;
        }
        binding.progress.setVisibility(View.GONE);
        for (int i = 0; i < reads.size(); i++) {
            MessageRead read = reads.get(i);
            boolean first = i == 0;
            boolean last = i == reads.size() - 1;
            ItemScanMessageBinding row = ItemScanMessageBinding.inflate(getLayoutInflater(), binding.list, false);
            row.getRoot().setBackgroundResource(first && last ? R.drawable.bg_row_single
                    : first ? R.drawable.bg_row_top : last ? R.drawable.bg_row_bottom : R.drawable.bg_row_middle);
            row.divider.setVisibility(last ? View.GONE : View.VISIBLE);
            row.tvBody.setText(read.body);
            row.tvBody.setMaxLines(3);
            row.tvBody.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.tvMeta.setText(describe(read));
            switch (read.kind) {
                case READ:
                    Ui.styleIconTile(row.ivIcon, R.drawable.ic_sms, R.color.primary_container, R.color.primary);
                    Ui.styleTag(row.tvAdd, "Add", R.color.primary_container, R.color.on_primary_container);
                    break;
                case RECORDED:
                    Ui.styleIconTile(row.ivIcon, R.drawable.ic_sms, R.color.surface_variant, R.color.on_surface_variant);
                    Ui.styleTag(row.tvAdd, "View", R.color.surface_variant, R.color.on_surface_variant);
                    break;
                default:
                    Ui.styleIconTile(row.ivIcon, R.drawable.ic_sms, R.color.warning_container, R.color.warning);
                    Ui.styleTag(row.tvAdd, "Add", R.color.primary_container, R.color.on_primary_container);
            }
            row.getRoot().setOnClickListener(v -> {
                MessagePaste.open(requireActivity(), read);
                if (read.kind != MessageRead.Kind.RECORDED) {
                    row.tvAdd.setVisibility(View.GONE);
                }
            });
            binding.list.addView(row.getRoot());
        }
    }

    private static String describe(MessageRead read) {
        switch (read.kind) {
            case READ:
                Transaction t = read.transaction;
                String who = t.getReceiverName() != null && !t.getReceiverName().isEmpty()
                        ? " · " + t.getReceiverName() : "";
                return ("CREDIT".equals(t.getTransactionType()) ? "Received " : "Spent ")
                        + Money.format(t.getAmount(), t.getCurrency()) + who + " · "
                        + Dates.format(Dates.DAY_MONTH, t.getDate());
            case RECORDED:
                return "Already recorded";
            default:
                return "No pattern reads it";
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
