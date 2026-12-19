package com.eid.nostos;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends BaseActivity {

    private static final int REQ_EXPORT = 1001;
    private static final int REQ_IMPORT = 1002;

    private ListView appList;
    private ListView logList;
    private TextView tabApps;
    private TextView tabLog;
    private TextView tabSystem;
    private TextView appCount;
    private TextView rootStatus;
    private TextView statusText;
    private TextView btnRefresh;
    private TextView btnImport;
    private View statusRow;
    private ProgressBar progress;
    private View btnBackup;
    private View btnRestore;

    private final List<AppItem> allApps = new ArrayList<>();
    private final List<AppItem> shownApps = new ArrayList<>();
    private final List<LogEntry> logEntries = new ArrayList<>();
    private final Map<String, Long> sizeKb = new HashMap<>();
    private final Map<String, String> lastBackup = new HashMap<>();
    private final Map<String, List<String>> backups = new HashMap<>();
    private final Map<String, String> metaLabels = new HashMap<>();
    private final Map<String, Long> metaSizes = new HashMap<>();
    private final Map<String, Long> backupKb = new HashMap<>();
    private volatile boolean sizesLoaded = false;
    private final Set<String> selected = new HashSet<>();

    private AppAdapter appAdapter;
    private LogAdapter logAdapter;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final ExecutorService bgRead = Executors.newFixedThreadPool(3);

    private boolean rootOk = false;
    private boolean mountMaster = true;
    private boolean showSystem = false;
    private boolean busy = false;
    private int appUid;
    private String pendingRestorePkg;
    private String pendingRestoreTs;
    private String exportPkg;
    private String exportTs;

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Settings first: the store folder has to be known before anything reads a backup.
        Engine.STORE_DIR = Prefs.get(this).folder();
        Scheduler.apply(this);
        Scheduler.scheduleVerify(this);
        askNotifications();
        Intent in = getIntent();
        if (in != null) {
            if (in.hasExtra("restore_pkg")) {
                pendingRestorePkg = in.getStringExtra("restore_pkg");
                pendingRestoreTs = in.getStringExtra("restore_ts");
            }
            if (in.hasExtra("offer_pkg")) {
                Intent det = new Intent(this, AppDetailActivity.class);
                det.putExtra(AppDetailActivity.EXTRA_PKG, in.getStringExtra("offer_pkg"));
                startActivity(det);
            }
        }
        setContentView(R.layout.activity_main);
        appUid = Process.myUid();

        appList = (ListView) findViewById(R.id.appList);
        logList = (ListView) findViewById(R.id.logList);
        tabApps = (TextView) findViewById(R.id.tabApps);
        tabLog = (TextView) findViewById(R.id.tabLog);
        tabSystem = (TextView) findViewById(R.id.tabSystem);
        appCount = (TextView) findViewById(R.id.appCount);
        rootStatus = (TextView) findViewById(R.id.rootStatus);
        statusText = (TextView) findViewById(R.id.statusText);
        btnRefresh = (TextView) findViewById(R.id.btnRefresh);
        btnImport = (TextView) findViewById(R.id.btnImport);
        statusRow = findViewById(R.id.statusRow);
        progress = (ProgressBar) findViewById(R.id.progress);
        findViewById(R.id.btnSettings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        });
        btnBackup = findViewById(R.id.btnBackup);
        btnRestore = findViewById(R.id.btnRestore);

        appAdapter = new AppAdapter();
        logAdapter = new LogAdapter();
        appList.setAdapter(appAdapter);
        logList.setAdapter(logAdapter);

        appList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                AppItem it = shownApps.get(pos);
                if (it.header) return;
                if (!selected.isEmpty()) {
                    it.checked = !it.checked;
                    if (it.checked) selected.add(it.pkg); else selected.remove(it.pkg);
                    appAdapter.notifyDataSetChanged();
                    return;
                }
                showAppSheet(it);
            }
        });
        logList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                showLogOptions(logEntries.get(pos));
            }
        });
        logList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                showLogOptions(logEntries.get(pos));
            }
        });
        appList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int pos, long id) {
                AppItem it = shownApps.get(pos);
                if (it.header) return false;
                it.checked = !it.checked;
                if (it.checked) selected.add(it.pkg); else selected.remove(it.pkg);
                appAdapter.notifyDataSetChanged();
                return true;
            }
        });

        tabApps.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showTab(false); }
        });
        tabLog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showTab(true); }
        });
        tabSystem.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSystem = !showSystem;
                tabSystem.setSelected(showSystem);
                rebuildShown();
                loadSizes();
            }
        });
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!rootOk) {
                    checkRoot();
                    return;
                }
                loadApps();
                loadSizes();
                loadBackups();
                loadLog();
            }
        });
        btnImport.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { startImport(); }
        });
        btnBackup.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { confirmBackup(); }
        });
        btnRestore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { confirmRestore(); }
        });

        showTab(false);
        tabSystem.setSelected(false);
        checkRoot();
        handleIntent(getIntent());
        handleIntent(getIntent());
    }

    private void showTab(boolean log) {
        logList.setVisibility(log ? View.VISIBLE : View.GONE);
        appList.setVisibility(log ? View.GONE : View.VISIBLE);
        tabLog.setSelected(log);
        tabApps.setSelected(!log);
        tabLog.setTextColor(getColor(log ? R.color.text : R.color.muted));
        tabApps.setTextColor(getColor(log ? R.color.muted : R.color.text));
        if (log) loadLog();
    }

    // ---------------------------------------------------------------- data

    private void checkRoot() {
        setBusy(true, getString(R.string.checking_root_perms));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final Map<String, String> p = RootShell.probe();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        rootOk = "0".equals(p.get("UID"));
                        mountMaster = "1".equals(p.get("MOUNTMASTER"));
                        setBusy(false, null);
                        if (rootOk) {
                            String rel = p.containsKey("REL") ? p.get("REL") : "?";
                            String dev = p.containsKey("DEV") ? p.get("DEV") : "?";
                            String ver = "";
                            try {
                                ver = " · v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                            } catch (Throwable ignored) {
                            }
                            String warn = p.containsKey("WARN") && !p.get("WARN").isEmpty() ? " · " + p.get("WARN") : "";
                            rootStatus.setText(getString(R.string.root_ok_android) + rel + " · " + dev
                                    + (mountMaster ? " · mount-master" : getString(R.string.su_plain)) + ver + warn);
                            rootStatus.setTextColor(getColor(R.color.accent));
                            loadApps();
                            loadSizes();
                            loadBackups();
                            loadLog();
                        } else {
                            rootStatus.setText(getString(R.string.root_not_working));
                            rootStatus.setTextColor(getColor(R.color.danger));
                            showError(getString(R.string.root_unreachable), p.containsKey("ERROR") ? p.get("ERROR") : getString(R.string.su_denied));
                        }
                    }
                });
            }
        });
    }

    /** Android 13+ needs this before any notification can show. */
    private void askNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED) return;
        requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
    }

    private void loadApps() {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                PackageManager pm = getPackageManager();
                List<ApplicationInfo> infos = pm.getInstalledApplications(0);
                final List<AppItem> items = new ArrayList<>();
                for (ApplicationInfo ai : infos) {
                    if (ai.packageName.equals(getPackageName())) continue;
                    AppItem it = new AppItem();
                    it.pkg = ai.packageName;
                    it.label = String.valueOf(ai.loadLabel(pm));
                    it.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    try {
                        PackageInfo pi = pm.getPackageInfo(ai.packageName, 0);
                        it.versionName = pi.versionName == null ? "" : pi.versionName;
                        it.versionCode = android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                    } catch (Throwable ignored) {
                    }
                    items.add(it);
                }
                Collections.sort(items, new Comparator<AppItem>() {
                    @Override
                    public int compare(AppItem a, AppItem b) {
                        if (a.system != b.system) return a.system ? 1 : -1;
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        allApps.clear();
                        allApps.addAll(items);
                        rebuildShown();
                        if (items.size() < 20) {
                            appCount.setText(getString(R.string.short_list_prefix) + items.size() + ")");
                            appCount.setTextColor(getColor(R.color.danger));
                        } else {
                            appCount.setTextColor(getColor(R.color.muted));
                        }
                    }
                });
            }
        });
    }

    private void rebuildShown() {
        shownApps.clear();
        Prefs prefs = Prefs.get(this);
        Set<String> installed = new HashSet<>();
        List<AppItem> live = new ArrayList<>();
        for (AppItem it : allApps) {
            installed.add(it.pkg);
            it.installed = true;
            if (!showSystem && it.system) continue;
            it.checked = selected.contains(it.pkg);
            it.state = stateOf(it, prefs);
            live.add(it);
        }
        List<AppItem> gone = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : backups.entrySet()) {
            String pkg = e.getKey();
            if (installed.contains(pkg)) continue;
            AppItem it = new AppItem();
            it.pkg = pkg;
            it.installed = false;
            it.system = false;
            it.state = 5;
            String lbl = metaLabels.get(pkg);
            it.label = (lbl == null || lbl.isEmpty()) ? pkg : lbl;
            it.backupCount = e.getValue().size();
            Long ms = metaSizes.get(pkg);
            it.metaSizeKb = ms == null ? -1 : ms;
            it.checked = selected.contains(pkg);
            gone.add(it);
        }
        Comparator<AppItem> byRisk = new Comparator<AppItem>() {
            @Override
            public int compare(AppItem a, AppItem b) {
                int ra = riskRank(a.state), rb = riskRank(b.state);
                if (ra != rb) return ra - rb;
                return a.label.compareToIgnoreCase(b.label);
            }
        };
        Collections.sort(live, byRisk);
        Collections.sort(gone, new Comparator<AppItem>() {
            @Override
            public int compare(AppItem a, AppItem b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        if (!gone.isEmpty()) {
            AppItem h = new AppItem();
            h.header = true;
            h.label = getString(R.string.recoverable);
            h.backupCount = gone.size();
            shownApps.add(h);
            shownApps.addAll(gone);
            AppItem h2 = new AppItem();
            h2.header = true;
            h2.label = getString(R.string.installed_apps);
            shownApps.add(h2);
        }
        shownApps.addAll(live);
        appAdapter.notifyDataSetChanged();
    }

    private static int riskRank(int state) {
        if (state == 3) return 0;
        if (state == 2) return 1;
        if (state == 1) return 2;
        if (state == 4) return 3;
        return 4;
    }

    /** 1 protected, 2 old, 3 not protected, 4 excluded. */
    private int stateOf(AppItem it, Prefs prefs) {
        if (prefs.isException(it.pkg)) return 4;
        String ts = lastBackup.get(it.pkg);
        if (ts == null) {
            List<String> all = backups.get(it.pkg);
            if (all == null || all.isEmpty()) return 3;
            ts = all.get(0);
        }
        long age = backupAge(ts);
        if (age > staleLimit(prefs)) return 2;
        return 1;
    }

    private long staleLimit(Prefs prefs) {
        if (Prefs.DAILY.equals(prefs.mode())) return 2L * 86400000L;
        if (Prefs.WEEKLY.equals(prefs.mode())) return 14L * 86400000L;
        return 7L * 86400000L;
    }

    private long backupAge(String ts) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
            return System.currentTimeMillis() - in.parse(ts).getTime();
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    private void showAppSheet(final AppItem it) {
        final android.app.Dialog d = new android.app.Dialog(this);
        View v = LayoutInflater.from(this).inflate(R.layout.sheet_app, null);
        ((TextView) v.findViewById(R.id.sheetTitle)).setText(it.label);
        d.setContentView(v);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(android.view.Gravity.BOTTOM);
        }
        v.findViewById(R.id.sheetBackup).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                d.dismiss();
                selected.clear();
                selected.add(it.pkg);
                rebuildShown();
                confirmBackup();
            }
        });
        v.findViewById(R.id.sheetRestore).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                d.dismiss();
                selected.clear();
                selected.add(it.pkg);
                rebuildShown();
                confirmRestore();
            }
        });
        v.findViewById(R.id.sheetExcept).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                d.dismiss();
                Prefs p = Prefs.get(MainActivity.this);
                p.setException(it.pkg, !p.isException(it.pkg));
                rebuildShown();
            }
        });
        v.findViewById(R.id.sheetDetail).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                d.dismiss();
                Intent det = new Intent(MainActivity.this, AppDetailActivity.class);
                det.putExtra(AppDetailActivity.EXTRA_PKG, it.pkg);
                startActivity(det);
            }
        });
        v.findViewById(R.id.sheetSelect).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                d.dismiss();
                if (!selected.contains(it.pkg)) selected.add(it.pkg);
                else selected.remove(it.pkg);
                rebuildShown();
            }
        });
        d.show();
    }

    private void loadSizes() {
        if (!rootOk) return;
        bgRead.execute(new Runnable() {
            @Override
            public void run() {
                final Map<String, Long> fresh = new HashMap<>();
                final long[] lastNotify = new long[]{0};
                RootShell.execStreaming(Engine.sizesScript(), mountMaster, new RootShell.LineListener() {
                    @Override
                    public void onLine(String line) {
                        int i = line.lastIndexOf('|');
                        if (i <= 0) return;
                        final String pkg = line.substring(0, i).trim();
                        final long kb;
                        try {
                            kb = Long.parseLong(line.substring(i + 1).trim());
                        } catch (NumberFormatException e) {
                            return;
                        }
                        fresh.put(pkg, kb);
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                sizeKb.put(pkg, kb);
                                long now = android.os.SystemClock.uptimeMillis();
                                if (now - lastNotify[0] > 350) {
                                    lastNotify[0] = now;
                                    appAdapter.notifyDataSetChanged();
                                }
                            }
                        });
                    }
                });
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        sizeKb.clear();
                        sizeKb.putAll(fresh);
                        sizesLoaded = true;
                        appAdapter.notifyDataSetChanged();
                        appendLog("-", "sizes", true, 0, "measured=" + fresh.size());
                    }
                });
            }
        });
    }

    private void loadBackups() {
        if (!rootOk) return;
        bgRead.execute(new Runnable() {
            @Override
            public void run() {
                RootShell.Out o = RootShell.exec(Engine.listBackupsScript(), mountMaster);
                final Map<String, List<String>> map = new HashMap<>();
                for (String line : o.out.split("\n")) {
                    String s = line.trim();
                    int i = s.indexOf('/');
                    if (i <= 0 || i >= s.length() - 1) continue;
                    String pkg = s.substring(0, i);
                    String ts = s.substring(i + 1);
                    List<String> l = map.get(pkg);
                    if (l == null) {
                        l = new ArrayList<>();
                        map.put(pkg, l);
                    }
                    l.add(ts);
                }
                for (List<String> l : map.values()) Collections.sort(l);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        backups.clear();
                        backups.putAll(map);
                        lastBackup.clear();
                        for (Map.Entry<String, List<String>> e : map.entrySet()) {
                            List<String> l = e.getValue();
                            if (!l.isEmpty()) lastBackup.put(e.getKey(), l.get(l.size() - 1));
                        }
                        rebuildShown();
                        loadMetaIndex();
                        if (pendingRestorePkg != null) {
                            selected.clear();
                            selected.add(pendingRestorePkg);
                            rebuildShown();
                            pendingRestorePkg = null;
                            confirmRestore();
                        }
                    }
                });
            }
        });
    }

    /** Measures the newest backup of each app from the archive files themselves. */
    private void loadBackupSizes() {
        if (!rootOk) return;
        bgRead.execute(new Runnable() {
            @Override
            public void run() {
                final Map<String, Long> fresh = new HashMap<>();
                RootShell.execStreaming(Engine.backupSizesScript(), mountMaster, new RootShell.LineListener() {
                    @Override
                    public void onLine(String line) {
                        int i = line.lastIndexOf('|');
                        if (i <= 0) return;
                        try {
                            fresh.put(line.substring(0, i).trim(), Long.parseLong(line.substring(i + 1).trim()));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                });
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        backupKb.clear();
                        backupKb.putAll(fresh);
                        appAdapter.notifyDataSetChanged();
                    }
                });
            }
        });
    }

    private void loadLog() {
        if (!rootOk) return;
        bgRead.execute(new Runnable() {
            @Override
            public void run() {
                RootShell.Out o = RootShell.exec(Engine.readLogScript(), mountMaster);
                final List<LogEntry> list = new ArrayList<>();
                for (String line : o.out.split("\n")) {
                    String[] f = line.split("\\|", 6);
                    if (f.length < 5) continue;
                    LogEntry e = new LogEntry();
                    try {
                        e.time = Long.parseLong(f[0]);
                    } catch (NumberFormatException ex) {
                        continue;
                    }
                    e.pkg = f[1];
                    e.action = f[2];
                    e.ok = "ok".equals(f[3]);
                    try {
                        e.ms = Long.parseLong(f[4]);
                    } catch (NumberFormatException ignored) {
                    }
                    e.detail = f.length > 5 ? f[5] : "";
                    list.add(e);
                }
                Collections.reverse(list);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        logEntries.clear();
                        logEntries.addAll(list);
                        logAdapter.notifyDataSetChanged();
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- actions

    private List<AppItem> selectedItems() {
        List<AppItem> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AppItem it : shownApps) {
            if (selected.contains(it.pkg) && seen.add(it.pkg)) out.add(it);
        }
        for (AppItem it : allApps) {
            if (selected.contains(it.pkg) && seen.add(it.pkg)) out.add(it);
        }
        return out;
    }

    private void confirmBackup() {
        List<AppItem> items = selectedItems();
        List<AppItem> todo = new ArrayList<>();
        for (AppItem it : items) {
            if (it.installed) todo.add(it);
        }
        if (items.isEmpty()) {
            toast(getString(R.string.pick_app_first));
            return;
        }
        if (todo.isEmpty()) {
            toast(getString(R.string.apps_not_installed));
            return;
        }
        runBackup(todo);
    }

    private void runBackup(final List<AppItem> items) {
        if (busy || !rootOk) return;
        setBusy(true, getString(R.string.starting_backup));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                int i = 0;
                int okCount = 0;
                StringBuilder failures = new StringBuilder();
                for (AppItem it : items) {
                    i++;
                    final int idx = i;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            statusText.setText(getString(R.string.backing_up_progress, idx, items.size(), items.get(idx - 1).label)
                                    + getString(R.string.big_data_note));
                        }
                    });
                    String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
                    long t0 = System.currentTimeMillis();
                    RootShell.Out o = RootShell.exec(Engine.backupScript(it.pkg, ts), mountMaster);
                    Map<String, String> kv = Engine.parseKeyValues(o.out);
                    List<String> warn = Engine.failures(o.out);
                    boolean ok = o.ok() && "1".equals(kv.get("DONE")) && kv.containsKey("DATA");
                    if (ok) {
                        String dest = Engine.backupDest(it.pkg, ts);
                        Map<String, String> hv = Engine.parseKeyValues(
                                RootShell.exec(Engine.hashScript(it.pkg, ts), mountMaster).out);
                        String meta = buildMeta(it, ts, kv, hv);
                        RootShell.exec(Engine.writeFileScript(dest + "/meta.txt", meta), mountMaster);
                        okCount++;
                    } else {
                        RootShell.exec(Engine.deleteScript(it.pkg, ts), mountMaster);
                        failures.append(it.label).append(" (").append(it.pkg).append(") ");
                        if (!warn.isEmpty()) failures.append(warn.toString()).append(' ');
                        failures.append('\n');
                    }
                    String detail = "apks=" + kv.get("NAPKS") + " data=" + kv.get("DATA")
                            + " user_de=" + kv.get("USERDE") + " size=" + kv.get("SIZEKB") + "KB";
                    appendLog(it.pkg, getString(R.string.backup), ok, o.ms, detail + (warn.isEmpty() ? "" : " " + warn));
                }
                final int okFinal = okCount;
                final String failFinal = failures.toString();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false, null);
                        if (okFinal > 0) toast(getString(R.string.backup_finished, okFinal));
                        if (!failFinal.trim().isEmpty()) showError(getString(R.string.failed_apps, items.size() - okFinal), failFinal);
                        loadBackups();
                        loadLog();
                    }
                });
            }
        });
    }

    static class RestoreJob {
        AppItem item;
        String ts;

        RestoreJob(AppItem i, String t) {
            item = i;
            ts = t;
        }
    }

    private void confirmRestore() {
        final List<AppItem> items = selectedItems();
        if (items.isEmpty()) {
            toast(getString(R.string.pick_app_first));
            return;
        }
        final List<RestoreJob> jobs = new ArrayList<>();
        for (AppItem it : items) {
            List<String> l = backups.get(it.pkg);
            if (l != null && !l.isEmpty()) jobs.add(new RestoreJob(it, l.get(l.size() - 1)));
        }
        if (jobs.isEmpty()) {
            toast(getString(R.string.no_backups_for_apps));
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.restore_n_apps, jobs.size()))
                .setMessage(getString(R.string.restore_all_confirm))
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.restore), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        runRestore(jobs);
                    }
                }).show();
    }

    private void runRestore(final List<RestoreJob> jobs) {
        if (busy || !rootOk) return;
        setBusy(true, getString(R.string.starting_restore));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                int okCount = 0;
                StringBuilder failures = new StringBuilder();
                int i = 0;
                for (RestoreJob job : jobs) {
                    i++;
                    final int idx = i;
                    final AppItem it = job.item;
                    final String ts = job.ts;
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            statusText.setText(getString(R.string.restoring_progress, idx, jobs.size(), it.label));
                        }
                    });
                    RootShell.Out mo = RootShell.exec(Engine.readFileScript(Engine.backupDest(it.pkg, ts) + "/meta.txt"), mountMaster);
                    Map<String, String> meta = Engine.parseMeta(mo.out);
                    if (!meta.containsKey("uidgid")) {
                        failures.append(it.label).append(getString(R.string.meta_missing));
                        appendLog(it.pkg, getString(R.string.restore), false, mo.ms, "meta missing ts=" + ts);
                        continue;
                    }
                    if (AutoBackupRunner.isCorrupt(it.pkg, ts)) {
                        failures.append(it.label).append(getString(R.string.corrupt_skipped)).append('\n');
                        appendLog(it.pkg, getString(R.string.restore), false, 0, "corrupt ts=" + ts);
                        continue;
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            statusText.setText(getString(R.string.snapshot_before_restore, it.label));
                        }
                    });
                    AutoBackupRunner.snapshotBeforeRestore(MainActivity.this, it.pkg);
                    RootShell.Out o = RootShell.exec(Engine.restoreScript(it.pkg, ts, meta), mountMaster);
                    List<String> warn = Engine.failures(o.out);
                    boolean ok = o.ok() && "1".equals(Engine.parseKeyValues(o.out).get("DONE"));
                    if (ok) okCount++;
                    else failures.append(it.label).append(": ").append(warn).append('\n');
                    appendLog(it.pkg, getString(R.string.restore), ok, o.ms, "ts=" + ts + (warn.isEmpty() ? "" : " " + warn));
                }
                final int okFinal = okCount;
                final String failFinal = failures.toString();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false, null);
                        if (okFinal > 0) toast(getString(R.string.restored_finished, okFinal));
                        if (!failFinal.trim().isEmpty()) showError(getString(R.string.failed_apps, jobs.size() - okFinal), failFinal);
                        loadLog();
                    }
                });
            }
        });
    }

    private void showAppOptions(final AppItem it) {
        final List<String> tsList = backups.get(it.pkg);
        if (tsList == null || tsList.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(it.label)
                    .setMessage(getString(R.string.no_backup_for_app))
                    .setPositiveButton(getString(R.string.backup_now_short), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            List<AppItem> one = new ArrayList<>();
                            one.add(it);
                            runBackup(one);
                        }
                    })
                    .setNeutralButton(getString(R.string.diagnose), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int w) {
                            runDiagnostics(it.pkg, it.label);
                        }
                    })
                    .show();
            return;
        }
        final List<String> ordered = new ArrayList<>(tsList);
        Collections.reverse(ordered);
        final String[] labels = new String[ordered.size()];
        for (int i = 0; i < ordered.size(); i++) labels[i] = prettyTs(ordered.get(i));
        new AlertDialog.Builder(this)
                .setTitle(it.label + " — " + ordered.size() + getString(R.string.backups_suffix))
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        showBackupOptions(it, ordered.get(which));
                    }
                })
                .setNeutralButton(getString(R.string.diagnose), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        runDiagnostics(it.pkg, it.label);
                    }
                })
                .show();
    }

    private void showBackupOptions(final AppItem it, final String ts) {
        final String[] opts = new String[]{getString(R.string.restore_this_backup), getString(R.string.export_to), getString(R.string.delete_backup)};
        new AlertDialog.Builder(this)
                .setTitle(it.label + " — " + prettyTs(ts))
                .setItems(opts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle(getString(R.string.restore))
                                    .setMessage(getString(R.string.restore_version_prefix) + prettyTs(ts) + getString(R.string.restore_over) + it.label + getString(R.string.restore_over_suffix))
                                    .setNegativeButton(getString(R.string.cancel), null)
                                    .setPositiveButton(getString(R.string.restore), new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface dd, int ww) {
                                            List<RestoreJob> one = new ArrayList<>();
                                            one.add(new RestoreJob(it, ts));
                                            runRestore(one);
                                        }
                                    }).show();
                        } else if (which == 1) {
                            startExport(it.pkg, ts);
                        } else {
                            deleteBackup(it, ts);
                        }
                    }
                })
                .setNegativeButton(getString(R.string.cancel), null)
                .show();
    }

    private void deleteBackup(final AppItem it, final String ts) {
        setBusy(true, getString(R.string.deleting_backup));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                RootShell.Out o = RootShell.exec(Engine.deleteScript(it.pkg, ts), mountMaster);
                final boolean ok = o.ok();
                appendLog(it.pkg, getString(R.string.delete), ok, o.ms, "ts=" + ts);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false, null);
                        toast(ok ? getString(R.string.deleted) : getString(R.string.delete_failed));
                        loadBackups();
                        loadLog();
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- export / import

    private void startExport(final String pkg, final String ts) {
        if (busy || !rootOk) return;
        exportPkg = pkg;
        exportTs = ts;
        setBusy(true, getString(R.string.preparing_export));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final RootShell.Out o = RootShell.exec(Engine.exportScript(pkg, ts, getCacheDir().getAbsolutePath(), appUid), mountMaster);
                final Map<String, String> kv = Engine.parseKeyValues(o.out);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false, null);
                        if (!o.ok() || !"1".equals(kv.get("DONE"))) {
                            showError(getString(R.string.export_failed), o.out);
                            return;
                        }
                        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("application/octet-stream");
                        i.putExtra(Intent.EXTRA_TITLE, pkg + "-" + ts + ".tar.gz");
                        try {
                            startActivityForResult(i, REQ_EXPORT);
                        } catch (Throwable t) {
                            showError(getString(R.string.no_files), String.valueOf(t));
                        }
                    }
                });
            }
        });
    }

    private void startImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_IMPORT);
        } catch (Throwable t) {
            showError(getString(R.string.no_files), String.valueOf(t));
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) {
            if (req == REQ_EXPORT) {
                new File(getCacheDir(), "export.tar.gz").delete();
            }
            return;
        }
        Uri uri = data.getData();
        if (req == REQ_EXPORT) {
            copyOut(uri);
        } else if (req == REQ_IMPORT) {
            copyIn(uri);
        }
    }

    private void copyOut(final Uri uri) {
        setBusy(true, getString(R.string.writing_file));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                File f = new File(getCacheDir(), "export.tar.gz");
                boolean ok = false;
                String err = "";
                try {
                    InputStream in = new FileInputStream(f);
                    OutputStream out = getContentResolver().openOutputStream(uri, "w");
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.flush();
                    out.close();
                    in.close();
                    ok = true;
                } catch (Throwable t) {
                    err = String.valueOf(t);
                } finally {
                    f.delete();
                }
                final boolean okF = ok;
                final String errF = err;
                appendLog(exportPkg, getString(R.string.export), ok, 0, okF ? "" : errF);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false, null);
                        toast(okF ? getString(R.string.exported) : getString(R.string.export_failed));
                        if (!okF) showError(getString(R.string.export_failed), errF);
                        loadLog();
                    }
                });
            }
        });
    }

    private void copyIn(final Uri uri) {
        setBusy(true, getString(R.string.reading_file));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                File f = new File(getCacheDir(), "import.tar.gz");
                boolean copied = false;
                String err = "";
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    FileOutputStream out = new FileOutputStream(f);
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.flush();
                    out.close();
                    in.close();
                    copied = true;
                } catch (Throwable t) {
                    err = String.valueOf(t);
                }
                boolean ok = false;
                if (copied) {
                    RootShell.Out o = RootShell.exec(Engine.importScript(getCacheDir().getAbsolutePath()), mountMaster);
                    ok = o.ok() && "1".equals(Engine.parseKeyValues(o.out).get("DONE"));
                    if (!ok) err = o.out;
                }
                f.delete();
                final boolean okF = ok;
                final String errF = err;
                appendLog("", getString(R.string.import_action), okF, 0, okF ? "" : errF);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false, null);
                        toast(okF ? getString(R.string.backup_added) : getString(R.string.import_failed));
                        if (!okF) showError(getString(R.string.import_failed), errF);
                        loadBackups();
                        loadLog();
                    }
                });
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra("selftest", false)) {
            intent.removeExtra("selftest");
            startActivity(new Intent(this, SelfTestActivity.class));
        }
    }

    private void loadMetaIndex() {
        if (!rootOk) return;
        bgRead.execute(new Runnable() {
            @Override
            public void run() {
                RootShell.Out o = RootShell.exec(Engine.metaIndexScript(), mountMaster);
                final Map<String, String> labels = new HashMap<>();
                final Map<String, Long> sizes = new HashMap<>();
                for (String line : o.out.split("\n")) {
                    if (!line.startsWith("META|")) continue;
                    String[] f = line.split("\\|", 4);
                    if (f.length < 3) continue;
                    labels.put(f[1], f[2]);
                    if (f.length > 3) {
                        try {
                            sizes.put(f[1], Long.parseLong(f[3].trim()));
                        } catch (Exception ignored) {
                        }
                    }
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        metaLabels.clear();
                        metaLabels.putAll(labels);
                        metaSizes.clear();
                        metaSizes.putAll(sizes);
                        rebuildShown();
                        loadBackupSizes();
                    }
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (rootOk && !busy) {
            loadApps();
            loadBackups();
        }
    }

    private void showLogOptions(final LogEntry e) {
        String when = new SimpleDateFormat("d MMM · h:mm a", new Locale("ar")).format(new Date(e.time));
        new AlertDialog.Builder(this)
                .setTitle(e.action + " · " + (e.pkg == null || e.pkg.isEmpty() ? "—" : e.pkg))
                .setMessage(when + (e.ms > 0 ? String.format(Locale.US, " · %.1fs", e.ms / 1000.0) : "")
                        + (e.detail == null || e.detail.isEmpty() ? "" : "\n" + e.detail))
                .setPositiveButton(getString(R.string.diagnose_crash), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        if (e.pkg == null || e.pkg.isEmpty()) {
                            toast(getString(R.string.line_not_linked));
                            return;
                        }
                        runDiagnostics(e.pkg, e.pkg);
                    }
                })
                .setNegativeButton(getString(R.string.close), null)
                .show();
    }

    private void runDiagnostics(final String pkg, final String label) {
        if (!rootOk) {
            toast(getString(R.string.root_off));
            return;
        }
        if (busy) {
            toast(getString(R.string.busy_now));
            return;
        }
        setBusy(true, getString(R.string.collecting_diagnosis));
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
                RootShell.Out o = RootShell.exec(Engine.diagScript(pkg, ts), mountMaster);
                final Map<String, String> kv = Engine.parseKeyValues(o.out);
                final String path = kv.get("OUT");
                String text;
                if (path != null) {
                    text = RootShell.exec(Engine.readFileScript(path), mountMaster).out;
                } else {
                    text = o.out;
                }
                final boolean hasCrash = kv.get("HASCRASH") != null && !"0".equals(kv.get("HASCRASH"));
                final String body = text == null ? "" : text.trim();
                appendLog(pkg, getString(R.string.diagnose), true, o.ms, "file=" + path + " crash=" + hasCrash);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false, null);
                        showDiagnostics(label, pkg, path, body, hasCrash);
                        loadLog();
                    }
                });
            }
        });
    }

    private void showDiagnostics(String label, String pkg, String path, String body, boolean hasCrash) {
        String head = hasCrash
                ? getString(R.string.crash_found)
                : getString(R.string.no_crash);
        if (body.isEmpty()) body = getString(R.string.no_matching_line);
        final String shown = head + "\n\n" + body
                + (path == null ? "" : getString(R.string.file_path_note) + path);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.diagnosis_dot) + label)
                .setMessage(shown.length() > 4000 ? shown.substring(0, 4000) + "\n…" : shown)
                .setPositiveButton(getString(R.string.copy_text), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("khazana-diag", shown));
                        toast(getString(R.string.copied));
                    }
                })
                .setNegativeButton(getString(R.string.close), null)
                .show();
    }

    // ---------------------------------------------------------------- helpers

    private String buildMeta(AppItem it, String ts, Map<String, String> kv, Map<String, String> hash) {
        StringBuilder s = new StringBuilder();
        s.append("pkg=").append(it.pkg).append('\n');
        s.append("label=").append(oneLine(it.label)).append('\n');
        s.append("vername=").append(oneLine(it.versionName)).append('\n');
        s.append("vercode=").append(it.versionCode).append('\n');
        s.append("uidgid=").append(nvl(kv.get("UIDGID"))).append('\n');
        s.append("mode=").append(nvl(kv.get("MODE"))).append('\n');
        s.append("ctx=").append(nvl(kv.get("CTX"))).append('\n');
        s.append("sizekb=").append(nvl(kv.get("SIZEKB"))).append('\n');
        s.append("perms=").append(nvl(kv.get("PERMS"))).append('\n');
        s.append("napks=").append(nvl(kv.get("NAPKS"))).append('\n');
        s.append("userde=").append(nvl(kv.get("USERDE"))).append('\n');
        s.append("ts=").append(ts).append('\n');
        s.append("whitelist=").append(nvl(kv.get("WHITELIST"))).append('\n');
        s.append("notif=").append(nvl(kv.get("NOTIF"))).append('\n');
        s.append("acc_svc=").append(nvl(kv.get("ACC_SVC"))).append('\n');
        s.append("appops=").append(nvl(kv.get("APP_OPS"))).append('\n');
        s.append("sha_data=").append(nvl(hash.get("SHA_DATA"))).append('\n');
        s.append("sha_userde=").append(nvl(hash.get("SHA_USERDE"))).append('\n');
        return s.toString();
    }

    private void appendLog(String pkg, String action, boolean ok, long ms, String detail) {
        String line = System.currentTimeMillis() + "|" + pkg + "|" + action + "|" + (ok ? "ok" : "fail") + "|" + ms + "|"
                + oneLine(detail);
        RootShell.exec(Engine.appendLogScript(line), mountMaster);
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String oneLine(String s) {
        if (s == null) return "";
        return s.replace("\n", " ").replace("\r", " ").trim();
    }

    private void setBusy(boolean b, String msg) {
        busy = b;
        if (b) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (b) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        statusRow.setVisibility(b ? View.VISIBLE : View.GONE);
        if (msg != null) statusText.setText(msg);
        updateButtons();
    }

    private void updateButtons() {
        boolean can = rootOk && !busy;
        btnBackup.setEnabled(can);
        btnRestore.setEnabled(can);
        int n = selected.size();
        ((TextView) btnBackup).setText(n > 0 ? getString(R.string.backup_paren) + n + ")" : getString(R.string.backup_selected));
        ((TextView) btnRestore).setText(n > 0 ? getString(R.string.restore_paren) + n + ")" : getString(R.string.restore_selected));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void showError(String title, String body) {
        if (body == null) body = "";
        if (body.length() > 1500) body = body.substring(0, 1500) + "…";
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(body.isEmpty() ? getString(R.string.no_details) : body)
                .setPositiveButton(getString(R.string.ok), null)
                .show();
    }

    private String prettyShort(String ts) {
        try {
            Date d = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse(ts);
            return new SimpleDateFormat("d MMM", new Locale("ar")).format(d);
        } catch (Throwable t) {
            return ts;
        }
    }

    private String prettyTs(String ts) {
        try {
            Date d = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse(ts);
            return new SimpleDateFormat("d MMM yyyy · h:mm a", new Locale("ar")).format(d);
        } catch (Throwable t) {
            return ts;
        }
    }

    private static String sizeText(long kb) {
        if (kb < 0) kb = 0;
        if (kb <= 0) return "0";
        double mb = kb / 1024.0;
        if (mb >= 1024) return String.format(Locale.US, "%.2f GB", mb / 1024.0);
        if (mb >= 10) return String.format(Locale.US, "%.0f MB", mb);
        return String.format(Locale.US, "%.1f MB", mb);
    }

    // ---------------------------------------------------------------- models

    static class AppItem {
        String pkg;
        String label;
        boolean header;
        int state;
        boolean installed = true;
        int backupCount = 0;
        long metaSizeKb = -1;
        String versionName = "";
        long versionCode;
        boolean system;
        boolean checked;
        Drawable icon;
    }

    static class LogEntry {
        long time;
        String pkg;
        String action;
        boolean ok;
        long ms;
        String detail;
    }

    class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() { return shownApps.size(); }

        @Override
        public Object getItem(int i) { return shownApps.get(i); }

        @Override
        public long getItemId(int i) { return i; }

        @Override
        public int getViewTypeCount() { return 2; }

        @Override
        public int getItemViewType(int pos) { return shownApps.get(pos).header ? 1 : 0; }

        @Override
        public boolean isEnabled(int pos) { return !shownApps.get(pos).header; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            AppItem it = shownApps.get(pos);
            if (it.header) {
                if (v == null || v.findViewById(R.id.sectionTitle) == null) {
                    v = LayoutInflater.from(MainActivity.this).inflate(R.layout.row_section, parent, false);
                }
                ((TextView) v.findViewById(R.id.sectionTitle)).setText(it.label);
                TextView c = (TextView) v.findViewById(R.id.sectionCount);
                c.setText(it.backupCount > 0
                        ? it.backupCount + (it.backupCount == 1 ? getString(R.string.app_suffix) : getString(R.string.apps_suffix)) : "");
                return v;
            }
            if (v == null || v.findViewById(R.id.state) == null) {
                v = LayoutInflater.from(MainActivity.this).inflate(R.layout.row_app, parent, false);
            }
            ((TextView) v.findViewById(R.id.avatar)).setText(AppUtil.letter(it.label));
            ((TextView) v.findViewById(R.id.label)).setText(it.label);
            TextView metaLine = (TextView) v.findViewById(R.id.meta);
            TextView whenLine = (TextView) v.findViewById(R.id.when);
            String lastTs = lastBackup.get(it.pkg);
            if (!it.installed) {
                Long bk = metaSizes.get(it.pkg);
                metaLine.setText(getString(R.string.removed_meta,
                        bk == null || bk <= 0 ? "—" : sizeText(bk),
                        lastTs == null ? "—" : AppUtil.prettyTs(MainActivity.this, lastTs)));
                whenLine.setText("");
            } else {
                Long dataKb = sizeKb.get(it.pkg);
                Long backKb = metaSizes.get(it.pkg);
                if (backKb == null || backKb <= 0) backKb = backupKb.get(it.pkg);
                StringBuilder line = new StringBuilder();
                line.append(getString(R.string.list_data, dataKb == null
                        ? (sizesLoaded ? getString(R.string.list_unknown_size) : getString(R.string.list_calculating))
                        : sizeText(dataKb)));
                line.append(" · ").append(backKb == null || backKb <= 0
                        ? getString(R.string.list_no_backup)
                        : getString(R.string.list_backup, sizeText(backKb)));
                if (it.versionName != null && !it.versionName.isEmpty()) {
                    line.append(" · ").append(getString(R.string.list_version, it.versionName));
                }
                metaLine.setText(line.toString());
                whenLine.setText(lastTs == null ? "" : AppUtil.relative(MainActivity.this, lastTs));
            }
            TextView state = (TextView) v.findViewById(R.id.state);
            int color = getColor(R.color.muted);
            String mark;
            switch (it.state) {
                case 1: mark = getString(R.string.state_protected); color = getColor(R.color.accent); break;
                case 2: mark = getString(R.string.state_old); color = getColor(R.color.warn); break;
                case 4: mark = getString(R.string.state_excluded); break;
                case 5: mark = getString(R.string.state_removed); color = getColor(R.color.warn); break;
                default: mark = getString(R.string.state_unprotected); break;
            }
            state.setText(mark);
            state.setTextColor(color);
            CheckBox chk = (CheckBox) v.findViewById(R.id.chk);
            chk.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
            chk.setChecked(it.checked);
            return v;
        }
    }

    class LogAdapter extends BaseAdapter {
        @Override
        public int getCount() { return logEntries.size(); }

        @Override
        public Object getItem(int i) { return logEntries.get(i); }

        @Override
        public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) {
                v = LayoutInflater.from(MainActivity.this).inflate(R.layout.row_log, parent, false);
            }
            LogEntry e = logEntries.get(pos);
            String when = new SimpleDateFormat("d MMM · h:mm a", new Locale("ar")).format(new Date(e.time));
            TextView t = (TextView) v.findViewById(R.id.lTitle);
            t.setText(e.action + (e.ok ? " ✓ " : " ✗ ") + e.pkg);
            t.setTextColor(getColor(e.ok ? R.color.text : R.color.danger));
            TextView d = (TextView) v.findViewById(R.id.lDetail);
            String secs = e.ms > 0 ? String.format(Locale.US, "%.1fs", e.ms / 1000.0) : "";
            d.setText(when + (secs.isEmpty() ? "" : " · " + secs) + (e.detail.isEmpty() ? "" : "\n" + e.detail));
            return v;
        }
    }
}
