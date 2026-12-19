package com.eid.nostos;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Runs the full backup -> wipe -> restore -> verify cycle on the device, using the
 * exact same Engine scripts the app uses for real. ASCII-only output so it can be
 * read straight from a shell: /sdcard/Khazana/selftest-result.txt
 */
public class SelfTestActivity extends BaseActivity {

    private final StringBuilder log = new StringBuilder();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView view;
    private boolean mountMaster = true;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sc = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(28, 48, 28, 28);
        view = new TextView(this);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        view.setTextIsSelectable(true);
        view.setText("starting...");
        box.addView(view);
        sc.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sc);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    runTest();
                } catch (Throwable t) {
                    line("error=" + t.getClass().getSimpleName() + ":" + t.getMessage());
                    finish("RESULT=FAIL", "exception");
                }
            }
        }).start();
    }

    private void line(final String s) {
        log.append(s).append('\n');
        ui.post(new Runnable() {
            @Override
            public void run() {
                view.setText(log.toString());
            }
        });
    }

    private void finish(String verdict, String why) {
        line("note=" + why);
        line(verdict);
        String out = log.toString();
        RootShell.exec(Engine.writeFileScript(Engine.STORE_DIR + "/selftest-result.txt", out), mountMaster);
        RootShell.exec(Engine.appendLogScript(System.currentTimeMillis() + "|selftest|selftest|"
                + ("RESULT=PASS".equals(verdict) ? "ok" : "fail") + "|0|" + verdict), mountMaster);
    }

    private void runTest() {
        Map<String, String> p = RootShell.probe();
        boolean root = "0".equals(p.get("UID"));
        mountMaster = "1".equals(p.get("MOUNTMASTER"));
        line("khazana selftest");
        line("time=" + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
        line("root=" + (root ? 1 : 0) + " mountmaster=" + (mountMaster ? 1 : 0)
                + " sdk=" + nvl(p.get("SDK")) + " release=" + nvl(p.get("REL")));
        if (!root) {
            finish("RESULT=FAIL", "no_root");
            return;
        }

        // ---- pick an expendable package with a data dir (prefer one with a launcher)
        StringBuilder pick = new StringBuilder();
        pick.append("for c in com.android.traceur com.android.shell; do\n");
        pick.append("  d=\"").append(Engine.DATA_DIR).append("/$c\"\n");
        pick.append("  if [ -d \"$d\" ]; then\n");
        pick.append("    L=$(cmd package resolve-activity --brief \"$c\" 2>/dev/null | tail -1)\n");
        pick.append("    echo \"CAND=$c|$L\"\n");
        pick.append("  fi\n");
        pick.append("done\n");
        RootShell.Out po = RootShell.exec(pick.toString(), mountMaster);
        String target = null;
        String launchComp = null;
        String firstWithData = null;
        for (String raw : po.out.split("\n")) {
            String s = raw.trim();
            if (!s.startsWith("CAND=")) continue;
            String body = s.substring(5);
            int bar = body.indexOf('|');
            String pkg = bar < 0 ? body : body.substring(0, bar);
            String comp = bar < 0 ? "" : body.substring(bar + 1).trim();
            if (firstWithData == null) firstWithData = pkg;
            if (comp.contains("/") && target == null) {
                target = pkg;
                launchComp = comp;
            }
        }
        if (target == null) target = firstWithData;
        if (target == null) {
            line("no allowed target with a data dir (com.android.traceur, com.android.shell)");
            finish("RESULT=SKIP", "no_allowed_target");
            return;
        }
        line("pkg=" + target);
        line("launchcomp=" + nvl(launchComp));

        // ---- marker + backup with the real backup script
        String token = "kh" + System.currentTimeMillis();
        String marker = Engine.DATA_DIR + "/" + target + "/files/kh_selftest.txt";
        RootShell.exec(Engine.writeFileScript(marker, token), mountMaster);
        String ts = "selftest-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        RootShell.Out bo = RootShell.exec(Engine.backupScript(target, ts), mountMaster);
        Map<String, String> kv = Engine.parseKeyValues(bo.out);
        line("backup_exit=" + bo.code + " DONE=" + nvl(kv.get("DONE")) + " DATA=" + nvl(kv.get("DATA"))
                + " NAPKS=" + nvl(kv.get("NAPKS")) + " SIZEKB=" + nvl(kv.get("SIZEKB"))
                + " MODE=" + nvl(kv.get("MODE")) + " CTX=" + nvl(kv.get("CTX"))
                + " FILES=" + nvl(kv.get("FILES")));
        if (!"1".equals(kv.get("DONE"))) {
            List<String> f = Engine.failures(bo.out);
            line("backup_failures=" + f);
            finish("RESULT=FAIL", "backup_failed");
            return;
        }
        String dest = Engine.backupDest(target, ts);
        String meta = "pkg=" + target + "\nlabel=" + target + "\nversionname=\nversioncode=0\n"
                + "uidgid=" + nvl(kv.get("UIDGID")) + "\nmode=" + nvl(kv.get("MODE"))
                + "\nctx=" + nvl(kv.get("CTX")) + "\nsizekb=" + nvl(kv.get("SIZEKB"))
                + "\nperms=" + nvl(kv.get("PERMS")) + "\nnapks=" + nvl(kv.get("NAPKS"))
                + "\nuserde=" + nvl(kv.get("USERDE")) + "\nts=" + ts + "\n";
        RootShell.exec(Engine.writeFileScript(dest + "/meta.txt", meta), mountMaster);

        // ---- wipe the data dirs, then restore with the real restore script
        RootShell.exec("rm -rf \"" + Engine.DATA_DIR + "/" + target + "\" \"" + Engine.DATA_DE_DIR + "/" + target + "\"\n", mountMaster);
        String gone = RootShell.exec("if [ -d \"" + Engine.DATA_DIR + "/" + target + "\" ]; then echo STILL=1; else echo STILL=0; fi\n", mountMaster).out.trim();
        line("wiped=" + gone);

        Map<String, String> rm = new HashMap<>();
        rm.put("uidgid", nvl(kv.get("UIDGID")));
        rm.put("mode", nvl(kv.get("MODE")));
        rm.put("ctx", nvl(kv.get("CTX")));
        rm.put("perms", nvl(kv.get("PERMS")));
        RootShell.Out ro = RootShell.exec(Engine.restoreScript(target, ts, rm), mountMaster);
        Map<String, String> rk = Engine.parseKeyValues(ro.out);
        line("restore_exit=" + ro.code + " DONE=" + nvl(rk.get("DONE"))
                + " INSTALLED=" + nvl(rk.get("INSTALLED")) + " OWNER=" + nvl(rk.get("OWNER"))
                + " CTXUSE=" + nvl(rk.get("CTXUSE")) + " WRITETEST=" + nvl(rk.get("WRITETEST"))
                + " WRITETEST_MODE=" + nvl(rk.get("WRITETEST_MODE")));
        List<String> rw = Engine.failures(ro.out);
        if (!rw.isEmpty()) line("restore_failures=" + rw);
        line("restore_verify dir_owner=" + nvl(rk.get("VERIFY_OWNER")) + " dir_mode=" + nvl(rk.get("VERIFY_MODE"))
                + " dir_ctx=" + nvl(rk.get("VERIFY_CTX")) + " files=" + nvl(rk.get("VERIFY_FILES")));
        line("restore_verify file=" + nvl(rk.get("VERIFY_FILE")) + " file_owner=" + nvl(rk.get("VERIFY_FILE_OWNER")));

        boolean restored = "1".equals(rk.get("DONE")) && ro.code == 0;
        String back = RootShell.exec(Engine.readFileScript(marker), mountMaster).out.trim();
        boolean markerOk = back.equals(token);
        line("marker=" + (markerOk ? "ok" : "missing"));

        // ---- strict write test as the app uid
        String dir = Engine.DATA_DIR + "/" + target;
        String uid = "";
        String ow = rk.get("VERIFY_OWNER");
        if (ow != null && ow.contains(":")) uid = ow.substring(0, ow.indexOf(':'));
        String wt = "unavailable";
        if (!uid.isEmpty()) {
            String su = "";
            if (uid.equals(RootShell.exec("su -u " + uid + " -c 'id -u' 2>/dev/null\n", mountMaster).out.trim())) {
                su = "su -u " + uid + " -c";
            } else if (uid.equals(RootShell.exec("su " + uid + " -c 'id -u' 2>/dev/null\n", mountMaster).out.trim())) {
                su = "su " + uid + " -c";
            }
            if (!su.isEmpty()) {
                String out = RootShell.exec(su + " 'touch " + dir + "/.kh_wt && rm -f " + dir + "/.kh_wt' 2>&1\n", mountMaster).out.trim();
                wt = out.isEmpty() ? "ok" : "fail:" + out;
            }
        }
        line("writetest=" + wt);

        // ---- launch test
        String launch = "skipped";
        String pid = "";
        String crash = "";
        if (launchComp != null) {
            RootShell.exec("am force-stop " + target + " >/dev/null 2>&1\n", mountMaster);
            String st = RootShell.exec("am start -W -n " + launchComp + " 2>&1 | tail -3\n", mountMaster).out.trim();
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ignored) {
            }
            pid = RootShell.exec("pidof " + target + " 2>/dev/null\n", mountMaster).out.trim();
            crash = RootShell.exec("logcat -b crash -d -t 60 2>/dev/null | grep -c " + Engine.q(target) + "\n", mountMaster).out.trim();
            launch = (st.toLowerCase().contains("error") ? "start_error" : "started");
            line("launch_start=" + st.replace('\n', ' '));
        }
        line("pid=" + pid + " crash_lines=" + crash);

        // ---- cleanup: only our marker; the test backup stays for inspection
        RootShell.exec("rm -f \"" + marker + "\"\n", mountMaster);
        line("backup_dir=" + dest);
        line("launch_note=informational_only");

        boolean ok = restored && markerOk && "ok".equals(wt);
        finish(ok ? "RESULT=PASS" : "RESULT=FAIL", ok ? "core_checks_passed" : "core_check_failed");
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }
}
