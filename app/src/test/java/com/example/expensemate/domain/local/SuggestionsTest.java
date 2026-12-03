package com.example.expensemate.domain.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.expensemate.data.Account;
import com.example.expensemate.data.BillPayment;
import com.example.expensemate.data.PastTransaction;
import com.example.expensemate.util.BillLedger;
import com.example.expensemate.util.Periods;
import com.example.expensemate.data.RecurringPayment;
import com.example.expensemate.data.Transaction;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SuggestionsTest {
    private static final Set<String> CHOOSABLE = new HashSet<>(Arrays.asList("Food", "Fuel", "Shopping",
            "Groceries"));

    private static final Long DEFAULT_ACCOUNT = 1L;

    private long nextId = 1;

    private PastTransaction reviewed(String payee, String type, String category) {
        PastTransaction row = new PastTransaction();
        row.id = nextId++;
        row.receiverName = payee;
        row.transactionType = type;
        row.category = category;
        return row;
    }

    private static Account account(long id, String number) {
        Account account = new Account("Bank " + id, number, "Bank", null, null);
        account.setId(id);
        return account;
    }

    private static Date day(int dayOfMonth) {
        Calendar calendar = Calendar.getInstance();
        calendar.set(2026, Calendar.NOVEMBER, dayOfMonth, 10, 0, 0);
        return calendar.getTime();
    }

    private static RecurringPayment bill(long id, String name, double amount, int dueDay) {
        RecurringPayment bill = new RecurringPayment(name, amount, dueDay, null);
        bill.setId(id);
        return bill;
    }

    private static Transaction spend(String payee, double amount, int dayOfMonth) {
        return new Transaction(amount, "", day(dayOfMonth), "DEBIT", payee, "", "AX-BANK-S");
    }

    @Test
    public void payeeNameDropsHandlesRailsAndNumbers() {
        assertEquals("rahul sharma", Suggestions.payeeName("rahul.sharma@okhdfc"));
        assertEquals("acme", Suggestions.payeeName("NEFT-ACME LTD"));
        assertEquals("swiggy instamart", Suggestions.payeeName("UPI/SWIGGY INSTAMART/4321"));
        assertNull(Suggestions.payeeName("paytmqr2810050501@paytm"));
        assertNull(Suggestions.payeeName(null));
        // Backups restore a missing name as this text
        assertNull(Suggestions.payeeName("null"));
    }

    @Test
    public void similarNamesAreTheSamePayeeButDifferentPeopleAreNot() {
        assertTrue(Suggestions.similarity("swiggy", "swiggy instamart") >= Suggestions.SAME_PAYEE);
        assertTrue(Suggestions.similarity("rahul sharma", "rahul verma") < Suggestions.SAME_PAYEE);
        assertEquals(1.0, Suggestions.similarity("amazon", "amazon"), 1e-9);
    }

    @Test
    public void accountComesFromTheMaskedNumberInTheMessage() {
        List<Account> accounts = Arrays.asList(account(1, "50100012341234"), account(2, "9876"));
        assertEquals(Long.valueOf(1), Suggestions.accountFromMessage(
                "ICICI Bank Acct XX1234 debited for Rs 500.00", accounts));
        assertEquals(Long.valueOf(2), Suggestions.accountFromMessage(
                "Spent Rs 200 on your card ending 9876 at AMAZON", accounts));
        assertNull(Suggestions.accountFromMessage("Rs 500 debited from XX5555", accounts));
    }

    @Test
    public void twoOfYourAccountsInOneMessageSuggestNeither() {
        List<Account> accounts = Arrays.asList(account(1, "1234"), account(2, "9876"));
        assertNull(Suggestions.accountFromMessage("Acct XX1234 debited, XX9876 credited", accounts));
    }

    @Test
    public void anAccountWithoutANumberIsNotMatched() {
        Account cash = account(3, "");
        assertNull(Suggestions.accountFromMessage("Acct XX1234 debited", Collections.singletonList(cash)));
    }

    private PastTransaction message(String sender, String body, Long accountId) {
        PastTransaction row = reviewed("X", "DEBIT", "Food");
        row.smsSender = sender;
        row.smsBody = body;
        row.accountId = accountId;
        return row;
    }

    @Test
    public void accountFollowsTheBankSenderWhenPastMessagesAgree() {
        List<PastTransaction> history = new ArrayList<>();
        for (String sender : new String[] { "AX-ICICIT-S", "JD-ICICIT", "VM-ICICIT-T" }) {
            history.add(message(sender, "", 7L));
        }
        assertEquals(Long.valueOf(7), Suggestions.accountFromSender("BZ-ICICIT-S", history, DEFAULT_ACCOUNT));
        assertNull(Suggestions.accountFromSender("AX-KOTAKB-S", history, DEFAULT_ACCOUNT));
    }

    @Test
    public void olderRowsOnTheDefaultAccountDoNotOutvoteNewerOnes() {
        List<PastTransaction> history = new ArrayList<>();
        history.add(message("AX-ICICIT-S", "", 7L));
        history.add(message("AX-ICICIT-S", "", 7L));
        for (int i = 0; i < 20; i++) {
            history.add(message("AX-ICICIT-S", "", DEFAULT_ACCOUNT));
        }
        assertEquals(Long.valueOf(7), Suggestions.accountFromSender("AX-ICICIT-S", history, DEFAULT_ACCOUNT));
    }

    @Test
    public void onlyTheLatestMessagesFromABankDecideItsAccount() {
        List<PastTransaction> history = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            history.add(message("AX-ICICIT-S", "", 8L));
        }
        for (int i = 0; i < 10; i++) {
            history.add(message("AX-ICICIT-S", "", 7L));
        }
        assertEquals(Long.valueOf(8), Suggestions.accountFromSender("AX-ICICIT-S", history, DEFAULT_ACCOUNT));
    }

    @Test
    public void accountIsLearnedFromTheNumberEarlierMessagesShowed() {
        List<PastTransaction> history = Arrays.asList(
                message("AX-ICICIT-S", "Acct XX678 debited for Rs 50", 7L),
                message("AX-ICICIT-S", "INR 600 spent using ICICI Bank Card XX0012", 8L));
        assertEquals(Long.valueOf(8), Suggestions.accountFromPastMessages(
                "INR 99 spent using ICICI Bank Card XX0012 on AMAZON", history, DEFAULT_ACCOUNT));
        assertEquals(Long.valueOf(7), Suggestions.accountFromPastMessages(
                "ICICI Bank Acct XX678 debited for Rs 10", history, DEFAULT_ACCOUNT));
        assertNull(Suggestions.accountFromPastMessages("Acct XX999 debited", history, DEFAULT_ACCOUNT));
    }

    @Test
    public void theLatestAccountForANumberWins() {
        List<PastTransaction> history = Arrays.asList(
                message("AX-ICICIT-S", "Acct XX678 debited", 9L),
                message("AX-ICICIT-S", "Acct XX678 debited", 7L));
        assertEquals(Long.valueOf(9), Suggestions.accountFromPastMessages("Acct XX678 credited", history,
                DEFAULT_ACCOUNT));
    }

    @Test
    public void defaultAccountUnreviewedAndTransferMessagesTeachNothing() {
        PastTransaction waiting = message("AX-SBI-S", "Acct XX111 debited", 7L);
        waiting.needsReview = true;
        List<PastTransaction> history = Arrays.asList(
                waiting,
                message("AX-SBI-S", "Acct XX222 debited", DEFAULT_ACCOUNT),
                // A transfer names both ends, so it cannot say which account is which
                message("AX-SBI-S", "Your Ac Xx2974 debited for transfer to Ac Xx6738", 7L));
        assertNull(Suggestions.accountFromPastMessages("Acct XX111 debited", history, DEFAULT_ACCOUNT));
        assertNull(Suggestions.accountFromPastMessages("Acct XX222 debited", history, DEFAULT_ACCOUNT));
        assertNull(Suggestions.accountFromPastMessages("Ac Xx6738 credited", history, DEFAULT_ACCOUNT));
    }

    @Test
    public void oneEarlierPaymentIsEnoughToPickAFund() {
        PastTransaction row = reviewed("SWIGGY", "DEBIT", "Food");
        row.fundId = 4L;
        assertEquals(Long.valueOf(4), Suggestions.fundFromPayee("SWIGGY INSTAMART", "DEBIT",
                Collections.singletonList(row)));
    }

    @Test
    public void fundFollowsTheLatestSimilarPayeeOfTheSameType() {
        PastTransaction latest = reviewed("SWIGGY", "DEBIT", "Food");
        latest.fundId = 5L;
        PastTransaction older = reviewed("SWIGGY", "DEBIT", "Food");
        older.fundId = 4L;
        PastTransaction refund = reviewed("SWIGGY", "CREDIT", "Food");
        refund.fundId = 6L;
        PastTransaction waiting = reviewed("SWIGGY", "DEBIT", "Food");
        waiting.fundId = 7L;
        waiting.needsReview = true;
        List<PastTransaction> history = Arrays.asList(waiting, refund, latest, older);
        assertEquals(Long.valueOf(5), Suggestions.fundFromPayee("SWIGGY", "DEBIT", history));
        assertEquals(Long.valueOf(6), Suggestions.fundFromPayee("SWIGGY", "CREDIT", history));
        assertNull(Suggestions.fundFromPayee("RAHUL VERMA", "DEBIT", history));
    }

    @Test
    public void choicesAgreeWhenTwoOfTheLastThreeMatchOrTheOnlyOneDoes() {
        List<PastTransaction> settled = Arrays.asList(
                reviewed("SWIGGY", "DEBIT", "Food"),
                reviewed("Swiggy", "DEBIT", "Fuel"),
                reviewed("SWIGGY", "DEBIT", "Food"));
        assertTrue(Suggestions.choicesAgree("swiggy", "DEBIT", "Food", settled));
        assertTrue(Suggestions.choicesAgree("swiggy", "DEBIT", "Food",
                Collections.singletonList(reviewed("SWIGGY", "DEBIT", "Food"))));
        // Nothing to go by, so the remembered choice stands
        assertTrue(Suggestions.choicesAgree("swiggy", "DEBIT", "Food", Collections.emptyList()));
    }

    @Test
    public void aChangeOfMindIsNotSettled() {
        PastTransaction waiting = reviewed("SWIGGY", "DEBIT", "Food");
        waiting.needsReview = true;
        List<PastTransaction> history = Arrays.asList(
                waiting,
                reviewed("SWIGGY", "CREDIT", "Food"),
                reviewed("SWIGGY", "DEBIT", "Food"),
                reviewed("SWIGGY", "DEBIT", "Fuel"),
                reviewed("SWIGGY", "DEBIT", "Fuel"),
                // Older than the last three, so it does not count
                reviewed("SWIGGY", "DEBIT", "Food"));
        assertFalse(Suggestions.choicesAgree("swiggy", "DEBIT", "Food", history));
    }

    @Test
    public void categoryComesFromSimilarPayees() {
        List<PastTransaction> history = Arrays.asList(
                reviewed("SWIGGY", "DEBIT", "Food"),
                reviewed("SWIGGY", "DEBIT", "Food"),
                reviewed("SHELL PETROL", "DEBIT", "Fuel"));
        assertEquals("Food", Suggestions.category("SWIGGY INSTAMART", "DEBIT", CHOOSABLE, history));
    }

    @Test
    public void unreviewedDefaultAndOtherTypeRowsDoNotVote() {
        PastTransaction waiting = reviewed("SWIGGY", "DEBIT", "Food");
        waiting.needsReview = true;
        List<PastTransaction> history = Arrays.asList(
                waiting,
                reviewed("SWIGGY", "DEBIT", "Default"),
                reviewed("SWIGGY", "CREDIT", "Refunds"));
        assertNull(Suggestions.category("SWIGGY", "DEBIT", CHOOSABLE, history));
    }

    @Test
    public void deletedCategoryIsNotSuggested() {
        List<PastTransaction> history = Arrays.asList(
                reviewed("SWIGGY", "DEBIT", "Eating out"),
                reviewed("SWIGGY", "DEBIT", "Eating out"));
        assertNull(Suggestions.category("SWIGGY", "DEBIT", CHOOSABLE, history));
    }

    @Test
    public void splitVotesSuggestNoCategory() {
        List<PastTransaction> history = Arrays.asList(
                reviewed("AMAZON", "DEBIT", "Shopping"),
                reviewed("AMAZON", "DEBIT", "Groceries"));
        assertNull(Suggestions.category("AMAZON", "DEBIT", CHOOSABLE, history));
    }

    @Test
    public void billWithTheSameAmountDueTodayIsSuggested() {
        List<RecurringPayment> bills = Arrays.asList(bill(1, "Rent", 15000, 1), bill(2, "Gym", 1500, 1));
        assertEquals(Long.valueOf(1), Suggestions.bill(spend("MR LANDLORD", 15000, 2), bills,
                Collections.emptyList()));
    }

    @Test
    public void billThePayeePaidBeforeIsSuggestedEvenWhenTheAmountMoves() {
        PastTransaction lastMonth = reviewed("BESCOM", "DEBIT", "Utilities");
        lastMonth.linkedRecurringPaymentId = 3L;
        List<RecurringPayment> bills = Collections.singletonList(bill(3, "Electricity", 1200, 10));
        assertEquals(Long.valueOf(3), Suggestions.bill(spend("BESCOM BANGALORE", 1500, 9), bills,
                Collections.singletonList(lastMonth)));
    }

    @Test
    public void billNamedLikeThePayeeIsSuggested() {
        List<RecurringPayment> bills = Collections.singletonList(bill(4, "Netflix", 649, 20));
        assertEquals(Long.valueOf(4), Suggestions.bill(spend("NETFLIX.COM", 649, 5), bills,
                Collections.emptyList()));
    }

    @Test
    public void paidTransferAndIncomeBillsAreNotSuggested() {
        RecurringPayment paid = bill(5, "Rent", 15000, 1);
        Transaction rent = spend("MR LANDLORD", 15000, 2);
        BillLedger ledger = BillLedger.of(Collections.singletonList(
                BillPayment.paid(paid, Periods.of(rent.getDate()), day(1), null)));
        RecurringPayment transfer = bill(6, "Savings", 15000, 1);
        transfer.setFromFundId(1L);
        transfer.setToFundId(2L);
        List<RecurringPayment> bills = Arrays.asList(paid, transfer);
        assertNull("This month is paid, even if older ones were not",
                Suggestions.bill(rent, bills, ledger, Collections.emptyList()));

        Transaction income = spend("MR LANDLORD", 15000, 2);
        income.setTransactionType("CREDIT");
        assertNull(Suggestions.bill(income, Collections.singletonList(bill(7, "Rent", 15000, 1)),
                Collections.emptyList()));
    }

    @Test
    public void twoEquallyLikelyBillsSuggestNeither() {
        List<RecurringPayment> bills = Arrays.asList(bill(8, "Rent", 15000, 1), bill(9, "Loan EMI", 15000, 1));
        assertNull(Suggestions.bill(spend("SOMEONE", 15000, 1), bills, Collections.emptyList()));
    }
}
