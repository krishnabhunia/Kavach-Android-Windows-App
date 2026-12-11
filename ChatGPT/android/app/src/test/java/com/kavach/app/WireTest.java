package com.kavach.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class WireTest {
    @Test public void semanticVersionsAreNumericAndStableWins() {
        assertTrue(Wire.compareVersions("1.10.0", "1.9.9") > 0);
        assertTrue(Wire.compareVersions("1.0.0", "1.0.0-beta.99.1") > 0);
        assertTrue(Wire.compareVersions("1.0.0-beta.10.1", "1.0.0-beta.2.9") > 0);
        assertEquals(0, Wire.compareVersions("v1.2.3", "1.2.3"));
    }
    @Test public void allowsOnlyHttpsOrigins() throws Exception {
        assertEquals("https://example.com", Wire.origin("https://example.com/"));
        for (String value : new String[]{"http://example.com", "https://user:password@example.com", "https://example.com/path", "https://example.com?token=x", "https://example.com/#secret"}) {
            try { Wire.origin(value); fail("Unsafe origin accepted: " + value); }
            catch (IllegalArgumentException expected) { }
        }
    }
}
