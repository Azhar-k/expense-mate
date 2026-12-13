package com.example.expensemate.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the keys used to recognise one payment arriving through several channels.
 * Sender and time are left out on purpose: banks resend from other sender IDs, and
 * the channels report different times for the same message.
 */
public final class TransactionKeys {
    public static final String SOURCE_SMS_BROADCAST = "SMS_BROADCAST";
    public static final String SOURCE_SMS_SCAN = "SMS_SCAN";
    public static final String SOURCE_MMS_OBSERVER = "MMS_OBSERVER";
    public static final String SOURCE_MMS_SCAN = "MMS_SCAN";
    public static final String SOURCE_NOTIFICATION = "NOTIFICATION";
    public static final String SOURCE_TRUECALLER = "TRUECALLER";
    public static final String SOURCE_PASTE = "PASTE";
    public static final String SOURCE_LEGACY = "LEGACY";
    /** A bank alert email, read from the Gmail app's notification. */
    public static final String SOURCE_EMAIL_NOTIFICATION = "EMAIL_NOTIFICATION";

    // Truecaller alerts carry no full text, and the same alert can show up in
    // content://mms over five minutes later.
    public static final long DUPLICATE_WINDOW_MS = 15 * 60 * 1000;
    // A bank's email can come hours after its SMS for the same payment.
    public static final long CROSS_CHANNEL_WINDOW_MS = 6 * 60 * 60 * 1000;
    // A bank's second email for one payment, such as ICICI's standing instruction notice after its
    // card alert, comes within minutes.
    public static final long EMAIL_REPEAT_WINDOW_MS = 30 * 60 * 1000;
    // A reference number names one payment, so it may match across a longer gap.
    public static final long REFERENCE_WINDOW_MS = 3 * 24 * 60 * 60 * 1000;

    private static final String TRUECALLER_DESCRIPTION_PREFIX = "RCS";

    // "UPI Ref No 512345678901", "RRN: 512345678901", "UTR HDFCN52026120512345",
    // "transaction reference number is 512345678901". The run must hold six digits in a row, so a
    // word such as "amount", or "reference" after "transaction", is never taken for the number.
    private static final Pattern REFERENCE = Pattern.compile(
            "(?i)\\b(?:ref(?:erence)?|rrn|utr|txn|transaction)\\.?(?:\\s*(?:id|no|number|num))?\\.?"
                    + "(?:\\s*is)?\\s*[:#-]?\\s*((?=[A-Z0-9]*\\d{6})[A-Z0-9]{6,})\\b");
    // XX1234, **1234, and "ending (in|with) 1234"
    private static final Pattern MASKED_NUMBER = Pattern.compile("[Xx*]+\\s?(\\d{3,6})\\b");
    private static final Pattern ENDING_NUMBER = Pattern.compile(
            "(?i)\\bending(?:\\s+(?:in|with))?\\s*[Xx*]*(\\d{3,6})\\b");

    // Sender IDs such as AX-ICICIT-S, and plain phone numbers.
    private static final Pattern SMS_SENDER = Pattern.compile("^(?:[A-Z0-9]{2}-[A-Za-z0-9]{3,}(?:-[A-Z])?|\\+?\\d+)$");

    private TransactionKeys() {
    }

    /** Hash of the normalized text, or null when there is no message text. */
    public static String bodyKey(String body) {
        if (!hasMessageText(body)) {
            return null;
        }
        return sha256(normalize(body));
    }

    /** Amount, direction and merchant, or null when the merchant is unknown. */
    public static String matchKey(double amount, String transactionType, String merchant) {
        if (merchant == null || transactionType == null) {
            return null;
        }
        String normalizedMerchant = normalizeName(merchant);
        if (normalizedMerchant.isEmpty()) {
            return null;
        }
        return Math.round(amount * 100) + "|" + transactionType + "|" + normalizedMerchant;
    }

    /** One sender or receiver however a message writes the name, or null when there is no name. */
    public static String counterpartyKey(String name) {
        if (!hasMessageText(name)) {
            return null;
        }
        String normalizedName = normalizeName(name);
        return normalizedName.isEmpty() ? null : normalizedName;
    }

    /**
     * The payment's reference number (UPI ref, RRN, UTR or transaction ID), upper-cased, or null.
     */
    public static String referenceKey(String body) {
        if (!hasMessageText(body)) {
            return null;
        }
        Matcher matcher = REFERENCE.matcher(body);
        return matcher.find() ? matcher.group(1).toUpperCase(Locale.ROOT) : null;
    }

    /** The digits of every masked account or card number a message shows, in order. */
    public static Set<String> maskedNumbers(String body) {
        Set<String> shown = new LinkedHashSet<>();
        if (body != null) {
            collectDigits(MASKED_NUMBER.matcher(body), shown);
            collectDigits(ENDING_NUMBER.matcher(body), shown);
        }
        return shown;
    }

    /** The account or card a message names when it shows exactly one masked number, else null. */
    public static String cardKey(String body) {
        Set<String> shown = maskedNumbers(body);
        return shown.size() == 1 ? shown.iterator().next() : null;
    }

    /** One message may show XX444 and another "ending 1444" for the same card. */
    public static boolean sameCard(String a, String b) {
        return a != null && b != null && (a.endsWith(b) || b.endsWith(a));
    }

    /** Fills the keys that recognise a payment another channel reported, from the message text. */
    public static void fillPaymentKeys(Transaction transaction) {
        transaction.setRefKey(referenceKey(transaction.getSmsBody()));
        transaction.setCardKey(cardKey(transaction.getSmsBody()));
    }

    /** Email copies are matched against message copies, and the other way round. */
    public static boolean isEmail(String source) {
        return SOURCE_EMAIL_NOTIFICATION.equals(source);
    }

    /** True for notification titles that mean the message already came in as an SMS. */
    public static boolean isSmsSender(String title) {
        return title != null && SMS_SENDER.matcher(title.trim()).matches();
    }

    /** Backups restore "null" as text, so that does not count as a message. */
    public static boolean hasMessageText(String body) {
        return body != null && !body.trim().isEmpty() && !body.trim().equals("null");
    }

    public static boolean isTruecallerRow(String description) {
        return description != null && description.startsWith(TRUECALLER_DESCRIPTION_PREFIX);
    }

    /** Fills the keys for a row whose original message time is no longer known. */
    public static void fillLegacyKeys(Transaction transaction) {
        if (!hasMessageText(transaction.getSmsBody())) {
            return;
        }
        boolean truecaller = isTruecallerRow(transaction.getDescription());
        transaction.setSource(truecaller ? SOURCE_TRUECALLER : SOURCE_LEGACY);
        transaction.setDedupKey(truecaller ? null : bodyKey(transaction.getSmsBody()));
        transaction.setMatchKey(matchKey(transaction.getAmount(), transaction.getTransactionType(),
                transaction.getReceiverName()));
        transaction.setMessageTime(transaction.getDate() != null ? transaction.getDate().getTime() : null);
        fillPaymentKeys(transaction);
    }

    private static void collectDigits(Matcher matcher, Set<String> into) {
        while (matcher.find()) {
            into.add(matcher.group(1));
        }
    }

    private static String normalizeName(String name) {
        return normalize(name).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC)
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
    }

    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required on Android", e);
        }
    }
}
