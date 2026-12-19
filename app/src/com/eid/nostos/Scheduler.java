package com.eid.nostos;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;

import java.util.Calendar;

/**
 * Keeps the single automatic-backup job in step with the settings.
 * A persisted JobScheduler job runs in the background without the app being open
 * and comes back after a reboot.
 */
public final class Scheduler {

    public static final int JOB = 4711;
    public static final int VERIFY_JOB = 4712;

    private Scheduler() {
    }

    /** Next fire time in millis, or 0 when the schedule is off. */
    public static long nextAt(Prefs p, long from) {
        String mode = p.mode();
        if (Prefs.OFF.equals(mode)) return 0;
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(from);
        c.set(Calendar.HOUR_OF_DAY, p.hour());
        c.set(Calendar.MINUTE, p.minute());
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= from) c.add(Calendar.DAY_OF_YEAR, 1);
        if (Prefs.DAILY.equals(mode)) return c.getTimeInMillis();
        int mask = p.days();
        for (int i = 0; i < 8; i++) {
            int calDay = c.get(Calendar.DAY_OF_WEEK) - 1; // 1 = Sunday in Calendar
            if ((mask & (1 << calDay)) != 0) return c.getTimeInMillis();
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        return 0;
    }

    public static void apply(Context ctx) {
        Prefs p = Prefs.get(ctx);
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        js.cancel(JOB);
        long at = nextAt(p, System.currentTimeMillis());
        if (at == 0) return;
        long delay = Math.max(1000L, at - System.currentTimeMillis());
        JobInfo.Builder b = new JobInfo.Builder(JOB, new ComponentName(ctx, BackupJobService.class))
                .setMinimumLatency(delay)
                .setOverrideDeadline(delay + 15L * 60L * 1000L)
                .setPersisted(true)
                .setRequiresCharging(false);
        try {
            js.schedule(b.build());
        } catch (Throwable ignored) {
        }
    }

    /** One quiet check a week of the newest backups. */
    public static void scheduleVerify(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (js.getPendingJob(VERIFY_JOB) != null) return;
        JobInfo.Builder b = new JobInfo.Builder(VERIFY_JOB, new ComponentName(ctx, VerifyJobService.class))
                .setPeriodic(7L * 24L * 60L * 60L * 1000L)
                .setPersisted(true)
                .setRequiresCharging(true);
        try {
            js.schedule(b.build());
        } catch (Throwable ignored) {
        }
    }

    public static void cancel(Context ctx) {
        JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js != null) js.cancel(JOB);
    }
}
