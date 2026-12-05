package com.example.expensemate.ui.sms;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModelProvider;

import com.example.expensemate.data.TransactionKeys;
import com.example.expensemate.domain.CaptureService;
import com.example.expensemate.ui.activity.TransactionDetailsSheet;
import com.example.expensemate.ui.activity.TransactionFormSheet;
import com.example.expensemate.util.ScanTriage;
import com.example.expensemate.util.SmsTransactionHandler;
import com.example.expensemate.util.SmsTransactionHandler.MessageRead;
import com.example.expensemate.viewmodel.TransactionViewModel;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Adds a transaction from a bank message someone pasted or shared. Nothing is saved straight away:
 * a message a pattern reads opens Add filled in, to be checked first; one already saved offers to
 * show it; one no pattern reads opens Add with what little it seems to say.
 */
public final class MessagePaste {
    static final ExecutorService READER = Executors.newSingleThreadExecutor();
    private static final Pattern BLANK_LINES = Pattern.compile("\\n\\s*\\n");

    private MessagePaste() {
    }

    /** Reads the copied message at once when it looks like one; otherwise asks for it. */
    public static void fromClipboard(FragmentActivity activity) {
        String clip = clipboardText(activity);
        if (clip != null && ScanTriage.amountIn(clip) != null) {
            read(activity, clip);
        } else {
            ask(activity, clip);
        }
    }

    /** Asks for the message, starting with whatever is on the clipboard. */
    public static void ask(FragmentActivity activity, @Nullable String prefill) {
        Context context = activity;
        EditText input = new EditText(context);
        input.setHint("Paste the message here");
        input.setMinLines(3);
        input.setGravity(Gravity.TOP | Gravity.START);
        if (prefill != null) {
            input.setText(prefill);
        }

        FrameLayout container = new FrameLayout(context);
        int padding = (int) (24 * context.getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding / 3, padding, 0);
        container.addView(input);

        new MaterialAlertDialogBuilder(context)
                .setTitle("Paste a message")
                .setMessage("Copy a bank message, then paste it here to add it.")
                .setView(container)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Read it", (dialog, which) -> {
                    String text = input.getText().toString().trim();
                    if (!text.isEmpty()) {
                        read(activity, text);
                    }
                })
                .show();
    }

    /** Reads pasted or shared text. Several messages at once are listed to go through one by one. */
    public static void read(FragmentActivity activity, String text) {
        List<String> messages = split(text);
        if (messages.size() > 1) {
            PastedMessagesSheet.show(activity, messages);
            return;
        }
        String body = messages.get(0);
        CaptureService capture = new ViewModelProvider(activity).get(TransactionViewModel.class).getCapture();
        READER.execute(() -> {
            MessageRead read = readNow(body, capture);
            activity.runOnUiThread(() -> open(activity, read));
        });
    }

    /** Blocks, so do not call it from the main thread. */
    static MessageRead readNow(String body, CaptureService capture) {
        return SmsTransactionHandler.read(body, "", capture, new Date(), TransactionKeys.SOURCE_PASTE);
    }

    static void readAll(List<String> bodies, CaptureService capture, java.util.function.Consumer<List<MessageRead>> done) {
        READER.execute(() -> {
            List<MessageRead> reads = new ArrayList<>();
            for (String body : bodies) {
                reads.add(readNow(body, capture));
            }
            done.accept(reads);
        });
    }

    /** Opens what fits what the message said. */
    static void open(FragmentActivity activity, MessageRead read) {
        if (activity.isFinishing() || activity.isDestroyed() || activity.getSupportFragmentManager().isStateSaved()) {
            return;
        }
        switch (read.kind) {
            case READ:
                TransactionFormSheet.showFromMessage(activity, read.transaction, read.writtenDate != null);
                break;
            case RECORDED:
                new MaterialAlertDialogBuilder(activity)
                        .setTitle("Already recorded")
                        .setMessage("This message is already in Activity.")
                        .setNegativeButton("Close", null)
                        .setPositiveButton("View it", (dialog, which) ->
                                TransactionDetailsSheet.show(activity, read.recordedId))
                        .show();
                break;
            default:
                TransactionFormSheet.showAddFromMessage(activity, ScanTriage.amountIn(read.body), read.body, "",
                        read.writtenDate);
        }
    }

    /**
     * Splits text into messages at blank lines, when more than one part names an amount. Otherwise
     * it is one message, which may have blank lines of its own.
     */
    public static List<String> split(String text) {
        String trimmed = text.trim();
        List<String> parts = new ArrayList<>();
        for (String part : BLANK_LINES.split(trimmed.replace("\r\n", "\n"))) {
            String message = part.trim();
            if (!message.isEmpty() && ScanTriage.amountIn(message) != null) {
                parts.add(message);
            }
        }
        return parts.size() > 1 ? parts : Collections.singletonList(trimmed);
    }

    /** The clipboard's text, or null. Only readable while the app has focus. */
    @Nullable
    public static String clipboardText(Context context) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            return null;
        }
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) {
            return null;
        }
        String text = clip.getItemAt(0).getText().toString().trim();
        return text.isEmpty() ? null : text;
    }
}
