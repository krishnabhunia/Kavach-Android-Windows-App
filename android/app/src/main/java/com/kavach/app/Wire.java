package com.kavach.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

public final class Wire {
    public static final String REPOSITORY = "krishnabhunia/kavach-android-windows-app";
    private Wire() {}
    public static SharedPreferences prefs(Context context) { return context.getSharedPreferences("settings", Context.MODE_PRIVATE); }
    public static String origin(String text) throws Exception {
        URI uri = new URI(text);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || uri.getPath().equals("/")))
            throw new IllegalArgumentException("Enter an HTTPS server origin only");
        return text.replaceAll("/$", "");
    }
    public static String http(String method, String url, String token, JSONObject body) throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(20000);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "Kavach/" + BuildConfig.VERSION_NAME);
        if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
        try {
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                try (var stream = connection.getOutputStream()) { stream.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                if (status == 401) throw new IllegalStateException("Pairing expired, revoked or invalid");
                if (status == 429) throw new IllegalStateException("Rate limit reached; retry later");
                throw new IllegalStateException("Server returned HTTP " + status);
            }
            try (InputStream stream = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192]; int read;
                while ((read = stream.read(buffer)) != -1) {
                    if (output.size() + read > 8 * 1024 * 1024) throw new IllegalStateException("Response too large");
                    output.write(buffer, 0, read);
                }
                return output.toString(StandardCharsets.UTF_8.name());
            }
        } finally { connection.disconnect(); }
    }
    public static JSONObject api(Context context, String method, String path, JSONObject body) throws Exception {
        JSONObject config = Vault.config(context);
        if (config == null) throw new IllegalStateException("Pair this device first");
        if (!path.startsWith("/v1/")) throw new IllegalArgumentException("Invalid API path");
        return new JSONObject(http(method, origin(config.getString("server")) + path, config.getString("token"), body));
    }
    public static void importSetup(Context context, String text) throws Exception {
        if (Vault.config(context) != null) throw new IllegalStateException("Disconnect the existing device before importing another");
        JSONObject value = new JSONObject(text);
        String server = origin(value.getString("server"));
        Crypto.key(value.getString("key"));
        UUID.fromString(value.getString("device"));
        if (!BuildConfig.IS_SENDER && value.has("code")) {
            JSONObject claimed = new JSONObject(http("POST", server + "/v1/claim", "",
                    new JSONObject().put("code", value.getString("code"))));
            if (!claimed.getString("device").equals(value.getString("device"))) throw new IllegalArgumentException("Device mismatch");
            value = claimed.put("key", value.getString("key")).put("server", server);
        }
        String role = BuildConfig.IS_SENDER ? "sender" : "receiver";
        if (!role.equals(value.getString("role")) || value.getString("token").length() < 32 || value.getString("token").length() > 200)
            throw new IllegalArgumentException("Incorrect device role or credential");
        Vault.put(context, "config", value.toString());
        prefs(context).edit().putBoolean("consent", true).apply();
    }
    public static JSONObject invitation(Context context, String name) throws Exception {
        JSONObject invite = api(context, "POST", "/v1/pairings", new JSONObject().put("name", name));
        JSONObject config = Vault.config(context);
        return invite.put("server", config.getString("server")).put("device", config.getString("device"))
                .put("key", config.getString("key")).put("name", name);
    }
    private static boolean active(Context context) {
        return BuildConfig.IS_SENDER && prefs(context).getBoolean("active", false);
    }
    private static void rememberSent(Context context, JSONObject event, String id) throws Exception {
        JSONArray old = new JSONArray(Vault.get(context, "sent", "[]"));
        JSONArray kept = new JSONArray();
        for (int i = Math.max(0, old.length() - 199); i < old.length(); i++)
            if (!old.getJSONObject(i).optString("id").equals(id)) kept.put(old.get(i));
        kept.put(event.put("id", id)); Vault.put(context, "sent", kept.toString());
    }
    /** Call only under Wire's upload lock. A stopped session cannot begin another upload. */
    private static void transmit(Context context, JSONObject envelope) throws Exception {
        if (!active(context)) throw new IllegalStateException("Sharing is stopped");
        JSONObject config = Vault.config(context);
        String id = envelope.getString("id"), kind = envelope.getString("kind");
        JSONObject event = new JSONObject(Crypto.open(config.getString("key"), config.getString("device"), id, envelope.getString("blob")));
        JSONObject body = event.getJSONObject("body");
        boolean allowed = kind.equals("battery")
                ? (!body.has("percent") || prefs(context).getBoolean("battery", false))
                  && (!body.has("charging") || prefs(context).getBoolean("charging", false))
                : prefs(context).getBoolean(kind, false);
        if (!allowed) { Vault.removeQueued(context, id); return; }
        if (kind.equals("location")) {
            if (body.optDouble("request_expires_at", 0) * 1000 <= System.currentTimeMillis()) {
                Vault.removeQueued(context, id); return;
            }
            JSONArray pending = api(context, "GET", "/v1/commands", null).getJSONArray("requests");
            boolean found = false;
            for (int i = 0; i < pending.length(); i++)
                if (pending.getJSONObject(i).getString("id").equals(body.getString("request_id"))) found = true;
            if (!found) { Vault.removeQueued(context, id); return; }
        }
        if (!active(context)) throw new IllegalStateException("Sharing is stopped");
        api(context, "POST", "/v1/events", new JSONObject().put("id", id).put("blob", envelope.getString("blob")));
        if (kind.equals("location"))
            api(context, "POST", "/v1/commands/" + body.getString("request_id") + "/ack", new JSONObject());
        rememberSent(context, event, id);
        Vault.removeQueued(context, id);
    }
    public static synchronized void flush(Context context) throws Exception {
        for (int count = 0; count < 25 && active(context); count++) {
            JSONArray queue = new JSONArray(Vault.get(context, "outbox", "[]"));
            if (queue.length() == 0) return;
            transmit(context, queue.getJSONObject(0));
        }
    }
    /** Publish this approved response before acknowledging its request, even with a full backlog. */
    public static synchronized void respondLocation(Context context, JSONObject request, JSONObject body) throws Exception {
        if (!active(context) || !prefs(context).getBoolean("location", false)) throw new IllegalStateException("Location sharing is stopped");
        if (request.getDouble("expires_at") * 1000 <= System.currentTimeMillis()) throw new IllegalStateException("Location request expired");
        body.put("request_id", request.getString("id")).put("request_expires_at", request.getDouble("expires_at"));
        String id = UUID.nameUUIDFromBytes(("location:" + request.getString("id")).getBytes(StandardCharsets.UTF_8)).toString();
        Vault.enqueue(context, "location", body, id);
        JSONArray queue = new JSONArray(Vault.get(context, "outbox", "[]"));
        for (int i = 0; i < queue.length(); i++) if (queue.getJSONObject(i).getString("id").equals(id)) { transmit(context, queue.getJSONObject(i)); return; }
        throw new IllegalStateException("Location response was not queued");
    }
    public static void refresh(Context context) throws Exception {
        JSONObject config = Vault.config(context);
        if (config == null) return;
        for (int page = 0; page < 5; page++) {
            long after = prefs(context).getLong("cursor", 0);
            JSONObject response = api(context, "GET", "/v1/state?after=" + after, null);
            JSONObject current = Vault.config(context);
            if (current == null || !current.getString("token").equals(config.getString("token"))) return;
            JSONArray local = new JSONArray(Vault.get(context, "events", "[]"));
            JSONArray incoming = response.getJSONArray("events");
            for (int i = 0; i < incoming.length(); i++) {
                JSONObject item = incoming.getJSONObject(i);
                JSONObject event = new JSONObject(Crypto.open(config.getString("key"), config.getString("device"),
                        item.getString("id"), item.getString("blob")));
                event.put("id", item.getString("id")).put("seq", item.getLong("seq"));
                boolean exists = false;
                for (int j = 0; j < local.length(); j++) if (local.getJSONObject(j).optString("id").equals(item.getString("id"))) exists = true;
                if (!exists) local.put(event);
            }
            JSONArray kept = new JSONArray();
            for (int i = Math.max(0, local.length() - 500); i < local.length(); i++) kept.put(local.get(i));
            Vault.put(context, "events", kept.toString());
            Vault.put(context, "remote", response.getJSONObject("device").toString());
            Vault.put(context, "remote_requests", response.getJSONArray("requests").toString());
            prefs(context).edit().putLong("cursor", response.getLong("cursor"))
                    .putLong("last_sync", System.currentTimeMillis()).putString("sync_error", "").apply();
            if (!response.optBoolean("has_more")) break;
        }
    }
    public static int compareVersions(String left, String right) {
        String[] a = left.replaceFirst("^v", "").split("-beta\\.", 2);
        String[] b = right.replaceFirst("^v", "").split("-beta\\.", 2);
        int result = compareNumbers(a[0], b[0]);
        if (result != 0) return result;
        if (a.length != b.length) return a.length == 1 ? 1 : -1;
        return a.length == 1 ? 0 : compareNumbers(a[1], b[1]);
    }
    private static int compareNumbers(String left, String right) {
        String[] a = left.split("\\."); String[] b = right.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? Integer.parseInt(a[i]) : 0;
            int y = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }
    public static void checkUpdate(Context context) throws Exception {
        String token = Vault.get(context, "github_token", "");
        JSONArray releases = new JSONArray(http("GET", "https://api.github.com/repos/" + REPOSITORY + "/releases?per_page=100", token, null));
        String best = BuildConfig.VERSION_NAME; String link = "";
        boolean beta = prefs(context).getBoolean("beta", false);
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            String version = release.optString("tag_name").replaceFirst("^v", "");
            if (release.optBoolean("draft") || (!beta && (release.optBoolean("prerelease") || version.contains("-beta.")))
                    || !version.matches("\\d+\\.\\d+\\.\\d+(-beta\\.\\d+(\\.\\d+)?)?")) continue;
            if (compareVersions(version, best) > 0) {
                best = version;
                link = "https://github.com/" + REPOSITORY + "/releases/tag/v" + version;
            }
        }
        prefs(context).edit().putString("update_version", link.isEmpty() ? "" : best)
                .putString("update_url", link).putLong("last_update_check", System.currentTimeMillis()).apply();
    }
}
