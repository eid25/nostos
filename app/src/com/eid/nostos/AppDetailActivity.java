package com.eid.nostos;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One app: its state, its automatic setting, and every backup it has. */
public class AppDetailActivity extends BaseActivity {

    public static final String EXTRA_PKG = "pkg";

    private String pkg;
    private Prefs p;
    private LinearLayout box;
    private TextView stateView, warnBox;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final List<String> backups = new ArrayList<>();
    private final java.util.Set<String> pinned = new java.util.HashSet<>();
    private final java.util.Set<String> pre = new java.util.HashSet<>();
    private final java.util.Set<String> rst = new java.util.HashSet<>();
    private final java.util.Set<String> corrupt = new java.util.HashSet<>();

    /** Data behind these apps is tied to Keystore keys, so a restore may not be enough. */
    private static final String[] KEYSTORE_HINTS = {
            "bank", "wallet", "pay", "whatsapp", "telegram", "signal", "messenger", "viber",
            "instapay", "fawry", "vodafone", "etisalat", "orange", "we", "binance", "auth"
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pkg = getIntent().getStringExtra(EXTRA_PKG);
        p = Prefs.get(this);
        Engine.STORE_DIR = p.folder();
        setContentView(R.layout.activity_detail);
        box = (LinearLayout) findViewById(R.id.backupsBox);
        stateView = (TextView) findViewById(R.id.state);
        warnBox = (TextView) findViewById(R.id.warnBox);

        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });

        String label = AppUtil.labelOf(this, pkg);
        ((TextView) findViewById(R.id.title)).setText(label);
        ((TextView) findViewById(R.id.name)).setText(label);
        ((TextView) findViewById(R.id.avatar)).setText(AppUtil.letter(label));
        ((TextView) findViewById(R.id.pkg)).setText(pkg);

        Switch sw = (Switch) findViewById(R.id.swAuto);
        sw.setChecked(p.shouldAutoBackup(pkg));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                p.autoOn(pkg, on);
                p.setException(pkg, !on);
                fillAuto();
                fillState();
            }
        });

        findViewById(R.id.btnBackupNow).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent s = new Intent(AppDetailActivity.this, AutoBackupService.class);
                s.setAction(AutoBackupService.ACTION_NOW);
                s.putExtra(AutoBackupService.EXTRA_PKG, pkg);
                startForegroundService(s);
            }
        });

        if (usesKeystore(pkg)) {
            warnBox.setVisibility(View.VISIBLE);
            warnBox.setText(getString(R.string.keystore_warning));
        }
        findViewById(R.id.btnSafety).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { putItBack(); }
        });
        fillAuto();
        load();
    }

    /** Puts back the newest safety copy taken before an earlier restore. */
    private void putItBack() {
        String newest = null;
        for (String t : rst) if (newest == null || t.compareTo(newest) > 0) newest = t;
        if (newest == null) {
            Toast.makeText(this, R.string.no_safety_copy, Toast.LENGTH_SHORT).show();
            return;
        }
        final String ts = newest;
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.restore_previous)
                .setMessage(R.string.restore_previous_confirm)
                .setPositiveButton(R.string.restore, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        Intent m = new Intent(AppDetailActivity.this, MainActivity.class);
                        m.putExtra("restore_pkg", pkg);
                        m.putExtra("restore_ts", ts);
                        startActivity(m);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void updateSafetyButton() {
        View b = findViewById(R.id.btnSafety);
        if (b != null) b.setVisibility(rst.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private static boolean usesKeystore(String pkg) {
        String p = pkg.toLowerCase(java.util.Locale.US);
        for (String h : KEYSTORE_HINTS) if (p.contains(h)) return true;
        return false;
    }

    private void fillAuto() {
        ((TextView) findViewById(R.id.autoTitle)).setText(
                p.shouldAutoBackup(pkg) ? getString(R.string.auto_on_for_app) : getString(R.string.auto_off_for_app));
        String when;
        if (Prefs.OFF.equals(p.mode())) when = getString(R.string.schedule_stopped);
        else if (Prefs.DAILY.equals(p.mode())) when = getString(R.string.every_day_dot) + AppUtil.clock(this, p.hour(), p.minute());
        else when = getString(R.string.every_week_dot) + AppUtil.clock(this, p.hour(), p.minute());
        ((TextView) findViewById(R.id.autoSub)).setText(when);
    }

    private void fillState() {
        if (p.isException(pkg)) {
            stateView.setText(getString(R.string.state_excluded));
            stateView.setTextColor(getColor(R.color.muted));
        } else if (backups.isEmpty()) {
            stateView.setText(getString(R.string.state_unprotected));
            stateView.setTextColor(getColor(R.color.muted));
        } else {
            long age = ageOf(backups.get(0));
            long limit = Prefs.DAILY.equals(p.mode()) ? 2L * 86400000L
                    : Prefs.WEEKLY.equals(p.mode()) ? 14L * 86400000L : 7L * 86400000L;
            if (age > limit) {
                stateView.setText(getString(R.string.state_old));
                stateView.setTextColor(getColor(R.color.warn));
            } else {
                stateView.setText(getString(R.string.state_protected));
                stateView.setTextColor(getColor(R.color.accent));
            }
        }
    }

    private long ageOf(String ts) {
        try {
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US);
            return System.currentTimeMillis() - in.parse(ts).getTime();
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    private void load() {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                RootShell.Out o = RootShell.exec(Engine.listBackupsScript(), true);
                final List<String> found = new ArrayList<>();
                for (String line : o.out.split("\n")) {
                    String t = line.trim();
                    if (!t.startsWith(pkg + "/")) continue;
                    String ts = t.substring(pkg.length() + 1);
                    if (ts.contains("/")) continue;
                    found.add(ts);
                }
                Collections.sort(found, Collections.<String>reverseOrder());
                final java.util.Set<String> pins = new java.util.HashSet<>();
                final java.util.Set<String> pres = new java.util.HashSet<>();
                final java.util.Set<String> rsts = new java.util.HashSet<>();
                final java.util.Set<String> crpts = new java.util.HashSet<>();
                RootShell.Out mk = RootShell.exec(Engine.markersScript(pkg), true);
                for (String line : mk.out.split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("PIN=")) pins.add(t.substring(4));
                    else if (t.startsWith("PRE=")) pres.add(t.substring(4));
                    else if (t.startsWith("RST=")) rsts.add(t.substring(4));
                    else if (t.startsWith("CRPT=")) crpts.add(t.substring(4));
                }
                final String newestMeta = found.isEmpty() ? null
                        : RootShell.exec(Engine.readFileScript(Engine.backupDest(pkg, found.get(0)) + "/meta.txt"), true).out;
                final Map<String, String> newest = newestMeta == null ? null : Engine.parseMeta(newestMeta);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        backups.clear();
                        backups.addAll(found);
                        pinned.clear();
                        pinned.addAll(pins);
                        pre.clear();
                        pre.addAll(pres);
                        rst.clear();
                        rst.addAll(rsts);
                        corrupt.clear();
                        corrupt.addAll(crpts);
                        updateSafetyButton();
                        if (newest != null) {
                            String size = newest.get("sizekb");
                            ((TextView) findViewById(R.id.statSize)).setText(
                                    size == null || size.isEmpty() ? "—" : sizeText(Long.parseLong(size.trim())));
                        } else {
                            ((TextView) findViewById(R.id.statSize)).setText("—");
                        }
                        ((TextView) findViewById(R.id.statLast)).setText(
                                found.isEmpty() ? "—" : AppUtil.prettyTs(AppDetailActivity.this, found.get(0)));
                        String vn = "";
                        try {
                            vn = getPackageManager().getPackageInfo(pkg, 0).versionName;
                        } catch (Exception ignored) {
                        }
                        ((TextView) findViewById(R.id.statVer)).setText(vn == null || vn.isEmpty() ? "—" : vn);
                        fillState();
                        fillRows();
                    }
                });
            }
        });
    }

    private String sizeText(long kb) {
        if (kb < 1024) return kb + getString(R.string.unit_kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return Math.round(mb) + getString(R.string.unit_mb);
        return String.format(java.util.Locale.US, "%.1f", mb / 1024.0) + getString(R.string.unit_gb);
    }

    private void fillRows() {
        box.removeAllViews();
        if (backups.isEmpty()) {
            TextView t = new TextView(this);
            t.setText(getString(R.string.no_backups_yet));
            t.setTextColor(getColor(R.color.muted));
            t.setTextSize(14);
            t.setPadding(40, 44, 40, 44);
            t.setGravity(Gravity.CENTER);
            box.addView(t);
            return;
        }
        for (int i = 0; i < backups.size(); i++) {
            final String ts = backups.get(i);
            if (i > 0) {
                View div = new View(this);
                div.setBackgroundColor(getColor(R.color.stroke));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1);
                lp.setMarginStart(52);
                lp.setMarginEnd(52);
                box.addView(div, lp);
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(52, 40, 52, 40);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

            TextView restore = new TextView(this);
            restore.setText(getString(R.string.restore));
            restore.setTextColor(getColor(R.color.text));
            restore.setTextSize(14);
            restore.setBackgroundResource(R.drawable.bg_pill_on);
            restore.setPadding(40, 22, 40, 22);
            boolean bad = corrupt.contains(ts);
            if (bad) {
                restore.setTextColor(getColor(R.color.danger));
                restore.setAlpha(0.5f);
                restore.setEnabled(false);
            }
            restore.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent m = new Intent(AppDetailActivity.this, MainActivity.class);
                    m.putExtra("restore_pkg", pkg);
                    m.putExtra("restore_ts", ts);
                    startActivity(m);
                }
            });
            row.addView(restore);

            TextView files = new TextView(this);
            files.setText(getString(R.string.files));
            files.setTextColor(getColor(R.color.muted));
            files.setTextSize(13);
            files.setPadding(34, 22, 34, 22);
            files.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent f = new Intent(AppDetailActivity.this, BackupFilesActivity.class);
                    f.putExtra(BackupFilesActivity.EXTRA_PKG, pkg);
                    f.putExtra(BackupFilesActivity.EXTRA_TS, ts);
                    startActivity(f);
                }
            });
            row.addView(files);

            TextView pin = new TextView(this);
            boolean isPinned = pinned.contains(ts);
            pin.setText(isPinned ? getString(R.string.pinned) : getString(R.string.pin));
            pin.setTextColor(getColor(isPinned ? R.color.accent : R.color.muted));
            pin.setTextSize(13);
            pin.setPadding(34, 22, 34, 22);
            pin.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    togglePin(ts, (TextView) v);
                }
            });
            row.addView(pin);

            if (corrupt.contains(ts)) {
                TextView badTag = new TextView(this);
                badTag.setText(getString(R.string.corrupt_tag));
                badTag.setTextColor(getColor(R.color.danger));
                badTag.setTextSize(12);
                badTag.setBackgroundResource(R.drawable.bg_danger);
                badTag.setPadding(26, 16, 26, 16);
                row.addView(badTag);
            }
            if (pre.contains(ts)) {
                TextView tag = new TextView(this);
                tag.setText(getString(R.string.before_update));
                tag.setTextColor(getColor(R.color.warn));
                tag.setTextSize(12);
                tag.setBackgroundResource(R.drawable.bg_warn);
                tag.setPadding(26, 16, 26, 16);
                row.addView(tag);
            }

            TextView info = new TextView(this);
            info.setText(AppUtil.prettyTs(this, ts));
            info.setTextColor(getColor(R.color.text));
            info.setTextSize(16);
            info.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            info.setGravity(Gravity.END);
            row.addView(info, ilp);

            box.addView(row);
        }
    }

    private void togglePin(final String ts, final TextView btn) {
        final boolean on = !pinned.contains(ts);
        bg.execute(new Runnable() {
            @Override
            public void run() {
                RootShell.exec(Engine.markerScript(pkg, ts, "PINNED", on), true);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (on) pinned.add(ts); else pinned.remove(ts);
                        btn.setText(on ? getString(R.string.pinned) : getString(R.string.pin));
                        btn.setTextColor(getColor(on ? R.color.accent : R.color.muted));
                    }
                });
            }
        });
    }
}
