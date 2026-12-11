package com.kavach.app;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Compile-time UI counterpart only. Never declared or started by the receiver. */
public final class SharingService extends Service {
    public static final boolean running = false;
    @Override public IBinder onBind(Intent intent) { return null; }
}
