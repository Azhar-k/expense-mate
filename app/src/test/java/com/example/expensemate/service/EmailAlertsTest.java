package com.example.expensemate.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EmailAlertsTest {

    @Test
    public void body_addsTheSubjectOnlyWhenThePreviewLacksIt() {
        assertEquals("Debit alert\nRs 50 debited from A/c XX4321",
                EmailAlerts.body("Debit alert", "Rs 50 debited from A/c XX4321"));
        assertEquals("Debit alert\nRs 50 debited from A/c XX4321",
                EmailAlerts.body("Debit alert", "Debit alert\nRs 50 debited from A/c XX4321"));
        assertEquals("Debit alert", EmailAlerts.body("Debit alert", null));
        assertNull(EmailAlerts.body(null, "  "));
    }

    @Test
    public void looksLikeAlert_needsAnAccountOrAReference() {
        assertTrue(EmailAlerts.looksLikeAlert("Rs 50 debited from account ending 4321"));
        assertTrue(EmailAlerts.looksLikeAlert("Rs 50 paid to SHOP. UPI Ref No 512345678901"));
        assertFalse(EmailAlerts.looksLikeAlert("Get Rs 500 cashback when you spend Rs 2000 this weekend!"));
    }
}
