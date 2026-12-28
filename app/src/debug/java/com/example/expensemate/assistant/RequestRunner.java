package com.example.expensemate.assistant;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Works through what is waiting at the relay. The relay hands each request out once, so nothing here ever takes a
 * request a second time: a write runs once or not at all.
 */
final class RequestRunner {
    interface Relay {
        /** The next request, or null. */
        JSONObject claim() throws IOException, JSONException;

        /** False when the relay had stopped waiting. */
        boolean answer(String id, ToolResult result) throws IOException, JSONException;
    }

    interface Notices {
        void show(String tool, String notice);
    }

    private static final int TRIES = 3;

    private final Relay relay;
    private final BiFunction<String, JSONObject, ToolResult> tools;
    private final Notices notices;
    private final BooleanSupplier allowed;
    private final LongSupplier clock;
    private final long pauseMs;

    /**
     * @param allowed whether the user still lets Claude in and can see what it does, asked before every request
     * @param clock milliseconds that never jump
     */
    RequestRunner(Relay relay, BiFunction<String, JSONObject, ToolResult> tools, Notices notices,
            BooleanSupplier allowed, LongSupplier clock, long pauseMs) {
        this.relay = relay;
        this.tools = tools;
        this.notices = notices;
        this.allowed = allowed;
        this.clock = clock;
        this.pauseMs = pauseMs;
    }

    void runAll() throws IOException, JSONException, InterruptedException {
        while (true) {
            // Counted from before asking, so a slow reply shortens the time left rather than stretching it
            long asked = clock.getAsLong();
            JSONObject request = claim();
            if (request == null) {
                return;
            }
            run(request, asked + request.getLong("expiresInMs"));
        }
    }

    private void run(JSONObject request, long deadline) throws JSONException, InterruptedException {
        String tool = request.getString("tool");
        ToolResult result;
        if (!allowed.getAsBoolean()) {
            result = ToolResult.error("Claude access is off on the phone, or its notifications are. "
                    + "The user can turn them on in Expense Mate. Nothing was changed.");
        } else if (clock.getAsLong() >= deadline) {
            // Claude has been told this did not finish, and may have asked again
            return;
        } else {
            result = tools.apply(tool, request.getJSONObject("arguments"));
        }
        // Before answering: the user should see a change even if the answer never arrives
        if (result.notice != null) {
            notices.show(tool, result.notice);
        }
        answer(request.getString("id"), result);
    }

    // The network can take a moment to come back when the phone has just woken. A claim whose reply was lost is not
    // repeated by this: the relay will not hand the same request out again
    private JSONObject claim() throws IOException, JSONException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            try {
                return relay.claim();
            } catch (RelayClient.HttpException e) {
                throw e;
            } catch (IOException e) {
                if (attempt == TRIES) {
                    throw e;
                }
                Thread.sleep(pauseMs * attempt);
            }
        }
    }

    private void answer(String id, ToolResult result) throws JSONException, InterruptedException {
        for (int attempt = 1; attempt <= TRIES; attempt++) {
            try {
                relay.answer(id, result);
                return;
            } catch (IOException e) {
                Thread.sleep(pauseMs * attempt);
            }
        }
        // Claude is told the outcome is unknown, and to look before trying again
    }
}
