package com.example.expensemate.domain.local;

import com.example.expensemate.data.MessagePattern;
import com.example.expensemate.data.PastTransaction;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.TransactionKeys;
import com.example.expensemate.data.store.TransactionStore;
import com.example.expensemate.data.store.UnitOfWork;
import com.example.expensemate.domain.CaptureService;
import com.example.expensemate.domain.PatternService;

import java.util.List;

final class LocalCaptureService implements CaptureService {
    private final TransactionStore store;
    private final TransactionRules rules;
    private final UnitOfWork unitOfWork;
    private final PatternService patterns;

    LocalCaptureService(TransactionStore store, TransactionRules rules, UnitOfWork unitOfWork,
            PatternService patterns) {
        this.store = store;
        this.rules = rules;
        this.unitOfWork = unitOfWork;
        this.patterns = patterns;
    }

    @Override
    public List<MessagePattern> patterns() {
        return patterns.active();
    }

    // The check and the insert share one unit of work, so two entry paths cannot both pass.
    @Override
    public boolean recordIfNew(Transaction parsed) {
        return unitOfWork.call(() -> {
            if (isDuplicate(parsed)) {
                return false;
            }
            Transaction twin = crossChannelTwin(parsed);
            if (twin != null) {
                // The other channel's row stands for the payment; this copy only marks it
                store.setAlsoSeen(twin.getId(), parsed.getSource(), parsed.getDedupKey());
                return false;
            }
            fillIn(parsed);
            store.insert(parsed);
            return true;
        });
    }

    @Override
    public void prepare(Transaction parsed) {
        unitOfWork.call(() -> {
            fillIn(parsed);
            return null;
        });
    }

    @Override
    public Long findRecorded(String messageBody) {
        String key = TransactionKeys.bodyKey(messageBody);
        return key == null ? null : store.findIdByDedupKey(key);
    }

    private void fillIn(Transaction parsed) {
        List<PastTransaction> history = rules.recentHistory();
        rules.suggestFundAndAccount(parsed, history);
        rules.fillDefaults(parsed);
        rules.applyCurrency(parsed);
        rules.applyDefaultCategory(parsed);
        rules.applyRememberedCategory(parsed, history);
        rules.suggestCategory(parsed, history);
    }

    private boolean isDuplicate(Transaction transaction) {
        long fromTime = transaction.getMessageTime() - TransactionKeys.DUPLICATE_WINDOW_MS;
        long toTime = transaction.getMessageTime() + TransactionKeys.DUPLICATE_WINDOW_MS;
        String matchKey = transaction.getMatchKey();

        // A Truecaller alert has no text to compare, so amount and merchant decide.
        if (TransactionKeys.SOURCE_TRUECALLER.equals(transaction.getSource())) {
            return matchKey != null && store.countByMatchKey(matchKey, fromTime, toTime) > 0;
        }

        String dedupKey = transaction.getDedupKey();
        if (dedupKey != null && store.countByDedupKey(dedupKey, fromTime, toTime) > 0) {
            return true;
        }
        // The same copy again, after it was folded into the other channel's row. That row keeps
        // the other channel's time, so the window is as wide as the one that paired them.
        if (dedupKey != null && store.countByAlsoSeenKey(dedupKey,
                transaction.getMessageTime() - TransactionKeys.CROSS_CHANNEL_WINDOW_MS - TransactionKeys.DUPLICATE_WINDOW_MS,
                transaction.getMessageTime() + TransactionKeys.CROSS_CHANNEL_WINDOW_MS + TransactionKeys.DUPLICATE_WINDOW_MS) > 0) {
            return true;
        }
        // Keeps recognising older rows whose date was edited after they were saved.
        String smsHash = transaction.getSmsHash();
        if (smsHash != null && store.countBySmsHash(smsHash) > 0) {
            return true;
        }
        // Different full-text messages can be genuine repeats, so only a Truecaller
        // alert for the same payment counts here.
        return matchKey != null && store.countByMatchKeyAndSource(matchKey,
                TransactionKeys.SOURCE_TRUECALLER, fromTime, toTime) > 0;
    }

    /**
     * The row another channel saved for this same payment, such as the SMS for a bank's email, or
     * null. Only rows from the other channel count, and each one pairs with a single copy, so two
     * real payments of the same amount stay two rows. What decides, strongest first:
     * <ol>
     *   <li>both give a reference number: it must be the same, within a few days;</li>
     *   <li>both show a masked account or card number: it must be the same, within hours;</li>
     *   <li>otherwise the merchant must read the same, within hours.</li>
     * </ol>
     */
    private Transaction crossChannelTwin(Transaction parsed) {
        Long time = parsed.getMessageTime();
        if (time == null || parsed.getTransactionType() == null || parsed.getSource() == null) {
            return null;
        }
        boolean fromEmail = TransactionKeys.isEmail(parsed.getSource());
        List<Transaction> candidates = store.findCrossChannelCandidates(parsed.getTransactionType(),
                Math.round(parsed.getAmount() * 100), time - TransactionKeys.REFERENCE_WINDOW_MS,
                time + TransactionKeys.REFERENCE_WINDOW_MS, time, !fromEmail);
        for (Transaction candidate : candidates) {
            if (parsed.getRefKey() != null && candidate.getRefKey() != null) {
                if (parsed.getRefKey().equals(candidate.getRefKey())) {
                    return candidate;
                }
                continue;
            }
            if (Math.abs(candidate.getMessageTime() - time) > TransactionKeys.CROSS_CHANNEL_WINDOW_MS) {
                continue;
            }
            if (parsed.getCardKey() != null && candidate.getCardKey() != null) {
                if (TransactionKeys.sameCard(parsed.getCardKey(), candidate.getCardKey())) {
                    return candidate;
                }
                continue;
            }
            if (parsed.getMatchKey() != null && parsed.getMatchKey().equals(candidate.getMatchKey())) {
                return candidate;
            }
        }
        return null;
    }
}
