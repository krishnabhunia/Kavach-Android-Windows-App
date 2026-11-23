package com.kavach.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/** Shared native UI; only the sender flavor declares sensitive permissions. */
public class MainActivity extends Activity {
    private static final int NAVY = Color.rgb(23, 36, 64), BLUE = Color.rgb(83, 100, 237);
    private LinearLayout root, content;
    private String page = "Home", filter = "all", pendingPermission = "";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private boolean refreshing = false, visible = false;
    private CancellationSignal locationCancellation;
    private final AtomicBoolean locationFinished = new AtomicBoolean(true);
    private JSONObject locatingRequest;
    private interface Work { void run() throws Exception; }
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            if (!BuildConfig.IS_SENDER) refreshReceiver();
            else if (page.equals("Home")) render();
            handler.postDelayed(this, 15000);
        }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state); UpdateJob.schedule(this); render();
        async(() -> Wire.checkUpdate(this), () -> { if (page.equals("Settings")) render(); }, false);
    }
    @Override public void onResume() {
        super.onResume(); visible = true; handler.removeCallbacks(ticker); handler.post(ticker);
    }
    @Override public void onStop() {
        visible = false; handler.removeCallbacks(ticker);
        if (!locationFinished.get()) {
            if (locationCancellation != null) locationCancellation.cancel();
            finishLocation(null, "cancelled");
        }
        super.onStop();
    }
    @Override public void onDestroy() { handler.removeCallbacksAndMessages(null); io.shutdownNow(); super.onDestroy(); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color) {
        GradientDrawable drawable = new GradientDrawable(); drawable.setColor(color); drawable.setCornerRadius(dp(16)); return drawable;
    }
    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(color);
        view.setPadding(0, dp(5), 0, dp(5)); return view;
    }
    private void note(LinearLayout parent, String value) { parent.addView(text(value, 14, Color.rgb(92, 104, 130))); }
    private LinearLayout card(String title) {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(12)); box.setBackground(shape(Color.WHITE));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.setMargins(0, dp(6), 0, dp(6)); content.addView(box, params);
        if (!title.isEmpty()) { TextView heading = text(title, 18, NAVY); heading.setTypeface(null, Typeface.BOLD); box.addView(heading); }
        return box;
    }
    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(this); button.setText(label); button.setAllCaps(false); button.setTextColor(Color.WHITE);
        button.setBackground(shape(BLUE)); button.setMinHeight(dp(48));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2); params.setMargins(0, dp(6), 0, dp(2));
        parent.addView(button, params); button.setOnClickListener(view -> action.run()); return button;
    }
    private void message(String title, String body) {
        if (!isFinishing() && !isDestroyed()) new AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton("OK", null).show();
    }
    private void async(Work work, Runnable done, boolean showError) {
        if (io.isShutdown()) return;
        io.execute(() -> {
            try { work.run(); runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) done.run(); }); }
            catch (Exception error) { if (showError) runOnUiThread(() -> message("Action not completed", String.valueOf(error.getMessage()))); }
        });
    }
    private String when(long value) { return value == 0 ? "Not yet" : DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(value)); }
    private void render() {
        if (isFinishing() || isDestroyed()) return;
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(Color.rgb(244, 246, 252));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars()); view.setPadding(bars.left, bars.top, bars.right, bars.bottom); return insets;
        });
        TextView title = text("  Kavach " + (BuildConfig.IS_SENDER ? "Sender" : "Receiver"), 24, Color.WHITE);
        title.setTypeface(null, Typeface.BOLD); title.setBackgroundColor(NAVY); title.setPadding(dp(10), dp(18), dp(10), dp(18)); root.addView(title);
        ScrollView scroll = new ScrollView(this); content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(10), dp(16), dp(16)); scroll.addView(content); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout navigation = new LinearLayout(this);
        for (String item : new String[]{"Home", "Activity", "Devices", "Settings"}) {
            Button tab = new Button(this); tab.setText(item); tab.setAllCaps(false); tab.setTextSize(12);
            tab.setTextColor(item.equals(page) ? BLUE : NAVY); tab.setBackgroundColor(item.equals(page) ? Color.rgb(226, 231, 255) : Color.WHITE);
            navigation.addView(tab, new LinearLayout.LayoutParams(0, dp(56), 1)); tab.setOnClickListener(view -> { page = item; render(); });
        }
        root.addView(navigation); setContentView(root);
        try {
            if (Vault.config(this) == null) { onboarding(); return; }
            switch (page) {
                case "Activity" -> activityPage();
                case "Devices" -> devicesPage();
                case "Settings" -> settingsPage();
                default -> { if (BuildConfig.IS_SENDER) senderHome(); else receiverHome(); }
            }
        } catch (Exception error) { note(card("Unable to read local data"), "Local encrypted data could not be opened. Reinstalling requires pairing again."); }
    }
    private void onboarding() {
        LinearLayout box = card(BuildConfig.IS_SENDER ? "Your phone. Your control." : "Connect a trusted phone");
        note(box, BuildConfig.IS_SENDER
                ? "Share only selected call details, SMS and battery information with receivers you approve. Location is sent only after you approve each request. Sharing is always visible and can be stopped."
                : "On the sender, open Devices → Pair a receiver. Paste its one-use invitation below. Invitations expire after 10 minutes.");
        EditText setup = new EditText(this); setup.setHint(BuildConfig.IS_SENDER ? "Paste private sender setup JSON" : "Paste receiver invitation JSON");
        setup.setMinLines(4); setup.setMaxLines(8); setup.setTextSize(13); box.addView(setup);
        CheckBox consent = new CheckBox(this); consent.setText("I own this device or have the device owner's explicit permission."); box.addView(consent);
        button(box, "Connect securely", () -> {
            if (!consent.isChecked()) { message("Consent required", "Only connect devices with their owners' knowledge and permission."); return; }
            String value = setup.getText().toString();
            if (value.length() > 16000) { message("Invalid setup", "Configuration is too large."); return; }
            async(() -> Wire.importSetup(this, value), this::render, true);
        });
        note(box, "v" + BuildConfig.VERSION_NAME + (BuildConfig.DEBUG ? " • disposable preview build" : ""));
    }
    private void senderHome() throws Exception {
        JSONObject config = Vault.config(this); LinearLayout status = card(SharingService.running ? "● Sharing is ON" : "Sharing is paused");
        note(status, config.optString("name", "My phone") + " · Last sync: " + when(Wire.prefs(this).getLong("last_sync", 0)));
        String error = Wire.prefs(this).getString("sync_error", ""); if (!error.isEmpty()) note(status, error);
        Intent battery = registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int percent = scale > 0 ? Math.round(100f * battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / scale) : 0;
            int state = battery.getIntExtra(BatteryManager.EXTRA_STATUS, 1);
            String charging = state == 2 ? "Charging" : state == 5 ? "Full" : battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 ? "Plugged in, not charging" : "Not charging";
            status.addView(text(percent + "%  ·  " + charging, 25, Color.rgb(18, 125, 71)));
        }
        note(status, "These are local phone readings. Only enabled categories are shared.");
        toggle("Caller details", "call", "New completed and missed calls; Android call-log permission required.");
        toggle("SMS messages", "sms", "New inbox and sent messages exposed by Android. Security-code masking is best effort.");
        toggle("Battery percentage", "battery", "Share the current level when it changes, with periodic refreshes.");
        toggle("Charging status", "charging", "Charging, full, unplugged or plugged in but not charging.");
        toggle("GPS · requested only", "location", "Every request needs your approval. No continuous tracking.");
        LinearLayout control = card("");
        button(control, SharingService.running ? "Stop sharing" : "Start visible sharing", () -> {
            if (SharingService.running) new AlertDialog.Builder(this).setTitle("Stop sharing?")
                    .setMessage("Stop collection and discard unsent events. An upload already in progress may finish. Previously received data is not deleted.")
                    .setPositiveButton("Stop", (dialog, which) -> {
                        Wire.prefs(this).edit().putBoolean("active", false).apply(); stopService(new Intent(this, SharingService.class));
                        if (locationCancellation != null) locationCancellation.cancel();
                        locationFinished.set(true); locationCancellation = null; locatingRequest = null;
                        async(() -> Vault.put(this, "outbox", "[]"), this::render, true);
                    }).setNegativeButton("Cancel", null).show();
            else startSharing();
        });
        JSONArray pending = new JSONArray(Vault.get(this, "requests", "[]"));
        if (SharingService.running && Wire.prefs(this).getBoolean("location", false) && pending.length() > 0)
            button(control, "Review location requests (" + pending.length() + ")", this::reviewLocation);
        note(control, "Unsent encrypted events: " + new JSONArray(Vault.get(this, "outbox", "[]")).length());
    }
    private void toggle(String title, String key, String detail) {
        LinearLayout box = card(""); Switch control = new Switch(this); control.setText(title); control.setTextSize(17); control.setTextColor(NAVY);
        control.setChecked(Wire.prefs(this).getBoolean(key, false)); box.addView(control); note(box, detail);
        control.setOnCheckedChangeListener((view, enabled) -> {
            if (enabled && key.equals("call") && checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
                pendingPermission = key; requestPermissions(new String[]{Manifest.permission.READ_CALL_LOG}, 10); return;
            }
            if (enabled && key.equals("sms") && checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
                pendingPermission = key; requestPermissions(new String[]{Manifest.permission.READ_SMS}, 10); return;
            }
            setCategory(key, enabled);
        });
    }
    private void setCategory(String key, boolean enabled) {
        var edit = Wire.prefs(this).edit().putBoolean(key, enabled).remove("battery_snapshot");
        if (enabled && (key.equals("call") || key.equals("sms"))) edit.putLong(key + "_since", System.currentTimeMillis()).putLong(key + "_cursor", 0);
        edit.apply();
        if (!enabled) {
            if (key.equals("location")) {
                if (locationCancellation != null) locationCancellation.cancel();
                locationFinished.set(true); locatingRequest = null; locationCancellation = null;
            }
            async(() -> Vault.dropKind(this, key.equals("charging") ? "battery" : key), this::render, true);
        }
    }
    private void startSharing() {
        boolean selected = false;
        for (String key : new String[]{"call", "sms", "battery", "charging", "location"}) selected |= Wire.prefs(this).getBoolean(key, false);
        if (!selected) { message("Choose what to share", "Enable at least one category first."); return; }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingPermission = "start"; requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10); return;
        }
        if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            message("Notifications are required", "Enable Kavach notifications in Android Settings. Sharing will not run invisibly."); return;
        }
        new AlertDialog.Builder(this).setTitle("Start sharing selected data?")
                .setMessage("All receivers you paired can read enabled data. A persistent notification remains visible. Location still requires approval each time. Calls and SMS from paused periods are not imported.")
                .setPositiveButton("Start sharing", (dialog, which) -> {
                    Wire.prefs(this).edit().putBoolean("active", true).putString("sync_error", "").apply();
                    try { startForegroundService(new Intent(this, SharingService.class)); handler.postDelayed(this::render, 400); }
                    catch (Exception error) { Wire.prefs(this).edit().putBoolean("active", false).apply(); message("Unable to start", error.getMessage()); }
                }).setNegativeButton("Cancel", null).show();
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != 10) return;
        boolean allowed = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        String pending = pendingPermission; pendingPermission = "";
        if (pending.equals("location")) {
            if (!locationFinished.get()) {
                if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) acquireLocation();
                else finishLocation(null, "denied");
            }
        } else if (pending.equals("start")) { if (allowed) startSharing(); }
        else if (!pending.isEmpty()) {
            setCategory(pending, allowed);
            if (!allowed) message("Permission not granted", "Android or your installer may restrict SMS/call-log access. Kavach will not bypass these restrictions. Other enabled categories still work.");
        }
        render();
    }
    private void refreshReceiver() {
        if (refreshing || io.isShutdown()) return;
        refreshing = true;
        io.execute(() -> {
            try { Wire.refresh(this); }
            catch (Exception error) { Wire.prefs(this).edit().putString("sync_error", String.valueOf(error.getMessage())).apply(); }
            finally { runOnUiThread(() -> { refreshing = false; if (visible && (page.equals("Home") || page.equals("Activity"))) render(); }); }
        });
    }
    private void receiverHome() throws Exception {
        JSONObject remote = new JSONObject(Vault.get(this, "remote", "{}"));
        boolean online = System.currentTimeMillis() / 1000.0 - remote.optDouble("last_seen", 0) < 90;
        LinearLayout status = card(remote.optString("name", "Paired phone"));
        note(status, (online ? "● Sender recently online" : "○ Sender offline or sharing paused") + " · Last seen: " + when((long)(remote.optDouble("last_seen") * 1000)));
        String error = Wire.prefs(this).getString("sync_error", ""); if (!error.isEmpty()) note(status, "Connection issue: " + error);
        JSONArray events = new JSONArray(Vault.get(this, "events", "[]"));
        int calls = 0, sms = 0; JSONObject battery = new JSONObject(), location = null; long batteryAt = 0;
        for (int i = 0; i < events.length(); i++) {
            JSONObject event = events.getJSONObject(i), body = event.optJSONObject("body"); if (body == null) continue;
            switch (event.optString("kind")) {
                case "call" -> calls++;
                case "sms" -> sms++;
                case "battery" -> { var keys = body.keys(); while (keys.hasNext()) { String key = keys.next(); battery.put(key, body.get(key)); } batteryAt = event.optLong("time"); }
                case "location" -> { if (body.optString("status").equals("shared")) location = body; }
                default -> { }
            }
        }
        LinearLayout energy = card("Battery & charging");
        energy.addView(text((battery.has("percent") ? battery.optInt("percent") + "%" : "—") + "  ·  " + battery.optString("charging", "Not shared"), 26, Color.rgb(18, 125, 71)));
        note(energy, "Last battery event: " + when(batteryAt) + " · " + battery.optString("power_source", ""));
        note(card("Received activity"), calls + " calls    ·    " + sms + " SMS\nCounts reflect locally retained records, not today's totals.");
        LinearLayout gps = card("Location · on request"); note(gps, "The sender must approve. Requests expire after three minutes.");
        button(gps, "Request location", () -> async(() -> Wire.api(this, "POST", "/v1/location-requests", new JSONObject()),
                () -> { message("Request sent", "Waiting for approval on the sender phone. No location is collected automatically."); refreshReceiver(); }, true));
        JSONArray requests = new JSONArray(Vault.get(this, "remote_requests", "[]"));
        if (requests.length() > 0) note(gps, "Latest request: " + requests.getJSONObject(requests.length() - 1).optString("status"));
        if (location != null) {
            JSONObject last = location;
            note(gps, last.optDouble("latitude") + ", " + last.optDouble("longitude") + " · ±" + Math.round(last.optDouble("accuracy")) + " m\nCaptured: " + when(last.optLong("captured_at")));
            button(gps, "Open last location in Maps", () -> openMap(last));
        }
        button(card(""), "Refresh now", this::refreshReceiver);
    }
    private void openMap(JSONObject point) {
        double latitude = point.optDouble("latitude", Double.NaN), longitude = point.optDouble("longitude", Double.NaN);
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude) || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + latitude + "," + longitude + "(Kavach)"))); }
        catch (Exception error) { message("Maps unavailable", "No compatible maps application is installed."); }
    }
    private void activityPage() throws Exception {
        LinearLayout filters = card("Activity");
        for (String value : new String[]{"all", "call", "sms", "battery", "location"})
            button(filters, (filter.equals(value) ? "✓ " : "") + value, () -> { filter = value; render(); }).setMinHeight(dp(40));
        JSONArray events = new JSONArray(Vault.get(this, BuildConfig.IS_SENDER ? "sent" : "events", "[]"));
        if (BuildConfig.IS_SENDER) note(filters, "Last successful sync: " + when(Wire.prefs(this).getLong("last_sync", 0)) + ". Unsent events stay encrypted on this phone.");
        if (events.length() == 0) note(card("No activity yet"), "Events appear here after a successful transfer.");
        int shown = 0;
        for (int i = events.length() - 1; i >= 0 && shown < 50; i--) {
            JSONObject event = events.getJSONObject(i); if (!filter.equals("all") && !filter.equals(event.optString("kind"))) continue;
            shown++; LinearLayout row = card(event.optString("kind").toUpperCase(java.util.Locale.ROOT) + " · " + when(event.optLong("time")));
            JSONObject body = event.optJSONObject("body"); if (body != null) note(row, describe(body));
        }
    }
    private String describe(JSONObject body) {
        if (body.has("text")) return body.optString("direction") + " · " + body.optString("number") + "\n" + body.optString("text");
        if (body.has("duration_seconds")) return body.optString("direction") + " · " + body.optString("name") + " " + body.optString("number") + "\nDuration: " + body.optLong("duration_seconds") + " seconds";
        if (body.has("request_id")) return "Location " + body.optString("status") + (body.has("latitude") ? " · " + body.optDouble("latitude") + ", " + body.optDouble("longitude") : "");
        return (body.has("percent") ? body.optInt("percent") + "%  " : "") + body.optString("charging") + "  " + body.optString("power_source");
    }
    private void devicesPage() throws Exception {
        JSONObject config = Vault.config(this); LinearLayout box = card(config.optString("name", "Paired phone"));
        note(box, "Device: " + config.getString("device") + "\nRelay: " + config.getString("server"));
        if (BuildConfig.IS_SENDER) {
            button(box, "Pair a receiver", () -> {
                EditText name = new EditText(this); name.setHint("For example: My Windows PC");
                new AlertDialog.Builder(this).setTitle("Name this trusted receiver").setView(name)
                        .setMessage("This receiver will be able to read shared data, including retained history. Share the invitation privately; it contains your encryption key.")
                        .setPositiveButton("Create invitation", (dialog, which) -> {
                            String label = name.getText().toString().trim(); if (label.isEmpty() || label.length() > 80) { message("Invalid name", "Enter 1–80 characters."); return; }
                            final String[] result = {""}; async(() -> result[0] = Wire.invitation(this, label).toString(2), () -> {
                                EditText invitation = new EditText(this); invitation.setText(result[0]); invitation.setTextSize(12); invitation.setMinLines(5);
                                new AlertDialog.Builder(this).setTitle("One use · expires in 10 minutes").setView(invitation)
                                        .setPositiveButton("Share privately", (d, w) -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, result[0]), "Share receiver invitation")))
                                        .setNegativeButton("Close", null).show();
                            }, true);
                        }).setNegativeButton("Cancel", null).show();
            });
            button(box, "Manage / revoke receivers", () -> {
                final JSONArray[] receivers = {new JSONArray()}; async(() -> receivers[0] = Wire.api(this, "GET", "/v1/receivers", null).getJSONArray("receivers"), () -> {
                    String[] labels = new String[receivers[0].length()]; for (int i = 0; i < labels.length; i++) labels[i] = receivers[0].optJSONObject(i).optString("name");
                    if (labels.length == 0) { message("Receivers", "No receivers are paired yet."); return; }
                    new AlertDialog.Builder(this).setTitle("Select a receiver to revoke").setItems(labels, (dialog, which) -> {
                        String id = receivers[0].optJSONObject(which).optString("id");
                        new AlertDialog.Builder(this).setTitle("Revoke " + labels[which] + "?").setMessage("Future relay access is blocked. Data already copied to that receiver cannot be recalled.")
                                .setPositiveButton("Revoke", (d, w) -> async(() -> Wire.api(this, "DELETE", "/v1/receivers/" + id, null), () -> message("Revoked", "Receiver access was removed."), true)).setNegativeButton("Cancel", null).show();
                    }).setNegativeButton("Close", null).show();
                }, true);
            });
        }
        button(box, BuildConfig.IS_SENDER ? "Delete sender and all pairings" : "Forget this receiver connection", () -> new AlertDialog.Builder(this)
                .setTitle("Disconnect?").setMessage(BuildConfig.IS_SENDER ? "This deletes relay history and revokes every receiver. A new sender setup will be required." : "Remove credentials and cached data from this device. Also revoke this receiver from the sender to invalidate its server credential.")
                .setPositiveButton("Disconnect", (dialog, which) -> {
                    if (BuildConfig.IS_SENDER) { Wire.prefs(this).edit().putBoolean("active", false).apply(); stopService(new Intent(this, SharingService.class)); }
                    async(() -> { if (BuildConfig.IS_SENDER) Wire.api(this, "DELETE", "/v1/device", null); Vault.forget(this); }, this::render, true);
                }).setNegativeButton("Cancel", null).show());
    }
    private void settingsPage() throws Exception {
        LinearLayout box = card("Kavach v" + BuildConfig.VERSION_NAME);
        note(box, BuildConfig.DEBUG ? "Preview package: disposable debug signature. Do not use it for sensitive production data." : "Installed application version");
        Switch beta = new Switch(this); beta.setText("Include beta updates"); beta.setChecked(Wire.prefs(this).getBoolean("beta", false)); box.addView(beta);
        beta.setOnCheckedChangeListener((view, checked) -> { Wire.prefs(this).edit().putBoolean("beta", checked).apply(); async(() -> Wire.checkUpdate(this), this::render, true); });
        Switch daily = new Switch(this); daily.setText("Check for updates daily"); daily.setChecked(Wire.prefs(this).getBoolean("daily_updates", true)); box.addView(daily);
        daily.setOnCheckedChangeListener((view, checked) -> { Wire.prefs(this).edit().putBoolean("daily_updates", checked).apply(); UpdateJob.schedule(this); });
        note(box, "Private GitHub releases require a fine-grained token with read-only Contents access to this repository. Never enter the relay administrator token here.");
        EditText token = new EditText(this); token.setHint("GitHub token (stored encrypted)"); token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD); box.addView(token);
        button(box, "Save GitHub token", () -> {
            String value = token.getText().toString().trim();
            async(() -> Vault.put(this, "github_token", value), () -> { token.setText(""); message("Saved", "The token is encrypted in Android Keystore-backed storage."); }, true);
        });
        button(box, "Check GitHub updates", () -> async(() -> Wire.checkUpdate(this), () -> {
            render(); if (Wire.prefs(this).getString("update_version", "").isEmpty()) message("Up to date", "No newer release is available on the selected channel.");
        }, true));
        String version = Wire.prefs(this).getString("update_version", "");
        if (!version.isEmpty()) button(box, "Open release v" + version, () -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Wire.prefs(this).getString("update_url", "")))));
        note(box, "Android updates require downloading the matching APK from the release ZIP and confirming installation. Silent installation is not attempted.");
        if (BuildConfig.IS_SENDER) button(card("Privacy"), "Clear relay history", () -> new AlertDialog.Builder(this).setTitle("Clear relay history?")
                .setMessage("Previously downloaded copies on receivers are not removed.").setPositiveButton("Clear", (d, w) -> async(() -> Wire.api(this, "DELETE", "/v1/history", null), () -> message("Cleared", "Relay history was deleted."), true)).setNegativeButton("Cancel", null).show());
    }
    private void reviewLocation() {
        try {
            if (!BuildConfig.IS_SENDER || !SharingService.running || !Wire.prefs(this).getBoolean("location", false)) return;
            JSONArray pending = new JSONArray(Vault.get(this, "requests", "[]")); if (pending.length() == 0) return;
            JSONObject request = pending.getJSONObject(0);
            new AlertDialog.Builder(this).setTitle("Share one location with " + request.optString("name") + "?")
                    .setMessage("Your current location and accuracy will be shared once with paired receivers. This does not enable tracking.")
                    .setPositiveButton("Approve once", (d, w) -> {
                        if (!locationFinished.compareAndSet(true, false)) return;
                        locatingRequest = request;
                        async(() -> {
                            try {
                                JSONArray current = Wire.api(this, "GET", "/v1/commands", null).getJSONArray("requests");
                                boolean found = false; for (int i = 0; i < current.length(); i++) if (current.getJSONObject(i).getString("id").equals(request.getString("id"))) found = true;
                                if (!found) throw new IllegalStateException("Request expired or was cancelled");
                            } catch (Exception error) { locationFinished.set(true); throw error; }
                        }, () -> {
                            if (locationFinished.get() || locatingRequest != request) return;
                            if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                                pendingPermission = "location"; requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 10);
                            } else acquireLocation();
                        }, true);
                    }).setNegativeButton("Decline", (d, w) -> {
                        if (locationFinished.compareAndSet(true, false)) { locatingRequest = request; finishLocation(null, "denied"); }
                    }).setNeutralButton("Later", null).show();
        } catch (Exception error) { message("Request unavailable", error.getMessage()); }
    }
    // The receiver flavor intentionally declares no location permissions. This code is
    // sender-only and checks the currently granted coarse/fine permission at runtime;
    // lint cannot infer that BuildConfig.IS_SENDER is false for the receiver variant.
    @SuppressLint("MissingPermission")
    private void acquireLocation() {
        if (locationFinished.get()) return;
        if (!visible || !BuildConfig.IS_SENDER || !SharingService.running || !Wire.prefs(this).getBoolean("location", false)) { finishLocation(null, "cancelled"); return; }
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            finishLocation(null, "denied"); return;
        }
        LocationManager manager = getSystemService(LocationManager.class);
        boolean fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        String provider = fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
        if (!manager.isProviderEnabled(provider)) { finishLocation(null, "unavailable"); message("Location unavailable", "Enable Location in Android Settings, then request again."); return; }
        CancellationSignal current = new CancellationSignal(); locationCancellation = current;
        Toast.makeText(this, "Obtaining one location. Keep this screen open.", Toast.LENGTH_LONG).show();
        try {
            manager.getCurrentLocation(provider, current, getMainExecutor(), location -> {
                if (locationCancellation != current) return;
                if (!visible || location == null || SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos() > 30_000_000_000L)
                    finishLocation(null, "unavailable");
                else finishLocation(location, "shared");
            });
            handler.postDelayed(() -> {
                if (locationCancellation == current && !locationFinished.get()) { current.cancel(); finishLocation(null, "unavailable"); }
            }, 45000);
        } catch (SecurityException error) { finishLocation(null, "denied"); }
    }
    private void finishLocation(Location location, String status) {
        if (!locationFinished.compareAndSet(false, true) || locatingRequest == null) return;
        locationCancellation = null; JSONObject request = locatingRequest; locatingRequest = null;
        async(() -> {
            JSONObject body = new JSONObject().put("status", status);
            if (location != null) body.put("latitude", location.getLatitude()).put("longitude", location.getLongitude())
                    .put("accuracy", location.getAccuracy()).put("captured_at", location.getTime()).put("provider", location.getProvider());
            Wire.respondLocation(this, request, body);
            boolean sent = false;
            JSONArray history = new JSONArray(Vault.get(this, "sent", "[]"));
            for (int i = 0; i < history.length(); i++) {
                JSONObject previous = history.getJSONObject(i).optJSONObject("body");
                if (previous != null && request.getString("id").equals(previous.optString("request_id"))) sent = true;
            }
            if (!sent) throw new IllegalStateException("Request expired or was cancelled. No location was shared.");
            Vault.put(this, "requests", Wire.api(this, "GET", "/v1/commands", null).getJSONArray("requests").toString());
        }, () -> { render(); if (visible) message("Location response sent", status.equals("shared") ? "One location was shared. No tracking remains active." : "Response: " + status); }, true);
    }
}
