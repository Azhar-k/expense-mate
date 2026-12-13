package com.example.expensemate.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PaymentKeysTest {

    @Test
    public void referenceKey_readsTheCommonWordings() {
        assertEquals("512345678901", TransactionKeys.referenceKey("Rs 50 debited. UPI Ref No 512345678901."));
        assertEquals("512345678901", TransactionKeys.referenceKey("Rs 50 debited (Ref No. 512345678901)"));
        assertEquals("512345678901", TransactionKeys.referenceKey("RRN: 512345678901 - HDFC Bank"));
        assertEquals("HDFCN52026120512345", TransactionKeys.referenceKey("NEFT credit, UTR hdfcn52026120512345"));
        assertEquals("512345678901",
                TransactionKeys.referenceKey("Your UPI transaction reference number is 512345678901."));
        assertEquals("9876543210", TransactionKeys.referenceKey("Txn ID: 9876543210 at SHOP"));
    }

    @Test
    public void referenceKey_skipsWordsAndShortNumbers() {
        assertNull(TransactionKeys.referenceKey("Transaction amount Rs 50 at SHOP"));
        assertNull(TransactionKeys.referenceKey("Rs.55.00 spent at CornerCafe via UPI (Ref No. 1)."));
        assertNull(TransactionKeys.referenceKey("Your refund of Rs 300 is on its way"));
        assertNull(TransactionKeys.referenceKey(null));
    }

    @Test
    public void referenceKey_takesTheFirstRealReference() {
        assertEquals("512345678901",
                TransactionKeys.referenceKey("Transaction amount Rs 50. Ref 512345678901."));
    }

    @Test
    public void cardKey_isTheOneMaskedNumberShown() {
        assertEquals("4321", TransactionKeys.cardKey("debited from A/c XX4321 on 05-12-26"));
        assertEquals("1444", TransactionKeys.cardKey("spent on your Credit Card ending with 1444 at SHOP"));
        assertEquals("444", TransactionKeys.cardKey("Acct XX444 debited for Rs 600.00"));
    }

    @Test
    public void cardKey_isNullForNoneOrSeveral() {
        assertNull(TransactionKeys.cardKey("Rs 50 paid to SHOP"));
        assertNull(TransactionKeys.cardKey("Rs 500 moved from A/c XX1111 to A/c XX2222"));
    }

    @Test
    public void sameCard_matchesShorterAndLongerMasks() {
        assertTrue(TransactionKeys.sameCard("444", "1444"));
        assertTrue(TransactionKeys.sameCard("1444", "444"));
        assertFalse(TransactionKeys.sameCard("1445", "444"));
        assertFalse(TransactionKeys.sameCard(null, "444"));
    }

    @Test
    public void onlyEmailSourcesAreEmail() {
        assertTrue(TransactionKeys.isEmail(TransactionKeys.SOURCE_EMAIL_NOTIFICATION));
        assertFalse(TransactionKeys.isEmail(TransactionKeys.SOURCE_SMS_BROADCAST));
        assertFalse(TransactionKeys.isEmail(null));
    }
}
