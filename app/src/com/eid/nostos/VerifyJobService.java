package com.eid.nostos;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Context;
import android.os.Build;

/** Quiet weekly pass over the newest backups, checking every checksum. */
public class VerifyJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0, bad = 0;
                try {
                    RootShell.Out o = RootShell.exec(Engine.verifyAllScript(20), true);
                    for (String line : o.out.split("\n")) {
                        String t = line.trim();
                        if (t.startsWith("OK=")) ok++;
                        else if (t.startsWith("BAD=")) bad++;
                    }
                    AutoBackupRunner.log("verify ok=" + ok + " bad=" + bad);
                } catch (Throwable t) {
                    AutoBackupRunner.log("E=verify:" + t.getClass().getSimpleName());
                }
                if (bad > 0) notifyResult(ok, bad);
                jobFinished(params, false);
            }
        }, "nostos-verify").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    private void notifyResult(int ok, int bad) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel("verify", getString(R.string.verify_channel),
                    NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(c);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "verify") : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(getString(R.string.verify_channel))
                .setContentText(getString(R.string.verify_done, ok, bad))
                .setAutoCancel(true);
        nm.notify(21, b.build());
    }
}
