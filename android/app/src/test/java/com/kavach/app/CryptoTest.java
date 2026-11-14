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
}
