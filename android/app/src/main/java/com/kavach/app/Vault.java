package com.kavach.app;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

/** No credentials, SMS bodies or coordinates are saved in plaintext preferences. */
public final class Vault {
    private static final String ALIAS = "kavach.local.v1";
    private Vault() {}
    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore"); store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
            generator.generateKey();
        }
        return (SecretKey) store.getKey(ALIAS, null);
    }
    public static synchronized void put(Context context, String name, String text) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key());
        cipher.updateAAD((context.getPackageName() + ":" + name).getBytes(StandardCharsets.UTF_8));
        byte[] output = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] all = Arrays.copyOf(cipher.getIV(), 12 + output.length); System.arraycopy(output, 0, all, 12, output.length);
        boolean saved = context.getSharedPreferences("vault", Context.MODE_PRIVATE).edit()
                .putString(name, Base64.getEncoder().encodeToString(all)).commit();
        if (!saved) throw new IllegalStateException("Unable to save encrypted local data");
    }
    public static synchronized String get(Context context, String name, String fallback) throws Exception {
        String stored = context.getSharedPreferences("vault", Context.MODE_PRIVATE).getString(name, null);
        if (stored == null) return fallback;
        byte[] all = Base64.getDecoder().decode(stored);
        if (all.length < 28) throw new IllegalStateException("Damaged local data");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Arrays.copyOfRange(all, 0, 12)));
        cipher.updateAAD((context.getPackageName() + ":" + name).getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
    }
    public static JSONObject config(Context context) throws Exception {
        String value = get(context, "config", ""); return value.isEmpty() ? null : new JSONObject(value);
    }
    public static synchronized void enqueue(Context context, String kind, JSONObject body, String id) throws Exception {
        // Checked inside the same lock as queue mutations, so Stop + clear cannot be followed by stale collection.
        if (!BuildConfig.IS_SENDER || !Wire.prefs(context).getBoolean("active", false))
            throw new IllegalStateException("Sharing is stopped");
        JSONObject config = config(context);
        if (config == null) throw new IllegalStateException("Pair this device first");
        JSONArray queue = new JSONArray(get(context, "outbox", "[]"));
        for (int i = 0; i < queue.length(); i++) if (queue.getJSONObject(i).getString("id").equals(id)) return;
        if (queue.length() >= 500) throw new IllegalStateException("Offline queue is full. Reconnect before collecting more data.");
        JSONObject event = new JSONObject().put("kind", kind).put("time", System.currentTimeMillis()).put("body", body);
        queue.put(new JSONObject().put("id", id).put("kind", kind).put("blob",
                Crypto.seal(config.getString("key"), config.getString("device"), id, event.toString())));
        put(context, "outbox", queue.toString());
    }
    public static synchronized void removeQueued(Context context, String id) throws Exception {
        JSONArray queue = new JSONArray(get(context, "outbox", "[]")), kept = new JSONArray();
        for (int i = 0; i < queue.length(); i++) if (!queue.getJSONObject(i).getString("id").equals(id)) kept.put(queue.get(i));
        put(context, "outbox", kept.toString());
    }
    public static synchronized void dropKind(Context context, String kind) throws Exception {
        JSONArray queue = new JSONArray(get(context, "outbox", "[]")), kept = new JSONArray();
        for (int i = 0; i < queue.length(); i++) if (!queue.getJSONObject(i).optString("kind").equals(kind)) kept.put(queue.get(i));
        put(context, "outbox", kept.toString());
    }
    public static synchronized void forget(Context context) {
        context.getSharedPreferences("vault", Context.MODE_PRIVATE).edit().clear().commit();
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit();
    }
}
