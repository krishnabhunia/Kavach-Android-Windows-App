package com.kavach.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.provider.CallLog;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Owner-started visible service. No boot receiver, hidden mode or background GPS. */
public class SharingService extends Service {
    public static volatile boolean running = false;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private long retryAfter = 0;
    private int failures = 0;
    private String notified = "";
    private interface Capture { void run() throws Exception; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("sharing", "Active device sharing", NotificationManager.IMPORTANCE_LOW));
        manager.createNotificationChannel(new NotificationChannel("requests", "Location requests", NotificationManager.IMPORTANCE_DEFAULT));
        Notification notification = notification("Sharing selected data. Tap to review or stop.");
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, notification);
        // A newly owner-started session never imports activity from a paused period.
        long now = System.currentTimeMillis();
        Wire.prefs(this).edit().putLong("call_since", now).putLong("sms_since", now)
                .putLong("call_cursor", 0).putLong("sms_cursor", 0).remove("battery_snapshot").apply();
        running = true;
        worker.scheduleWithFixedDelay(this::cycle, 0, 30, TimeUnit.SECONDS);
    }
    private Notification notification(String message) {
        PendingIntent open = PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 2, new Intent(this, SharingService.class).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, "sharing").setSmallIcon(R.drawable.ic_shield)
                .setContentTitle("Kavach sharing is ON").setContentText(message).setOngoing(true)
                .setContentIntent(open).addAction(new Notification.Action.Builder(null, "Stop sharing", stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP".equals(intent.getAction())) {
            Wire.prefs(this).edit().putBoolean("active", false).apply();
            try { Vault.put(this, "outbox", "[]"); }
            catch (Exception error) { Wire.prefs(this).edit().putString("sync_error", "Sharing stopped; unsent cache could not be cleared").apply(); }
            stopSelf();
        }
        return START_NOT_STICKY;
    }
    private boolean active() { return Wire.prefs(this).getBoolean("active", false); }
    private boolean notificationsAllowed() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel("sharing");
        return manager.areNotificationsEnabled() && channel != null
                && channel.getImportance() != NotificationManager.IMPORTANCE_NONE
                && (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED);
    }
    private String captureSafely(String category, Capture capture) {
        try { capture.run(); return ""; }
        catch (SecurityException error) {
            Wire.prefs(this).edit().putBoolean(category, false).apply();
            try { Vault.dropKind(this, category); } catch (Exception ignored) { }
            return category + " access was denied; that category was disabled. ";
        } catch (Exception error) {
            return category + " capture paused: " + error.getMessage() + ". ";
        }
    }
    private void cycle() {
        if (!active()) { stopSelf(); return; }
        if (System.currentTimeMillis() < retryAfter) return;
        try {
            if (!notificationsAllowed()) {
                Wire.prefs(this).edit().putString("sync_error", "Sharing stopped because its notifications were disabled").putBoolean("active", false).apply();
                stopSelf(); return;
            }
            // A full queue or one unavailable provider must not prevent draining uploads.
            String warnings = captureSafely("battery", this::captureBattery);
            warnings += captureSafely("call", () -> captureProvider("call", CallLog.Calls.CONTENT_URI, Manifest.permission.READ_CALL_LOG));
            warnings += captureSafely("sms", () -> captureProvider("sms", Uri.parse("content://sms"), Manifest.permission.READ_SMS));
            Wire.flush(this);
            if (!active()) return;
            Wire.api(this, "POST", "/v1/heartbeat", new JSONObject());
            JSONArray requests = Wire.prefs(this).getBoolean("location", false)
                    ? Wire.api(this, "GET", "/v1/commands", null).getJSONArray("requests") : new JSONArray();
            Vault.put(this, "requests", requests.toString());
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (requests.length() == 0) { manager.cancel(2); notified = ""; }
            else if (!requests.getJSONObject(0).getString("id").equals(notified)) {
                JSONObject request = requests.getJSONObject(0); notified = request.getString("id");
                PendingIntent open = PendingIntent.getActivity(this, 3, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
                    manager.notify(2, new Notification.Builder(this, "requests").setSmallIcon(R.drawable.ic_shield)
                            .setContentTitle("Location requested by " + request.getString("name"))
                            .setContentText("Open Kavach to approve or decline. No location has been sent.")
                            .setContentIntent(open).setAutoCancel(true).build());
            }
            failures = 0;
            Wire.prefs(this).edit().putLong("last_sync", System.currentTimeMillis()).putString("sync_error", warnings.trim()).apply();
        } catch (Exception error) {
            failures = Math.min(failures + 1, 4);
            retryAfter = System.currentTimeMillis() + Math.min(300000, 15000L * (1L << failures));
            Wire.prefs(this).edit().putString("sync_error", "Sync paused: " + error.getMessage()).apply();
        }
    }
    private void captureBattery() throws Exception {
        boolean level = Wire.prefs(this).getBoolean("battery", false);
        boolean charging = Wire.prefs(this).getBoolean("charging", false);
        if ((!level && !charging) || !active()) return;
        Intent state = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (state == null) return;
        JSONObject body = new JSONObject();
        int scale = state.getIntExtra(BatteryManager.EXTRA_SCALE, -1), value = state.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        if (level && scale > 0 && value >= 0) body.put("percent", Math.round(value * 100f / scale));
        if (charging) {
            int status = state.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            String label = switch (status) {
                case BatteryManager.BATTERY_STATUS_CHARGING -> "Charging";
                case BatteryManager.BATTERY_STATUS_FULL -> "Full";
                case BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging";
                case BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Plugged in, not charging";
                default -> "Unknown";
            };
            int plugged = state.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            body.put("charging", label).put("plugged", plugged != 0).put("power_source", switch (plugged) {
                case BatteryManager.BATTERY_PLUGGED_AC -> "AC";
                case BatteryManager.BATTERY_PLUGGED_USB -> "USB";
                case BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless";
                default -> plugged == 0 ? "Battery" : "Other";
            });
        }
        String snapshot = body.toString();
        if (!snapshot.equals(Wire.prefs(this).getString("battery_snapshot", ""))
                || System.currentTimeMillis() - Wire.prefs(this).getLong("battery_at", 0) > 900000) {
            Vault.enqueue(this, "battery", body, UUID.randomUUID().toString());
            Wire.prefs(this).edit().putString("battery_snapshot", snapshot).putLong("battery_at", System.currentTimeMillis()).apply();
        }
    }
    private void captureProvider(String kind, Uri uri, String permission) throws Exception {
        if (!active() || !Wire.prefs(this).getBoolean(kind, false)) return;
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            Wire.prefs(this).edit().putBoolean(kind, false).apply();
            Vault.dropKind(this, kind); return;
        }
        long since = Wire.prefs(this).getLong(kind + "_since", System.currentTimeMillis());
        long lastId = Wire.prefs(this).getLong(kind + "_cursor", 0);
        String[] columns = kind.equals("call") ? ProviderSchema.callColumns() : ProviderSchema.smsColumns();
        String selection = "date >= ? AND _id > ?" + (kind.equals("sms") ? " AND type IN (1,2)" : "");
        try (Cursor cursor = getContentResolver().query(uri, columns, selection,
                new String[]{Long.toString(since), Long.toString(lastId)}, "_id ASC")) {
            if (cursor == null) return;
            int count = 0;
            while (cursor.moveToNext() && count++ < 50 && active() && Wire.prefs(this).getBoolean(kind, false)) {
                long id = cursor.getLong(0), date = cursor.getLong(1);
                JSONObject body = new JSONObject().put("number", cursor.isNull(2) ? "Unknown" : cursor.getString(2)).put("occurred_at", date);
                if (kind.equals("call")) {
                    String direction = switch (cursor.getInt(4)) {
                        case CallLog.Calls.INCOMING_TYPE -> "Incoming";
                        case CallLog.Calls.OUTGOING_TYPE -> "Outgoing";
                        case CallLog.Calls.MISSED_TYPE -> "Missed";
                        case CallLog.Calls.REJECTED_TYPE -> "Rejected";
                        default -> "Other";
                    };
                    body.put("name", cursor.isNull(3) ? "" : cursor.getString(3)).put("direction", direction).put("duration_seconds", cursor.getLong(5));
                } else {
                    String text = cursor.isNull(3) ? "" : cursor.getString(3);
                    if (text.matches("(?is).*(otp|one.time|verification|security code|ओटीपी|पासवर्ड).*"))
                        text = text.replaceAll("(?<![0-9])[0-9]{4,8}(?![0-9])", "[code hidden]");
                    if (text.length() > 4000) text = text.substring(0, 4000) + " [truncated]";
                    body.put("text", text).put("direction", cursor.getInt(4) == 1 ? "Received" : "Sent");
                }
                String eventId = UUID.nameUUIDFromBytes((kind + ":" + id + ":" + date).getBytes(StandardCharsets.UTF_8)).toString();
                Vault.enqueue(this, kind, body, eventId);
                DurablePreferences.commit(Wire.prefs(this).edit().putLong(kind + "_cursor", id),
                        "Unable to save the " + kind + " provider cursor");
            }
        }
    }
    @Override public void onDestroy() {
        running = false; Wire.prefs(this).edit().putBoolean("active", false).apply();
        worker.shutdownNow(); getSystemService(NotificationManager.class).cancel(2);
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
