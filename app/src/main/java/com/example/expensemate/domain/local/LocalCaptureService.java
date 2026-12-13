package com.example.expensemate.domain.local;

import com.example.expensemate.data.MessagePattern;
import com.example.expensemate.data.PastTransaction;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.TransactionKeys;
import com.example.expensemate.data.store.Origin;
import com.example.expensemate.data.store.TransactionStore;
import com.example.expensemate.data.store.UnitOfWork;
import com.example.expensemate.domain.CaptureService;
import com.example.expensemate.domain.PatternService;

import java.util.List;
import java.util.logging.Logger;

final class LocalCaptureService implements CaptureService {
    // java.util.logging keeps this class free of Android; on a phone it shows in logcat as "CaptureDedup".
    // Ids, sources and reasons only: message text stays out of the log.
    private static final Logger LOG = Logger.getLogger("CaptureDedup");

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
        return unitOfWork.call(Origin.CAPTURE, () -> {
            if (isDuplicate(parsed)) {
                return false;
            }
            Transaction twin = crossChannelTwin(parsed);
            if (twin != null) {
                // The other channel's row stands for the payment; this copy only marks it
                store.setAlsoSeen(twin.getId(), parsed.getSource(), parsed.getDedupKey());
                return false;
            }
            if (TransactionKeys.isEmail(parsed.getSource()) && emailRepeat(parsed) != null) {
                return false;
            }
            fillIn(parsed);
            store.insert(parsed);
            LOG.info("Saved " + parsed.getSource() + " as row " + parsed.getId() + " (" + parsed.getTransactionType()
                    + " " + parsed.getAmount() + ", reference " + (parsed.getRefKey() != null ? "yes" : "no")
                    + ", card " + (parsed.getCardKey() != null ? parsed.getCardKey() : "none") + ")");
            return true;
        });
    }

    @Override
    public void prepare(Transaction parsed) {
        unitOfWork.call(Origin.CAPTURE, () -> {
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
        String source = transaction.getSource();
        if (TransactionKeys.SOURCE_TRUECALLER.equals(source)) {
            return skipped(source, "same amount and merchant as a row from the last 15 min",
                    matchKey != null && store.countByMatchKey(matchKey, fromTime, toTime) > 0);
        }

        String dedupKey = transaction.getDedupKey();
        if (skipped(source, "same text as a row from the last 15 min",
                dedupKey != null && store.countByDedupKey(dedupKey, fromTime, toTime) > 0)) {
            return true;
        }
        // The same copy again, after it was folded into the other channel's row. That row keeps
        // the other channel's time, so the window is as wide as the one that paired them.
        if (skipped(source, "this copy was already paired with another channel's row",
                dedupKey != null && store.countByAlsoSeenKey(dedupKey,
                transaction.getMessageTime() - TransactionKeys.CROSS_CHANNEL_WINDOW_MS - TransactionKeys.DUPLICATE_WINDOW_MS,
                transaction.getMessageTime() + TransactionKeys.CROSS_CHANNEL_WINDOW_MS + TransactionKeys.DUPLICATE_WINDOW_MS) > 0)) {
            return true;
        }
        // Keeps recognising older rows whose date was edited after they were saved.
        String smsHash = transaction.getSmsHash();
        if (skipped(source, "same text, sender and minute as a saved row",
                smsHash != null && store.countBySmsHash(smsHash) > 0)) {
            return true;
        }
        // Different full-text messages can be genuine repeats, so only a Truecaller
        // alert for the same payment counts here.
        return skipped(source, "a Truecaller alert already has this payment",
                matchKey != null && store.countByMatchKeyAndSource(matchKey,
                TransactionKeys.SOURCE_TRUECALLER, fromTime, toTime) > 0);
    }

    private static boolean skipped(String source, String reason, boolean duplicate) {
        if (duplicate) {
            LOG.info("Skipped " + source + ": " + reason);
        }
        return duplicate;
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
        String channel = fromEmail ? "message" : "email";
        if (candidates.isEmpty()) {
            LOG.info("No unpaired " + channel + " row of " + parsed.getTransactionType() + " " + parsed.getAmount()
                    + " within 3 days for " + parsed.getSource());
        }
        for (Transaction candidate : candidates) {
            long minutes = Math.abs(candidate.getMessageTime() - time) / 60_000;
            String about = "row " + candidate.getId() + " (" + candidate.getSource() + ", " + minutes + " min apart)";
            if (parsed.getRefKey() != null && candidate.getRefKey() != null) {
                if (parsed.getRefKey().equals(candidate.getRefKey())) {
                    return paired(parsed, candidate, about, "same reference number");
                }
                LOG.info("Not " + about + ": reference numbers differ");
                continue;
            }
            if (Math.abs(candidate.getMessageTime() - time) > TransactionKeys.CROSS_CHANNEL_WINDOW_MS) {
                LOG.info("Not " + about + ": over 6 h apart without matching reference numbers");
                continue;
            }
            if (parsed.getCardKey() != null && candidate.getCardKey() != null) {
                if (TransactionKeys.sameCard(parsed.getCardKey(), candidate.getCardKey())) {
                    return paired(parsed, candidate, about, "same card " + candidate.getCardKey());
                }
                LOG.info("Not " + about + ": cards differ (" + parsed.getCardKey() + " vs " + candidate.getCardKey() + ")");
                continue;
            }
            if (parsed.getMatchKey() != null && parsed.getMatchKey().equals(candidate.getMatchKey())) {
                return paired(parsed, candidate, about, "same merchant");
            }
            LOG.info("Not " + about + ": no shared reference or card, and merchants differ");
        }
        return null;
    }

    /**
     * The row that already holds an email for this payment, when a bank sends a second email about it,
     * or null. Only asked once no message is left to pair with, so two real payments that each have a
     * message still pair one to one. A shared reference number decides within days; otherwise the
     * same card must show within {@link TransactionKeys#EMAIL_REPEAT_WINDOW_MS}. A merchant alone is
     * not enough, as two emails could be two real payments at one shop.
     */
    private Transaction emailRepeat(Transaction parsed) {
        if (parsed.getMessageTime() == null || parsed.getTransactionType() == null) {
            return null;
        }
        long time = parsed.getMessageTime();
        List<Transaction> rows = store.findRowsWithEmail(parsed.getTransactionType(),
                Math.round(parsed.getAmount() * 100), time - TransactionKeys.REFERENCE_WINDOW_MS,
                time + TransactionKeys.REFERENCE_WINDOW_MS, time);
        for (Transaction row : rows) {
            long minutes = Math.abs(row.getMessageTime() - time) / 60_000;
            String about = "row " + row.getId() + " (" + row.getSource() + ", " + minutes + " min apart)";
            if (parsed.getRefKey() != null && row.getRefKey() != null) {
                if (parsed.getRefKey().equals(row.getRefKey())) {
                    LOG.info("Skipped " + parsed.getSource() + ": a second email for " + about
                            + ", same reference number");
                    return row;
                }
                continue;
            }
            if (Math.abs(row.getMessageTime() - time) <= TransactionKeys.EMAIL_REPEAT_WINDOW_MS
                    && TransactionKeys.sameCard(parsed.getCardKey(), row.getCardKey())) {
                LOG.info("Skipped " + parsed.getSource() + ": a second email for " + about + ", same card "
                        + row.getCardKey());
                return row;
            }
        }
        return null;
    }

    private static Transaction paired(Transaction parsed, Transaction candidate, String about, String rule) {
        LOG.info("Paired " + parsed.getSource() + " with " + about + " by " + rule);
        return candidate;
    }
}
