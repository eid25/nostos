package com.eid.nostos;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.List;

/**
 * When an app is removed we cannot back it up first (Android gives no warning).
 * What we can do is notice and offer the newest backup we already have.
 */
public class PackageWatcher extends BroadcastReceiver {

    public static final String CH = "restore_offer";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_PACKAGE_REMOVED.equals(action)) return;
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
        String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
        if (pkg == null || pkg.isEmpty() || pkg.equals(ctx.getPackageName())) return;
        if (pkg.startsWith("com.android.")) return;

        final PendingResult pr = goAsync();
        final Context app = ctx.getApplicationContext();
        final String target = pkg;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    RootShell.Out o = RootShell.exec(Engine.listBackupsScript(), true);
                    String newest = null;
                    for (String line : o.out.split("\n")) {
                        String t = line.trim();
                        if (!t.startsWith(target + "/")) continue;
                        String ts = t.substring(target.length() + 1);
                        if (ts.contains("/")) continue;
                        if (newest == null || ts.compareTo(newest) > 0) newest = ts;
                    }
                    if (newest != null) offer(app, target, newest);
                } finally {
                    pr.finish();
                }
            }
        }, "khazana-pkgwatch").start();
    }

    private static void offer(Context ctx, String pkg, String ts) {
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel(CH, ctx.getString(R.string.restore_channel), NotificationManager.IMPORTANCE_DEFAULT);
            c.setDescription(ctx.getString(R.string.restore_channel_desc));
            nm.createNotificationChannel(c);
        }
        String label = labelOf(ctx, pkg);
        String when = pretty(ctx, ts);
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        open.putExtra("offer_pkg", pkg);
        open.putExtra("offer_ts", ts);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(ctx, pkg.hashCode(), open, flags);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CH)
                : new Notification.Builder(ctx);
        b.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(label + ctx.getString(R.string.was_removed))
                .setContentText(ctx.getString(R.string.you_have_backup) + when + ctx.getString(R.string.want_restore))
                .setStyle(new Notification.BigTextStyle().bigText(
                        label + ctx.getString(R.string.was_removed_full) + when + ctx.getString(R.string.tap_to_restore)))
                .setAutoCancel(true)
                .setContentIntent(pi);
        nm.notify(pkg.hashCode() & 0xffff, b.build());
    }

    static String labelOf(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    static String pretty(Context ctx, String ts) {
        try {
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US);
            java.util.Date d = in.parse(ts);
            java.text.SimpleDateFormat out = new java.text.SimpleDateFormat("d MMMM", LocaleHelper.locale(ctx));
            return out.format(d);
        } catch (Exception e) {
            return ts;
        }
    }
}
