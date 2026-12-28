package com.example.expensemate.assistant;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** The phone's side of relay/src/phone-api.ts. Every call blocks. */
final class RelayClient implements RequestRunner.Relay {
    private static final int TIMEOUT_MS = 8_000;

    private final String url;
    private final String credential;

    RelayClient(String url, String credential) {
        this.url = url;
        this.credential = credential;
    }

    static final class HttpException extends IOException {
        final int status;

        HttpException(int status) {
            super("HTTP " + status);
            this.status = status;
        }
    }

    /** Without a trailing slash, or null unless it is https, or http to this computer's emulator host. */
    static String cleanUrl(String typed) {
        try {
            URI uri = new URI(typed.trim());
            boolean local = "10.0.2.2".equals(uri.getHost()) || "localhost".equals(uri.getHost());
            boolean safe = "https".equals(uri.getScheme()) || (local && "http".equals(uri.getScheme()));
            if (!safe || uri.getHost() == null || uri.getUserInfo() != null) {
                return null;
            }
            return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() >= 0 ? ":" + uri.getPort() : "");
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }

    /** What this phone signs in with from now on. */
    static String register(String url) throws IOException, JSONException {
        return new RelayClient(url, null).call("POST", "/register", null).getString("credential");
    }

    String linkCode() throws IOException, JSONException {
        return call("POST", "/link-code", null).getString("code");
    }

    /** A link waiting for the user to allow it, or null. */
    JSONObject linkRequest() throws IOException, JSONException {
        return call("GET", "/link-request", null).optJSONObject("request");
    }

    /** False when that request has ended. */
    boolean decideLink(String id, boolean allow) throws IOException, JSONException {
        try {
            call("POST", "/link-request", new JSONObject().put("id", id).put("allow", allow));
            return true;
        } catch (HttpException e) {
            if (e.status == HttpURLConnection.HTTP_GONE) {
                return false;
            }
            throw e;
        }
    }

    void setPushToken(String token) throws IOException, JSONException {
        call("PUT", "/push-token", new JSONObject().put("token", token));
    }

    void unlink() throws IOException, JSONException {
        try {
            call("DELETE", "", null);
        } catch (HttpException e) {
            // Not known there: already unlinked
            if (e.status != HttpURLConnection.HTTP_UNAUTHORIZED) {
                throw e;
            }
        }
    }

    @Override
    public JSONObject claim() throws IOException, JSONException {
        return call("POST", "/claim", null).optJSONObject("request");
    }

    @Override
    public boolean answer(String id, ToolResult result) throws IOException, JSONException {
        try {
            call("POST", "/result", new JSONObject().put("id", id).put("ok", result.ok).put("body", result.body));
            return true;
        } catch (HttpException e) {
            if (e.status == HttpURLConnection.HTTP_GONE) {
                return false;
            }
            throw e;
        }
    }

    private JSONObject call(String method, String path, JSONObject body) throws IOException, JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url + "/phone" + path).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            // The credential goes to the relay and nowhere it might point
            connection.setInstanceFollowRedirects(false);
            if (credential != null) {
                connection.setRequestProperty("Authorization", "Bearer " + credential);
            }
            if (body != null) {
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setFixedLengthStreamingMode(bytes.length);
                connection.getOutputStream().write(bytes);
            }
            int status = connection.getResponseCode();
            if (status < 200 || status > 299) {
                throw new HttpException(status);
            }
            String text = status == HttpURLConnection.HTTP_NO_CONTENT ? "" : read(connection.getInputStream());
            return text.isEmpty() ? new JSONObject() : new JSONObject(text);
        } finally {
            connection.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = in.read(buffer)) > 0) {
            out.write(buffer, 0, count);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
