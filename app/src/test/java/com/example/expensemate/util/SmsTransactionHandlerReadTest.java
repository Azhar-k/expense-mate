package com.example.expensemate.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.expensemate.data.DefaultMessagePatterns;
import com.example.expensemate.data.MessagePattern;
import com.example.expensemate.data.Transaction;
import com.example.expensemate.data.TransactionKeys;
import com.example.expensemate.domain.CaptureService;
import com.example.expensemate.util.SmsTransactionHandler.MessageRead;

import org.junit.Test;

import java.util.Calendar;
import java.util.Date;
import java.util.List;

/** A pasted message is read and filled in, but never saved until the person says so. */
public class SmsTransactionHandlerReadTest {
    private static final String CARD_SPEND = "Rs 1,23,000.00 spent on ICICI Bank Card XX3333 on 03-Oct-26 at "
            + "TEST HOSPITAL. Avl Lmt: Rs 2,00,000.00. To dispute, call 18002662/SMS BLOCK 3333 to 9215676766.";

    private static final class FakeCapture implements CaptureService {
        Long recorded;
        int prepared;
        int saved;

        @Override
        public List<MessagePattern> patterns() {
            return DefaultMessagePatterns.all();
        }

        @Override
        public boolean recordIfNew(Transaction parsed) {
            saved++;
            return true;
        }

        @Override
        public void prepare(Transaction parsed) {
            prepared++;
            parsed.setFundId(7L);
        }

        @Override
        public Long findRecorded(String messageBody) {
            return recorded;
        }
    }

    private static Date now() {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(2026, Calendar.DECEMBER, 5, 18, 0, 0);
        return calendar.getTime();
    }

    @Test
    public void readMessageIsFilledInButNotSaved() {
        FakeCapture capture = new FakeCapture();
        MessageRead read = SmsTransactionHandler.read(CARD_SPEND, "", capture, now(), TransactionKeys.SOURCE_PASTE);

        assertEquals(MessageRead.Kind.READ, read.kind);
        assertEquals(0, capture.saved);
        assertEquals(1, capture.prepared);
        Transaction transaction = read.transaction;
        assertNotNull(transaction);
        assertEquals(123000.0, transaction.getAmount(), 0.001);
        assertEquals("TEST HOSPITAL", transaction.getReceiverName());
        assertEquals(Long.valueOf(7), transaction.getFundId());
        assertEquals(TransactionKeys.bodyKey(CARD_SPEND), transaction.getDedupKey());
        assertEquals(TransactionKeys.SOURCE_PASTE, transaction.getSource());
        // The message's own date, not the day it was pasted
        Calendar date = Calendar.getInstance();
        date.setTime(transaction.getDate());
        assertEquals(3, date.get(Calendar.DAY_OF_MONTH));
        assertEquals(Calendar.OCTOBER, date.get(Calendar.MONTH));
        assertNotNull(read.writtenDate);
    }

    @Test
    public void alreadySavedMessageIsNotReadAgain() {
        FakeCapture capture = new FakeCapture();
        capture.recorded = 42L;
        MessageRead read = SmsTransactionHandler.read(CARD_SPEND, "", capture, now(), TransactionKeys.SOURCE_PASTE);

        assertEquals(MessageRead.Kind.RECORDED, read.kind);
        assertEquals(Long.valueOf(42), read.recordedId);
        assertEquals(0, capture.prepared);
    }

    @Test
    public void messageNoPatternReads() {
        FakeCapture capture = new FakeCapture();
        MessageRead read = SmsTransactionHandler.read("Gave the plumber four hundred on 01-12-2026", "", capture,
                now(), TransactionKeys.SOURCE_PASTE);

        assertEquals(MessageRead.Kind.NOT_READ, read.kind);
        assertNull(read.transaction);
        assertNotNull(read.writtenDate);
        assertFalse(capture.prepared > 0);
        assertTrue(read.body.contains("plumber"));
    }
}
