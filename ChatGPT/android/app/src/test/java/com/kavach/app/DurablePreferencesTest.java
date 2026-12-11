package com.kavach.app;

import static org.junit.Assert.*;
import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class DurablePreferencesTest {
    private SharedPreferences store(String name, boolean saved, List<String> operations) {
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "clear": operations.add(name + ":clear"); return proxy;
                        case "commit": operations.add(name + ":commit"); return saved;
                        case "apply": throw new AssertionError("Durable operations must not use apply");
                        default: throw new AssertionError("Unexpected editor method: " + method.getName());
                    }
                });
        return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, args) -> {
                    if (method.getName().equals("edit")) return editor;
                    throw new AssertionError("Unexpected preferences method: " + method.getName());
                });
    }

    @Test public void failedWriteCannotReportSuccess() {
        List<String> operations = new ArrayList<>();
        try {
            DurablePreferences.commit(store("cursor", false, operations).edit(), "cursor not saved");
            fail("Failed disk write was acknowledged");
        } catch (IllegalStateException expected) {
            assertEquals("cursor not saved", expected.getMessage());
        }
        assertEquals(List.of("cursor:commit"), operations);
    }

    @Test public void forgetAcknowledgesBothClearsBeforeReturning() {
        List<String> operations = new ArrayList<>();
        DurablePreferences.clearAll(store("vault", true, operations), store("settings", true, operations));
        assertEquals(List.of("vault:clear", "vault:commit", "settings:clear", "settings:commit"), operations);
    }

    @Test public void failedFirstClearStopsForget() {
        List<String> operations = new ArrayList<>();
        try {
            DurablePreferences.clearAll(store("vault", false, operations), store("settings", true, operations));
            fail("Forget succeeded despite failed credential removal");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("disconnect was not completed"));
        }
        assertEquals(List.of("vault:clear", "vault:commit"), operations);
    }

    @Test public void failedSettingsClearDoesNotAcknowledgeForget() {
        List<String> operations = new ArrayList<>();
        try {
            DurablePreferences.clearAll(store("vault", true, operations), store("settings", false, operations));
            fail("Forget succeeded despite failed settings removal");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("disconnect was not completed"));
        }
        assertEquals(List.of("vault:clear", "vault:commit", "settings:clear", "settings:commit"), operations);
    }
}
