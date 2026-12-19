package com.eid.nostos;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;
import android.os.Build;

/**
 * The scheduled run. JobScheduler is used instead of a plain alarm because the
 * job is allowed to start work in the background and survives a reboot.
 */
public class BackupJobService extends JobService {

    public static final String CH = "auto_backup";
    public static final int ID = 11;

    private volatile boolean stopped;

    @Override
    public boolean onStartJob(final JobParameters params) {
        stopped = false;
        new Thread(new Runnable() {
            @Override
            public void run() {
                AutoBackupRunner.Result r = null;
                try {
                    r = AutoBackupRunner.run(BackupJobService.this, null, null);
                } catch (Throwable t) {
                    AutoBackupRunner.log("E=job:" + t.getClass().getSimpleName());
                }
                if (r != null) notifyDone(r.ok, r.fail);
                Scheduler.apply(BackupJobService.this);
                jobFinished(params, false);
            }
        }, "khazana-job").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        stopped = true;
        return true;
    }

    private void notifyDone(int ok, int fail) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CH, getString(R.string.auto_backup), NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(c);
        }
        String text = fail == 0 ? getString(R.string.backup_done, ok)
                : getString(R.string.backup_done_fail, ok, fail);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(getString(R.string.notif_auto_title))
                .setContentText(text)
                .setAutoCancel(true);
        nm.notify(ID, b.build());
    }
}
