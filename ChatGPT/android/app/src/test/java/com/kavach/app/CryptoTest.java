package com.kavach.app;

import static org.junit.Assert.*;
import java.util.Base64;
import javax.crypto.AEADBadTagException;
import org.junit.Test;

public class CryptoTest {
    private final String key = Base64.getEncoder().encodeToString(new byte[32]);
    @Test public void roundTripAndFreshNonce() throws Exception {
        String first = Crypto.seal(key, "phone", "event", "नमस्कार");
        String second = Crypto.seal(key, "phone", "event", "नमस्कार");
        assertNotEquals(first, second);
        assertEquals("नमस्कार", Crypto.open(key, "phone", "event", first));
    }
    @Test(expected = AEADBadTagException.class) public void rejectsDifferentDevice() throws Exception {
        Crypto.open(key, "other", "event", Crypto.seal(key, "phone", "event", "hello"));
    }
    @Test(expected = AEADBadTagException.class) public void rejectsDifferentEvent() throws Exception {
        Crypto.open(key, "phone", "different", Crypto.seal(key, "phone", "event", "hello"));
    }
    @Test(expected = IllegalArgumentException.class) public void rejectsShortKey() { Crypto.key("AAAA"); }
    @Test(expected = IllegalArgumentException.class) public void rejectsShortEnvelope() throws Exception {
        Crypto.open(key, "phone", "event", "AAAA");
    }
    @Test public void decryptsPythonInteroperabilityFixture() throws Exception {
        // Identical to common/testdata/protocol-v1.json; public synthetic test key only.
        String publicKey = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=";
        String device = "11111111-1111-4111-8111-111111111111";
        String event = "22222222-2222-4222-8222-222222222222";
        String blob = "AAECAwQFBgcICQoLPCC9cquB4CGvMvr4k8VaGeq74hbKSm1PFEWH6nkQIoh6MtqZ17UwolZE20VoI4bYSuGAKNc2B0/fM5T5vFPZzrtOrwm7v0dDYSmO8dFWWJkNVu41RtQRlKOc";
        assertEquals("{\"kind\":\"sms\",\"time\":123,\"body\":{\"text\":\"नमस्कार, Krishna\"}}", Crypto.open(publicKey, device, event, blob));
    }
}
