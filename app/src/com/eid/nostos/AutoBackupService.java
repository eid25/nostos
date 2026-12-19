package com.eid.nostos;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Manual run from a screen (the scheduled run uses BackupJobService). */
public class AutoBackupService extends Service {

    public static final String ACTION_NOW = "com.eid.nostos.NOW";
    public static final String EXTRA_PKG = "one_pkg";
    public static final String CH = "auto_backup";
    public static final int ID = 11;

    private volatile boolean running;

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        final String only = intent == null ? null : intent.getStringExtra(EXTRA_PKG);
        startForeground(ID, note(getString(R.string.preparing_backup), 0, 0));
        if (!running) {
            running = true;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        AutoBackupRunner.run(AutoBackupService.this, only, new AutoBackupRunner.Progress() {
                            @Override
                            public void step(String text, int done, int total) {
                                update(getString(R.string.backing_up_progress, done, total, text), done, total);
                            }
                        });
                    } catch (Throwable t) {
                        AutoBackupRunner.log("E=service:" + t.getClass().getSimpleName());
                    } finally {
                        running = false;
                        stopForeground(true);
                        stopSelf();
                    }
                }
            }, "khazana-auto").start();
        }
        return START_NOT_STICKY;
    }

    private Notification note(String text, int done, int total) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CH, getString(R.string.auto_backup), NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(c);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(getString(R.string.notif_backup_title))
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (total > 0) b.setProgress(total, done, false);
        return b.build();
    }

    private void update(String text, int done, int total) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(ID, note(text, done, total));
    }
}
