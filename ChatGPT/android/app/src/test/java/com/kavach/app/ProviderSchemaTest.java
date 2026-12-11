package com.kavach.app;

import static org.junit.Assert.*;
import org.junit.Test;

public class ProviderSchemaTest {
    @Test public void projectionsMatchAndroidProviderColumns() {
        assertArrayEquals(new String[]{"_id", "date", "number", "name", "type", "duration"}, ProviderSchema.callColumns());
        assertArrayEquals(new String[]{"_id", "date", "address", "body", "type"}, ProviderSchema.smsColumns());
    }
}
