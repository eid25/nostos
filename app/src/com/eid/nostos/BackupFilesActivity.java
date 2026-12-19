package com.eid.nostos;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Browse one backup and put a single file or folder back. */
public class BackupFilesActivity extends BaseActivity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_TS = "ts";

    private String pkg;
    private String ts;
    private final List<String> entries = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private Adapter adapter;
    private Map<String, String> meta;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pkg = getIntent().getStringExtra(EXTRA_PKG);
        ts = getIntent().getStringExtra(EXTRA_TS);
        Engine.STORE_DIR = Prefs.get(this).folder();
        setContentView(R.layout.activity_files);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        ((TextView) findViewById(R.id.title)).setText(AppUtil.labelOf(this, pkg));
        ((TextView) findViewById(R.id.sub)).setText(getString(R.string.backup_of) + AppUtil.prettyTs(this, ts));
        adapter = new Adapter();
        ListView list = (ListView) findViewById(R.id.filesList);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int pos, long id) {
                askRestore(entries.get(pos));
            }
        });
        load();
    }

    private void load() {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                meta = Engine.parseMeta(RootShell.exec(
                        Engine.readFileScript(Engine.backupDest(pkg, ts) + "/meta.txt"), true).out);
                RootShell.Out o = RootShell.exec(Engine.listEntriesScript(pkg, ts), true);
                final List<String> found = new ArrayList<>();
                for (String line : o.out.split("\n")) {
                    String t = line.trim();
                    if (t.isEmpty() || t.startsWith("DONE=") || t.startsWith("E=")) continue;
                    found.add(t);
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        entries.clear();
                        entries.addAll(found);
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        });
    }

    private void askRestore(final String rel) {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.restore_from_backup))
                .setMessage(rel + getString(R.string.restore_one_confirm))
                .setPositiveButton(getString(R.string.restore), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        doRestore(rel);
                    }
                })
                .setNegativeButton(getString(R.string.cancel), null)
                .show();
    }

    private void doRestore(final String rel) {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                if (AutoBackupRunner.isCorrupt(pkg, ts)) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(BackupFilesActivity.this, R.string.corrupt_backup, Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                }
                AutoBackupRunner.snapshotBeforeRestore(BackupFilesActivity.this, pkg);
                RootShell.Out o = RootShell.exec(Engine.extractOneScript(pkg, ts, rel, meta), true);
                final Map<String, String> kv = Engine.parseKeyValues(o.out);
                final boolean ok = o.ok() && "1".equals(kv.get("DONE"));
                AutoBackupRunner.log("one-file restore " + pkg + " " + rel + " ok=" + ok);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(BackupFilesActivity.this,
                                ok ? getString(R.string.restored_prefix) + rel : getString(R.string.restore_failed),
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private class Adapter extends BaseAdapter {
        @Override
        public int getCount() { return entries.size(); }

        @Override
        public Object getItem(int i) { return entries.get(i); }

        @Override
        public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(BackupFilesActivity.this)
                    .inflate(R.layout.row_file, parent, false);
            ((TextView) v.findViewById(R.id.path)).setText(entries.get(pos));
            return v;
        }
    }
}
