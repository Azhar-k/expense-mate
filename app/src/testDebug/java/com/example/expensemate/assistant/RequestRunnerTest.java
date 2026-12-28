package com.example.expensemate.assistant;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RequestRunnerTest {
    private final Deque<JSONObject> waiting = new ArrayDeque<>();
    private final List<String> ran = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();
    private final List<String> answers = new ArrayList<>();
    private long now = 1000;
    private long claimTakes;
    private int claimFailures;
    private int answerFailures;
    private boolean allowed = true;

    private final RequestRunner.Relay relay = new RequestRunner.Relay() {
        @Override
        public JSONObject claim() throws IOException {
            if (claimFailures > 0) {
                claimFailures--;
                throw new IOException("no network yet");
            }
            now += claimTakes;
            return waiting.poll();
        }

        @Override
        public boolean answer(String id, ToolResult result) throws IOException {
            if (answerFailures > 0) {
                answerFailures--;
                throw new IOException("lost");
            }
            answers.add(id + " " + result.ok + " " + result.body);
            return true;
        }
    };

    private void runAll() throws Exception {
        new RequestRunner(relay, (tool, arguments) -> {
            ran.add(tool + arguments);
            return ToolResult.ok(new JSONObject(), "Did " + tool);
        }, (tool, notice) -> shown.add(notice), () -> allowed, () -> now, 0).runAll();
    }

    private void request(String id, String tool) throws Exception {
        waiting.add(new JSONObject().put("id", id).put("tool", tool).put("arguments", new JSONObject())
                .put("expiresInMs", 5000));
    }

    @Test
    public void runsEverythingWaitingAndShowsIt() throws Exception {
        request("1", "add");
        request("2", "list");
        runAll();
        assertEquals(List.of("add{}", "list{}"), ran);
        assertEquals(List.of("Did add", "Did list"), shown);
        assertEquals(List.of("1 true {}", "2 true {}"), answers);
    }

    @Test
    public void aRequestThatArrivesTooLateIsNotRun() throws Exception {
        request("1", "add");
        claimTakes = 5000;
        runAll();
        assertTrue(ran.isEmpty());
        assertTrue(answers.isEmpty());
    }

    @Test
    public void aLostAnswerIsSentAgainWithoutRunningAgain() throws Exception {
        request("1", "add");
        answerFailures = 2;
        runAll();
        assertEquals(1, ran.size());
        assertEquals(1, answers.size());
    }

    @Test
    public void theUserSeesAChangeEvenIfTheAnswerNeverArrives() throws Exception {
        request("1", "add");
        answerFailures = 3;
        runAll();
        assertEquals(List.of("Did add"), shown);
        assertTrue(answers.isEmpty());
    }

    @Test
    public void nothingRunsWhenAccessOrNotificationsAreOff() throws Exception {
        request("1", "add");
        allowed = false;
        runAll();
        assertTrue(ran.isEmpty());
        assertTrue(answers.get(0), answers.get(0).startsWith("1 false"));
    }

    @Test
    public void waitsForTheNetworkButNotForever() throws Exception {
        request("1", "add");
        claimFailures = 2;
        runAll();
        assertEquals(1, ran.size());
        claimFailures = 3;
        assertThrows(IOException.class, this::runAll);
    }

    @Test
    public void onlySafeAddressesAreAccepted() {
        assertEquals("https://relay.example.com", RelayClient.cleanUrl(" https://relay.example.com/mcp "));
        assertEquals("http://10.0.2.2:8787", RelayClient.cleanUrl("http://10.0.2.2:8787/"));
        assertNull(RelayClient.cleanUrl("http://relay.example.com"));
        assertNull(RelayClient.cleanUrl("https://user@relay.example.com"));
        assertNull(RelayClient.cleanUrl("relay"));
        assertNull(RelayClient.cleanUrl(""));
    }
}
