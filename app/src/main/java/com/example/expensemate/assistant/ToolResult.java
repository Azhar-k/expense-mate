package com.example.expensemate.assistant;

import org.json.JSONObject;

/** What a tool call gives back: the reply for the assistant, and a line telling the user what happened. */
public final class ToolResult {
    public final boolean ok;
    /** The reply, or {@code {"error": "..."}} worded so the assistant can put its request right. */
    public final JSONObject body;
    /** For the notification, such as "Added ₹450 to Food". Null when nothing was read or changed. */
    public final String notice;

    private ToolResult(boolean ok, JSONObject body, String notice) {
        this.ok = ok;
        this.body = body;
        this.notice = notice;
    }

    static ToolResult ok(JSONObject body, String notice) {
        return new ToolResult(true, body, notice);
    }

    public static ToolResult error(String message) {
        return new ToolResult(false, new JSONObject(java.util.Collections.singletonMap("error", message)), null);
    }
}
