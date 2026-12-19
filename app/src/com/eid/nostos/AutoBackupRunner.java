package com.eid.nostos;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The automatic backup itself, with no UI of its own. */
public final class AutoBackupRunner {

    public interface Progress {
        void step(String text, int done, int total);
    }

    public static class Result {
        public int ok;
        public int fail;
    }

    private AutoBackupRunner() {
    }

    public static Result run(Context ctx, String only, Progress cb) {
        Prefs p = Prefs.get(ctx);
        List<String> targets = only == null ? targets(ctx, p) : Collections.singletonList(only);
        Result r = new Result();
        int done = 0;
        for (String pkg : targets) {
            done++;
            if (cb != null) cb.step(AppUtil.labelOf(ctx, pkg), done, targets.size());
            if (one(ctx, pkg, p)) r.ok++;
            else r.fail++;
        }
        p.lastRun(System.currentTimeMillis());
        p.lastCount(r.ok);
        log("auto done ok=" + r.ok + " fail=" + r.fail);
        return r;
    }

    public static List<String> targets(Context ctx, Prefs p) {
        PackageManager pm = ctx.getPackageManager();
        Set<String> exc = p.exceptions();
        List<String> out = new ArrayList<>();
        for (PackageInfo pi : pm.getInstalledPackages(0)) {
            String pkg = pi.packageName;
            if (pkg.equals(ctx.getPackageName())) continue;
            if ((pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if (exc.contains(pkg) || !p.autoOn(pkg)) continue;
            out.add(pkg);
        }
        Collections.sort(out);
        return out;
    }

    static boolean one(Context ctx, String pkg, Prefs p) {
        String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        int ver = versionCode(ctx, pkg);
        String newest = newestBackup(pkg);
        if (newest != null) markBeforeUpdate(pkg, newest, ver);

        RootShell.Out o = RootShell.exec(Engine.backupScript(pkg, ts), true);
        Map<String, String> kv = Engine.parseKeyValues(o.out);
        boolean ok = o.ok() && "1".equals(kv.get("DONE")) && kv.containsKey("DATA");
        if (!ok) {
            RootShell.exec(Engine.deleteScript(pkg, ts), true);
            log("auto fail " + pkg + " " + Engine.failures(o.out));
            return false;
        }
        Map<String, String> hv = Engine.parseKeyValues(
                RootShell.exec(Engine.hashScript(pkg, ts), true).out);
        RootShell.exec(Engine.writeFileScript(Engine.backupDest(pkg, ts) + "/meta.txt",
                meta(ctx, pkg, ts, kv, ver, hv)), true);
        RootShell.exec(Engine.pruneScript(pkg, p.keep()), true);
        return true;
    }

    static void markBeforeUpdate(String pkg, String ts, int currentVer) {
        String path = Engine.backupDest(pkg, ts) + "/meta.txt";
        Map<String, String> m = Engine.parseMeta(RootShell.exec(Engine.readFileScript(path), true).out);
        String was = m.get("vercode");
        if (was == null || was.isEmpty()) return;
        int old;
        try {
            old = Integer.parseInt(was.trim());
        } catch (NumberFormatException e) {
            return;
        }
        if (old != currentVer) {
            RootShell.exec(Engine.markerScript(pkg, ts, "PREUPDATE", true), true);
            log("preupdate " + pkg + " " + old + "->" + currentVer + " ts=" + ts);
        }
    }

    static String newestBackup(String pkg) {
        RootShell.Out o = RootShell.exec(Engine.listBackupsScript(), true);
        String newest = null;
        for (String line : o.out.split("\n")) {
            String t = line.trim();
            if (!t.startsWith(pkg + "/")) continue;
            String ts = t.substring(pkg.length() + 1);
            if (ts.contains("/")) continue;
            if (newest == null || ts.compareTo(newest) > 0) newest = ts;
        }
        return newest;
    }

    static int versionCode(Context ctx, String pkg) {
        try {
            return (int) ctx.getPackageManager().getPackageInfo(pkg, 0).getLongVersionCode();
        } catch (Exception e) {
            return 0;
        }
    }

    static String versionName(Context ctx, String pkg) {
        try {
            return ctx.getPackageManager().getPackageInfo(pkg, 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * A quick copy of the current data taken right before a restore writes over it.
     * The newest two are kept so "put it back" always has something to fall back on.
     */
    public static String snapshotBeforeRestore(Context ctx, String pkg) {
        Prefs p = Prefs.get(ctx);
        if (!one(ctx, pkg, p)) return null;
        String ts = newestBackup(pkg);
        if (ts != null) {
            RootShell.exec(Engine.markerScript(pkg, ts, "PRERESTORE", true), true);
            RootShell.exec(Engine.pruneTagScript(pkg, "PRERESTORE", 2), true);
            log("prerestore " + pkg + " " + ts);
        }
        return ts;
    }

    /** true when the backup failed its checksum at least once. */
    public static boolean isCorrupt(String pkg, String ts) {
        RootShell.Out o = RootShell.exec(
                "[ -f " + Engine.q(Engine.backupDest(pkg, ts) + "/CORRUPT") + " ] && echo YES || echo NO\n", true);
        return o.out.contains("YES");
    }

    static String meta(Context ctx, String pkg, String ts, Map<String, String> kv, int ver,
                       Map<String, String> hash) {
        StringBuilder b = new StringBuilder();
        b.append("pkg=").append(pkg).append('\n');
        b.append("label=").append(AppUtil.labelOf(ctx, pkg)).append('\n');
        b.append("uidgid=").append(nz(kv.get("UIDGID"))).append('\n');
        b.append("mode=").append(nz(kv.get("MODE"))).append('\n');
        b.append("ctx=").append(nz(kv.get("CTX"))).append('\n');
        b.append("sizekb=").append(nz(kv.get("SIZEKB"))).append('\n');
        b.append("perms=").append(nz(kv.get("PERMS"))).append('\n');
        b.append("napks=").append(nz(kv.get("NAPKS"))).append('\n');
        b.append("userde=").append(nz(kv.get("USERDE"))).append('\n');
        b.append("vercode=").append(ver).append('\n');
        b.append("vername=").append(nz(versionName(ctx, pkg))).append('\n');
        b.append("ts=").append(ts).append('\n');
        b.append("whitelist=").append(nz(kv.get("WHITELIST"))).append('\n');
        b.append("notif=").append(nz(kv.get("NOTIF"))).append('\n');
        b.append("acc_svc=").append(nz(kv.get("ACC_SVC"))).append('\n');
        b.append("appops=").append(nz(kv.get("APP_OPS"))).append('\n');
        b.append("sha_data=").append(nz(hash.get("SHA_DATA"))).append('\n');
        b.append("sha_userde=").append(nz(hash.get("SHA_USERDE"))).append('\n');
        b.append("auto=1").append('\n');
        return b.toString();
    }

    private static String nz(String s) { return s == null ? "" : s; }

    static void log(String line) {
        String d = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        RootShell.exec(Engine.appendLogScript(d + " | " + line), true);
    }
}
