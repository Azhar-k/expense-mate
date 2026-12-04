package com.example.expensemate.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.example.expensemate.data.Transaction;

import org.junit.Test;

import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class CsvExportTest {
    @Test
    public void oneLinePerTransactionUnderAHeader() {
        Transaction t = new Transaction();
        t.setAmount(1250.5);
        t.setTransactionType("DEBIT");
        t.setCurrency("INR");
        t.setCategory("Food");
        t.setReceiverName("Cafe, \"Corner\"");
        t.setAccountId(1L);
        t.setFundId(2L);
        Calendar when = Calendar.getInstance();
        when.clear();
        when.set(2026, Calendar.DECEMBER, 4, 9, 5);
        t.setDate(when.getTime());
        Map<Long, String> accounts = new HashMap<>();
        accounts.put(1L, "HDFC");
        Map<Long, String> funds = new HashMap<>();
        funds.put(2L, "Everyday");

        String[] lines = CsvExport.build(Collections.singletonList(t), accounts, funds).split("\r\n");

        assertTrue("Starts with a byte order mark for Excel", lines[0].startsWith("﻿Date,Type,Amount"));
        assertEquals("2026-12-04 09:05,Debit,1250.5,INR,Food,\"Cafe, \"\"Corner\"\"\",,HDFC,Everyday,No,No,No,",
                lines[1]);
    }

    @Test
    public void textThatLooksLikeAFormulaIsNotRun() {
        assertEquals("\"'=HYPERLINK(\"\"x\"\")\"", CsvExport.cell("=HYPERLINK(\"x\")", false));
        assertEquals("'-5 cashback", CsvExport.cell("-5 cashback", false));
        assertEquals("'+91 phone", CsvExport.cell("+91 phone", false));
        assertEquals("Line\nbreak in quotes", "\"Line\nbreak\"", CsvExport.cell("Line\nbreak", false));
    }
}
