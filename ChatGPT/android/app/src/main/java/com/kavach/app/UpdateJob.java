package com.kavach.app;

import android.Manifest;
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
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.concurrent.TimeUnit;

/** Daily metadata only; this job never starts data collection. */
public class UpdateJob extends JobService {
    private volatile boolean stopped;
    public static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!Wire.prefs(context).getBoolean("daily_updates", true)) { scheduler.cancel(45); return; }
        if (scheduler.getPendingJob(45) == null)
            scheduler.schedule(new JobInfo.Builder(45, new ComponentName(context, UpdateJob.class))
                    .setPeriodic(TimeUnit.DAYS.toMillis(1)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true).build());
    }
    @Override public boolean onStartJob(JobParameters parameters) {
        stopped = false;
        new Thread(() -> {
            try {
                Wire.checkUpdate(this);
                if (stopped) return;
                String version = Wire.prefs(this).getString("update_version", "");
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (!version.isEmpty() && manager.areNotificationsEnabled()
                        && (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)) {
                    manager.createNotificationChannel(new NotificationChannel("updates", "App updates", NotificationManager.IMPORTANCE_DEFAULT));
                    PendingIntent open = PendingIntent.getActivity(this, 45, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                    manager.notify(45, new Notification.Builder(this, "updates").setSmallIcon(R.drawable.ic_shield)
                            .setContentTitle("Kavach update " + version).setContentText("Open Settings to review and install.")
                            .setContentIntent(open).setAutoCancel(true).build());
                }
            } catch (Exception ignored) { /* Manual checker reports offline/private-release errors. */ }
            finally { if (!stopped) jobFinished(parameters, false); }
        }, "kavach-update-check").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters parameters) { stopped = true; return true; }
}
