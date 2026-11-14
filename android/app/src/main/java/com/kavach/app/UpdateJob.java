package com.kavach.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import java.util.concurrent.TimeUnit;

/** Daily update metadata only; this job never starts data collection. */
public class UpdateJob extends JobService {
    public static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!Wire.prefs(context).getBoolean("daily_updates", true)) { scheduler.cancel(45); return; }
        scheduler.schedule(new JobInfo.Builder(45, new ComponentName(context, UpdateJob.class))
                .setPeriodic(TimeUnit.DAYS.toMillis(1)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true).build());
    }
    @Override public boolean onStartJob(JobParameters parameters) {
        new Thread(() -> {
            try {
                Wire.checkUpdate(this);
                String version = Wire.prefs(this).getString("update_version", "");
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (!version.isEmpty() && manager.areNotificationsEnabled()) {
                    manager.createNotificationChannel(new NotificationChannel("updates", "App updates", NotificationManager.IMPORTANCE_DEFAULT));
                    PendingIntent open = PendingIntent.getActivity(this, 45, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                    manager.notify(45, new Notification.Builder(this, "updates").setSmallIcon(R.drawable.ic_shield)
                            .setContentTitle("Kavach update " + version).setContentText("Open Settings to review and install.")
                            .setContentIntent(open).setAutoCancel(true).build());
                }
            } catch (Exception ignored) { /* Offline/private-release failures are shown by the manual checker. */ }
            finally { jobFinished(parameters, false); }
        }, "kavach-update-check").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters parameters) { return true; }
}
