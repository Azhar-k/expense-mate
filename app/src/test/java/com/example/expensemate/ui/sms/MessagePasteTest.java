package com.example.expensemate.ui.sms;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

/** Pasted text is one message unless blank lines split it into several that each name an amount. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MessagePasteTest {
    @Test
    public void oneMessage() {
        List<String> parts = MessagePaste.split("  Rs 500 debited from a/c XX1 to SWIGGY  ");
        assertEquals(1, parts.size());
        assertEquals("Rs 500 debited from a/c XX1 to SWIGGY", parts.get(0));
    }

    @Test
    public void oneMessageWithABlankLineOfItsOwn() {
        String text = "Rs 500 debited from a/c XX1 to SWIGGY\n\nNot you? Call 1800 000";
        assertEquals(1, MessagePaste.split(text).size());
    }

    @Test
    public void severalMessages() {
        String text = "Rs 500 debited from a/c XX1 to SWIGGY\r\n\r\nINR 1,200.00 credited to a/c XX1\n \nRs.75 spent at TEA";
        List<String> parts = MessagePaste.split(text);
        assertEquals(3, parts.size());
        assertEquals("INR 1,200.00 credited to a/c XX1", parts.get(1));
    }
}
