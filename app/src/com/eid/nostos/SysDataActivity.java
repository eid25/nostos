package com.eid.nostos;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Messages, calls, contacts, Wi-Fi, Bluetooth and the settings tables.
 * Everything here is sealed with the user's password before it leaves the app.
 */
public class SysDataActivity extends BaseActivity {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Map<String, String> state = new HashMap<>();
    private final List<String> snapshots = new ArrayList<>();
    private String newest;

    private interface OnPassword {
        void ok(char[] pw);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Engine.STORE_DIR = Prefs.get(this).folder();
        setContentView(R.layout.activity_sysdata);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        findViewById(R.id.btnSysBackup).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { startBackup(); }
        });
        findViewById(R.id.btnSysRestoreAll).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { askRestore(null); }
        });
        for (final String k : SysData.KEYS) {
            int id = getResources().getIdentifier("row_" + k, "id", getPackageName());
            View row = findViewById(id);
            if (row != null) row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) { askRestore(k); }
            });
        }
        TextView note = (TextView) findViewById(R.id.sysNote);
        if (note != null) note.setText(R.string.sys_note_encrypted);
        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    // ------------------------------------------------------------ password

    private void ensurePassword(final OnPassword next) {
        final Prefs p = Prefs.get(this);
        if (p.hasSysPassword()) {
            next.ok(null);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.sys_pw_title)
                .setMessage(R.string.sys_pw_warning)
                .setCancelable(false)
                .setPositiveButton(R.string.sys_pw_save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) { newPassword(); }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void newPassword() {
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setHint(R.string.sys_pw_hint);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(48, 24, 48, 0);
        box.addView(e);
        new AlertDialog.Builder(this)
                .setTitle(R.string.sys_pw_title)
                .setMessage(R.string.sys_pw_warning)
                .setView(box)
                .setPositiveButton(R.string.sys_pw_save, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String pw = e.getText().toString();
                        if (pw.length() < 6) {
                            Toast.makeText(SysDataActivity.this, R.string.sys_pw_needed, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        try {
                            byte[] salt = Crypto.newSalt();
                            String verifier = Crypto.verifier(pw.toCharArray(), salt);
                            Prefs.get(SysDataActivity.this)
                                    .setSysPassword(Base64.encodeToString(salt, Base64.NO_WRAP), verifier);
                            showPasswordOnce(pw);
                        } catch (Exception ex) {
                            Toast.makeText(SysDataActivity.this, R.string.sys_failed, Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showPasswordOnce(String pw) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.sys_pw_once_title)
                .setMessage(getString(R.string.sys_pw_once_body, pw))
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void askPassword(final OnPassword next) {
        final Prefs p = Prefs.get(this);
        if (!p.hasSysPassword()) {
            ensurePassword(next);
            return;
        }
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setHint(R.string.sys_pw_hint);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(48, 24, 48, 0);
        box.addView(e);
        new AlertDialog.Builder(this)
                .setTitle(R.string.sys_pw_enter_title)
                .setView(box)
                .setPositiveButton(R.string.ok, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String pw = e.getText().toString();
                        try {
                            byte[] salt = Base64.decode(p.sysSalt(), Base64.NO_WRAP);
                            String v = Crypto.verifier(pw.toCharArray(), salt);
                            if (!v.equals(p.sysVerifier())) {
                                Toast.makeText(SysDataActivity.this, R.string.sys_pw_wrong, Toast.LENGTH_SHORT).show();
                                return;
                            }
                            next.ok(pw.toCharArray());
                        } catch (Exception ex) {
                            Toast.makeText(SysDataActivity.this, R.string.sys_pw_wrong, Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ------------------------------------------------------------ state

    private void load() {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                RootShell.Out o = RootShell.exec(SysData.listSnapshotsScript(), true);
                final List<String> found = new ArrayList<>();
                for (String line : o.out.split("\n")) {
                    String t = line.trim();
                    if (t.endsWith(".nst")) found.add(t.substring(0, t.length() - 4));
                }
                RootShell.Out plainOut = RootShell.exec(SysData.listPlainScript(), true);
                final List<String> plain = new ArrayList<>();
                for (String line : plainOut.out.split("\n")) {
                    String t = line.trim();
                    if (t.isEmpty()) continue;
                    plain.add(t.substring(t.lastIndexOf('/') + 1));
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!plain.isEmpty()) offerPlainCleanup(plain);
                        snapshots.clear();
                        snapshots.addAll(found);
                        newest = found.isEmpty() ? null : found.get(0);
                        fillHeader();
                        if (newest == null) {
                            state.clear();
                            fillRows();
                        }
                    }
                });
            }
        });
    }

    /** 2.9 wrote system snapshots as plain folders; offer to remove them. */
    private void offerPlainCleanup(final List<String> plain) {
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.sys_plain_title)
                .setMessage(getString(R.string.sys_plain_body, plain.size()))
                .setPositiveButton(R.string.delete, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                for (String ts : plain) {
                                    RootShell.exec(SysData.deletePlainScript(ts), true);
                                }
                                AutoBackupRunner.log("removed " + plain.size() + " plaintext system snapshots");
                            }
                        }).start();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void fillHeader() {
        TextView last = (TextView) findViewById(R.id.lastCopy);
        if (newest == null) {
            last.setText(getString(R.string.sys_no_snapshot));
        } else {
            last.setText(getString(R.string.sys_last, AppUtil.prettyTs(this, newest))
                    + " · " + getString(R.string.sys_encrypted_badge));
        }
    }

    private void fillRows() {
        for (String k : SysData.KEYS) {
            int id = getResources().getIdentifier("state_" + k, "id", getPackageName());
            TextView v = (TextView) findViewById(id);
            if (v == null) continue;
            String s = state.get(k);
            if (s == null) {
                v.setText("");
                v.setTextColor(getColor(R.color.muted));
            } else if ("ok".equals(s)) {
                v.setText(getString(R.string.sys_available));
                v.setTextColor(getColor(R.color.accent));
            } else {
                v.setText(getString(R.string.sys_missing));
                v.setTextColor(getColor(R.color.warn));
            }
        }
    }

    // ------------------------------------------------------------ backup

    private void startBackup() {
        ensurePassword(new OnPassword() {
            @Override
            public void ok(char[] pw) {
                askPassword(new OnPassword() {
                    @Override
                    public void ok(char[] password) { doBackup(password); }
                });
            }
        });
    }

    private void doBackup(final char[] password) {
        Toast.makeText(this, R.string.sys_backing_up, Toast.LENGTH_SHORT).show();
        final String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
        final File cache = getCacheDir();
        bg.execute(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                String err = "";
                try {
                    RootShell.Out st = RootShell.exec(
                            SysData.stageScript(ts, cache.getAbsolutePath(), android.os.Process.myUid()), true);
                    if (!st.out.contains("DONE=1")) throw new IllegalStateException("stage");
                    Map<String, byte[]> files = readTree(new File(SysData.cacheDir(cache.getAbsolutePath(), ts)),
                            SysData.cacheDir(cache.getAbsolutePath(), ts));
                    if (files.isEmpty()) throw new IllegalStateException("empty");
                    byte[] sealed = Crypto.encrypt(SysBundle.pack(files), password);
                    File out = new File(cache, "sys-" + ts + ".nst");
                    FileOutputStream fos = new FileOutputStream(out);
                    fos.write(sealed);
                    fos.close();
                    RootShell.Out pub = RootShell.exec(
                            SysData.publishScript(out.getAbsolutePath(), ts), true);
                    ok = pub.out.contains("DONE=1");
                    if (!ok) err = "publish";
                } catch (Throwable t) {
                    err = t.getClass().getSimpleName();
                }
                RootShell.exec("rm -rf " + Engine.q(SysData.cacheDir(cache.getAbsolutePath(), ts)) + " 2>/dev/null\n", true);
                final boolean done = ok;
                final String why = err;
                AutoBackupRunner.log("sysdata sealed backup ok=" + done + " " + why);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(SysDataActivity.this,
                                done ? R.string.sys_done : R.string.sys_failed, Toast.LENGTH_LONG).show();
                        load();
                    }
                });
            }
        });
    }

    /** Every file under the staged folder, keyed by its path relative to the root. */
    private Map<String, byte[]> readTree(File dir, String root) throws Exception {
        Map<String, byte[]> out = new LinkedHashMap<>();
        File[] kids = dir.listFiles();
        if (kids == null) return out;
        for (File f : kids) {
            if (f.isDirectory()) {
                out.putAll(readTree(f, root));
            } else {
                byte[] buf = new byte[(int) f.length()];
                FileInputStream in = new FileInputStream(f);
                int read = 0;
                while (read < buf.length) {
                    int n = in.read(buf, read, buf.length - read);
                    if (n < 0) break;
                    read += n;
                }
                in.close();
                String rel = f.getAbsolutePath().substring(root.length());
                if (rel.startsWith("/")) rel = rel.substring(1);
                out.put(rel, buf);
            }
        }
        return out;
    }

    // ------------------------------------------------------------ restore

    private void askRestore(final String key) {
        if (newest == null) {
            Toast.makeText(this, R.string.sys_no_snapshot, Toast.LENGTH_SHORT).show();
            return;
        }
        String what = key == null ? getString(R.string.sys_restore_all) : labelOf(key);
        new AlertDialog.Builder(this)
                .setTitle(R.string.sys_title)
                .setMessage(getString(R.string.sys_confirm_restore, what, AppUtil.prettyTs(this, newest)))
                .setPositiveButton(R.string.restore, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        askPassword(new OnPassword() {
                            @Override
                            public void ok(char[] pw) { doRestore(key, pw); }
                        });
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private String labelOf(String key) {
        if ("sms".equals(key)) return getString(R.string.sys_sms);
        if ("calllog".equals(key)) return getString(R.string.sys_calllog);
        if ("contacts".equals(key)) return getString(R.string.sys_contacts);
        if ("wifi".equals(key)) return getString(R.string.sys_wifi);
        if ("bluetooth".equals(key)) return getString(R.string.sys_bluetooth);
        return getString(R.string.sys_settings);
    }

    private void doRestore(final String key, final char[] password) {
        final String ts = newest;
        final String what = key == null ? getString(R.string.sys_restore_all) : labelOf(key);
        Toast.makeText(this, getString(R.string.sys_decrypting), Toast.LENGTH_SHORT).show();
        final File cache = getCacheDir();
        bg.execute(new Runnable() {
            @Override
            public void run() {
                String err = "";
                int okCount = 0;
                StringBuilder bad = new StringBuilder();
                try {
                    File sealed = new File(cache, "in-" + ts + ".nst");
                    RootShell.Out f = RootShell.exec(
                            SysData.fetchScript(ts, sealed.getAbsolutePath()), true);
                    if (!f.out.contains("DONE=1")) throw new IllegalStateException("fetch");
                    byte[] raw = new byte[(int) sealed.length()];
                    FileInputStream in = new FileInputStream(sealed);
                    int read = 0;
                    while (read < raw.length) {
                        int n = in.read(raw, read, raw.length - read);
                        if (n < 0) break;
                        read += n;
                    }
                    in.close();
                    sealed.delete();
                    Map<String, byte[]> files = SysBundle.unpack(Crypto.decrypt(raw, password));
                    String stage = SysData.cacheDir(cache.getAbsolutePath(), ts);
                    for (Map.Entry<String, byte[]> e : files.entrySet()) {
                        File target = new File(stage, e.getKey());
                        File parent = target.getParentFile();
                        if (parent != null) parent.mkdirs();
                        FileOutputStream out = new FileOutputStream(target);
                        out.write(e.getValue());
                        out.close();
                    }
                    RootShell.exec("chown -R " + android.os.Process.myUid() + ":" + android.os.Process.myUid()
                            + " " + Engine.q(stage) + " 2>/dev/null || true\n", true);
                    String[] keys = key == null ? SysData.KEYS : new String[]{key};
                    for (String k : keys) {
                        if (!files.containsKey(k + "/" + "index.txt") && !hasKey(files, k)) {
                            // section not in this snapshot
                            continue;
                        }
                        RootShell.Out o = RootShell.exec(
                                SysData.applyScript(k, ts, cache.getAbsolutePath()), true);
                        if (o.ok() && o.out.contains("DONE=1")) okCount++;
                        else bad.append(k).append(' ');
                    }
                } catch (Throwable t) {
                    err = t.getClass().getSimpleName();
                }
                RootShell.exec("rm -rf " + Engine.q(SysData.cacheDir(cache.getAbsolutePath(), ts)) + " 2>/dev/null\n", true);
                final String badFinal = bad.toString().trim();
                final String errFinal = err;
                AutoBackupRunner.log("sysdata restore ok=" + okCount + " bad=" + badFinal + " err=" + errFinal);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!errFinal.isEmpty()) {
                            Toast.makeText(SysDataActivity.this, R.string.sys_pw_wrong, Toast.LENGTH_LONG).show();
                        } else if (badFinal.isEmpty()) {
                            Toast.makeText(SysDataActivity.this,
                                    getString(R.string.sys_restored, what), Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(SysDataActivity.this,
                                    getString(R.string.sys_restore_failed, badFinal), Toast.LENGTH_LONG).show();
                        }
                        load();
                    }
                });
            }
        });
    }

    private static boolean hasKey(Map<String, byte[]> files, String key) {
        for (String k : files.keySet()) if (k.startsWith(key + "/")) return true;
        return false;
    }
}
