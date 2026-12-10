package com.kavach.app;

import android.content.SharedPreferences;

/** Acknowledged writes for encrypted data, provider cursors and explicit disconnect. */
public final class DurablePreferences {
    private DurablePreferences() {}

    // Acknowledgement is required before reporting a queued event or Forget as saved:
    // apply() cannot report failure, so it cannot acknowledge a queued event or Forget.
    public static void commit(SharedPreferences.Editor editor, String failureMessage) {
        if (!editor.commit()) throw new IllegalStateException(failureMessage);
    }

    public static void clearAll(SharedPreferences... stores) {
        for (SharedPreferences store : stores) {
            commit(store.edit().clear(), "Unable to clear local data; disconnect was not completed");
        }
    }
}
