package com.example.expensemate.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;

import com.example.expensemate.domain.CaptureService;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Date;
import java.util.List;

/** One payment reported by both a bank message and a bank email is recorded once. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CrossChannelDedupTest {
    private static final long T0 = 1796463000000L;
    private static final long MINUTE = 60_000;
    private static final long HOUR = 60 * MINUTE;

    private static final String SMS = "Rs.1250.00 debited from A/c XX4321 on 05-12-26 to VPA shop@okaxis. "
            + "UPI Ref No 512345678901. Not you? Call 18002586161";
    private static final String EMAIL = "Transaction alert for your HDFC Bank account\nDear Customer, Rs.1250.00 has "
            + "been debited from account ending 4321 to VPA shop@okaxis on 05-12-26. Your UPI transaction "
            + "reference number is 512345678901.";

    private AppDatabase database;
    private TransactionDao dao;
    private CaptureService capture;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase.class)
                .allowMainThreadQueries()
                .build();
        dao = database.transactionDao();
        capture = TestServices.over(database).capture();
    }

    @After
    public void tearDown() {
        database.close();
    }

    private static Transaction row(double amount, String body, String merchant, String source, long time) {
        Transaction transaction = new Transaction(amount, body, new Date(time), "DEBIT", merchant, body, "sender");
        transaction.setSource(source);
        transaction.setMessageTime(time);
        transaction.setDedupKey(TransactionKeys.bodyKey(body));
        transaction.setMatchKey(TransactionKeys.matchKey(amount, "DEBIT", merchant));
        TransactionKeys.fillPaymentKeys(transaction);
        return transaction;
    }

    private static Transaction sms(String body, long time) {
        return row(1250, body, "shop@okaxis", TransactionKeys.SOURCE_SMS_BROADCAST, time);
    }

    private static Transaction email(String body, long time) {
        return row(1250, body, "shop@okaxis", TransactionKeys.SOURCE_EMAIL_NOTIFICATION, time);
    }

    private List<Transaction> rows() {
        return dao.getAllTransactionsSyncOrderByDateAsc();
    }

    @Test
    public void smsThenEmail_isOneRow_markedAsSeenByEmail() {
        assertTrue(capture.recordIfNew(sms(SMS, T0)));
        assertFalse(capture.recordIfNew(email(EMAIL, T0 + 4 * MINUTE)));

        assertEquals(1, rows().size());
        Transaction saved = rows().get(0);
        assertEquals(TransactionKeys.SOURCE_SMS_BROADCAST, saved.getSource());
        assertEquals(TransactionKeys.SOURCE_EMAIL_NOTIFICATION, saved.getAlsoSeenVia());
    }

    @Test
    public void emailThenSms_isOneRow() {
        assertTrue(capture.recordIfNew(email(EMAIL, T0)));
        assertFalse(capture.recordIfNew(sms(SMS, T0 + MINUTE)));
        assertEquals(1, rows().size());
        assertEquals(TransactionKeys.SOURCE_SMS_BROADCAST, rows().get(0).getAlsoSeenVia());
    }

    @Test
    public void sameReference_aDayLater_isOneRow() {
        assertTrue(capture.recordIfNew(sms(SMS, T0)));
        assertFalse(capture.recordIfNew(email(EMAIL, T0 + 20 * HOUR)));
        assertEquals(1, rows().size());
    }

    @Test
    public void differentReferences_areTwoPayments() {
        assertTrue(capture.recordIfNew(sms(SMS, T0)));
        assertTrue(capture.recordIfNew(email(EMAIL.replace("512345678901", "512345678999"), T0 + MINUTE)));
        assertEquals(2, rows().size());
    }

    @Test
    public void sameCardWithoutReference_withinHours_isOneRow() {
        assertTrue(capture.recordIfNew(sms("Rs.1250.00 spent on Card XX4321 at SHOP on 05-12-26.", T0)));
        assertFalse(capture.recordIfNew(email("Rs.1250.00 was spent on your card ending 4321 at Shop", T0 + 2 * HOUR)));
        assertEquals(1, rows().size());
    }

    @Test
    public void sameCardWithoutReference_hoursApart_isTwoRows() {
        assertTrue(capture.recordIfNew(sms("Rs.1250.00 spent on Card XX4321 at SHOP on 05-12-26.", T0)));
        assertTrue(capture.recordIfNew(email("Rs.1250.00 was spent on your card ending 4321 at Shop", T0 + 7 * HOUR)));
        assertEquals(2, rows().size());
    }

    @Test
    public void differentCards_areTwoPayments() {
        assertTrue(capture.recordIfNew(sms("Rs.1250.00 spent on Card XX4321 at SHOP.", T0)));
        assertTrue(capture.recordIfNew(email("Rs.1250.00 was spent on your card ending 9876 at Shop", T0 + MINUTE)));
        assertEquals(2, rows().size());
    }

    @Test
    public void withoutCardOrReference_theMerchantDecides() {
        assertTrue(capture.recordIfNew(row(99, "Rs 99 paid to Cafe", "Cafe", TransactionKeys.SOURCE_SMS_BROADCAST, T0)));
        assertFalse(capture.recordIfNew(row(99, "You paid Rs 99 to CAFE", "CAFE",
                TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0 + MINUTE)));
        assertTrue(capture.recordIfNew(row(99, "You paid Rs 99 to Bakery", "Bakery",
                TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0 + 2 * MINUTE)));
        assertEquals(2, rows().size());
    }

    @Test
    public void twoEqualPayments_eachPairWithOneEmail() {
        String first = "Rs.1250.00 spent on Card XX4321 at SHOP. Avl bal 5000";
        String second = "Rs.1250.00 spent on Card XX4321 at SHOP. Avl bal 3750";
        assertTrue(capture.recordIfNew(sms(first, T0)));
        assertTrue(capture.recordIfNew(sms(second, T0 + 10 * MINUTE)));
        assertFalse(capture.recordIfNew(email("Rs.1250.00 spent on your card ending 4321 (1)", T0 + 30 * MINUTE)));
        assertFalse(capture.recordIfNew(email("Rs.1250.00 spent on your card ending 4321 (2)", T0 + 31 * MINUTE)));

        assertEquals(2, rows().size());
        for (Transaction saved : rows()) {
            assertEquals(TransactionKeys.SOURCE_EMAIL_NOTIFICATION, saved.getAlsoSeenVia());
        }
        // A third email has no message left to pair with, so it reads as a bank's second email for a
        // payment already recorded; a third real payment with no message of its own is lost this way
        assertFalse(capture.recordIfNew(email("Rs.1250.00 spent on your card ending 4321 (3)", T0 + 32 * MINUTE)));
        assertEquals(2, rows().size());
        // Past the repeat window it is a payment of its own
        assertTrue(capture.recordIfNew(email("Rs.1250.00 spent on your card ending 4321 (4)", T0 + 75 * MINUTE)));
        assertEquals(3, rows().size());
    }

    @Test
    public void foldedMessageArrivingAgain_addsNothing() {
        assertTrue(capture.recordIfNew(email(EMAIL, T0)));
        assertFalse(capture.recordIfNew(sms(SMS, T0 + 2 * HOUR)));
        // The inbox catch-up reads the same SMS again
        Transaction again = sms(SMS, T0 + 2 * HOUR + 5_000);
        again.setSource(TransactionKeys.SOURCE_SMS_SCAN);
        assertFalse(capture.recordIfNew(again));
        assertEquals(1, rows().size());
    }

    @Test
    public void twoMessagesOfTheSameChannel_neverPair() {
        assertTrue(capture.recordIfNew(sms("Rs.1250.00 spent on Card XX4321 at SHOP. Avl bal 5000", T0)));
        assertTrue(capture.recordIfNew(sms("Rs.1250.00 spent on Card XX4321 at SHOP. Avl bal 3750", T0 + MINUTE)));
        assertEquals(2, rows().size());
        assertNull(rows().get(0).getAlsoSeenVia());
    }

    // ICICI sends a card alert and then a standing instruction notice for one card payment
    private static final String ALERT = "Your ICICI Bank Credit Card XX0012 has been used for a transaction of "
            + "INR 299.00 on Dec 13, 2026 at 11:20:27. Info: GOOGLEPLAY.";
    private static final String NOTICE = "We have successfully processed your payment of INR 299.00 towards Google "
            + "Play, through your ICICI Bank Credit Card XX0012.";

    private static Transaction icici(String body, String source, long time) {
        return row(299, body, "GOOGLEPLAY", source, time);
    }

    @Test
    public void smsThenTwoEmails_isOneRow() {
        assertTrue(capture.recordIfNew(icici("INR 299.00 spent using ICICI Bank Card XX0012 on 13-Dec-26 on GOOGLEPLAY.",
                TransactionKeys.SOURCE_SMS_BROADCAST, T0)));
        assertFalse(capture.recordIfNew(icici(ALERT, TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0 + 20_000)));
        assertFalse(capture.recordIfNew(icici(NOTICE, TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0 + 54_000)));
        assertEquals(1, rows().size());
    }

    @Test
    public void twoEmailsWithoutAMessage_isOneRow() {
        assertTrue(capture.recordIfNew(icici(ALERT, TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0)));
        assertFalse(capture.recordIfNew(icici(NOTICE, TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0 + 34_000)));
        assertEquals(1, rows().size());
    }

    @Test
    public void sameCardEmailsHalfAnHourApart_areTwoPayments() {
        assertTrue(capture.recordIfNew(icici(ALERT, TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0)));
        assertTrue(capture.recordIfNew(icici(NOTICE, TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0 + 31 * MINUTE)));
        assertEquals(2, rows().size());
    }

    @Test
    public void emailsWithDifferentReferences_areTwoPayments() {
        assertTrue(capture.recordIfNew(email(EMAIL, T0)));
        assertTrue(capture.recordIfNew(email(EMAIL.replace("512345678901", "512345678999"), T0 + MINUTE)));
        assertEquals(2, rows().size());
    }

    @Test
    public void emailsForDifferentCards_areTwoPayments() {
        assertTrue(capture.recordIfNew(icici(ALERT, TransactionKeys.SOURCE_EMAIL_NOTIFICATION, T0)));
        assertTrue(capture.recordIfNew(icici(ALERT.replace("XX0012", "XX7777"), TransactionKeys.SOURCE_EMAIL_NOTIFICATION,
                T0 + MINUTE)));
        assertEquals(2, rows().size());
    }

    @Test
    public void creditAndDebitOfTheSameReference_areTwoRows() {
        assertTrue(capture.recordIfNew(sms(SMS, T0)));
        Transaction refund = email(EMAIL.replace("debited", "credited"), T0 + MINUTE);
        refund.setTransactionType("CREDIT");
        assertTrue(capture.recordIfNew(refund));
        assertEquals(2, rows().size());
    }
}
