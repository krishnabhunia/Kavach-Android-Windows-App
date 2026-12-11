package com.kavach.app;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Protocol v1: nonce || ciphertext || GCM tag, bound to device and event IDs. */
public final class Crypto {
    private Crypto() {}
    public static byte[] key(String value) {
        byte[] result = Base64.getDecoder().decode(value);
        if (result.length != 32) throw new IllegalArgumentException("Pairing key must be 32 bytes");
        return result;
    }
    public static String seal(String key, String device, String id, String json) throws Exception {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        if (data.length > 22000) throw new IllegalArgumentException("Event is too large");
        byte[] nonce = new byte[12];
        new SecureRandom().nextBytes(nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key(key), "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(("kavach:v1:" + device + ":" + id).getBytes(StandardCharsets.UTF_8));
        byte[] encrypted = cipher.doFinal(data);
        byte[] output = Arrays.copyOf(nonce, nonce.length + encrypted.length);
        System.arraycopy(encrypted, 0, output, nonce.length, encrypted.length);
        return Base64.getEncoder().encodeToString(output);
    }
    public static String open(String key, String device, String id, String blob) throws Exception {
        byte[] data = Base64.getDecoder().decode(blob);
        if (data.length < 28 || data.length > 24000) throw new IllegalArgumentException("Invalid envelope");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key(key), "AES"),
                new GCMParameterSpec(128, Arrays.copyOfRange(data, 0, 12)));
        cipher.updateAAD(("kavach:v1:" + device + ":" + id).getBytes(StandardCharsets.UTF_8));
        return new String(cipher.doFinal(data, 12, data.length - 12), StandardCharsets.UTF_8);
    }
}
