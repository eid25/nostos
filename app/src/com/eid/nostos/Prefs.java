package com.eid.nostos;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Every setting of the app. All of it saves the moment it changes. */
public final class Prefs {

    public static final String OFF = "off";
    public static final String DAILY = "daily";
    public static final String WEEKLY = "weekly";

    private static final String FILE = "khazana";
    private static Prefs I;
    private final SharedPreferences sp;

    private Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static synchronized Prefs get(Context c) {
        if (I == null) I = new Prefs(c);
        return I;
    }

    public String lang() { return sp.getString("lang", LocaleHelper.AUTO); }

    public void lang(String v) { sp.edit().putString("lang", v).apply(); }

    public String sysSalt() { return sp.getString("sys_salt", ""); }

    public String sysVerifier() { return sp.getString("sys_verifier", ""); }

    public void setSysPassword(String saltB64, String verifier) {
        sp.edit().putString("sys_salt", saltB64).putString("sys_verifier", verifier).apply();
    }

    public boolean hasSysPassword() { return !sysVerifier().isEmpty(); }

    public String mode() { return sp.getString("mode", OFF); }
    public void mode(String v) { sp.edit().putString("mode", v).apply(); }

    public int hour() { return sp.getInt("hour", 3); }
    public int minute() { return sp.getInt("minute", 0); }

    public void time(int h, int m) {
        sp.edit().putInt("hour", h).putInt("minute", m).apply();
    }

    /** Bit 0 = Sunday ... bit 6 = Saturday. */
    public int days() { return sp.getInt("days", 0x7F); }
    public void days(int mask) { sp.edit().putInt("days", mask).apply(); }

    /** How many backups to keep per app. */
    public int keep() { return sp.getInt("keep", 3); }
    public void keep(int n) { sp.edit().putInt("keep", Math.max(1, Math.min(20, n))).apply(); }

    public String folder() { return sp.getString("folder", Engine.STORE_DIR); }

    public void folder(String f) {
        if (f == null || f.trim().isEmpty()) return;
        Engine.STORE_DIR = f.trim();
        sp.edit().putString("folder", Engine.STORE_DIR).apply();
    }

    /** Apps kept out of the automatic backup on purpose. */
    public Set<String> exceptions() {
        return new HashSet<>(sp.getStringSet("exc", new HashSet<String>()));
    }

    public boolean isException(String pkg) { return exceptions().contains(pkg); }

    public void setException(String pkg, boolean on) {
        Set<String> s = exceptions();
        if (on) s.add(pkg); else s.remove(pkg);
        sp.edit().putStringSet("exc", s).apply();
    }

    /** Per-app switch inside the automatic backup (default on). */
    public boolean autoOn(String pkg) { return sp.getBoolean("auto:" + pkg, true); }

    public void autoOn(String pkg, boolean on) { sp.edit().putBoolean("auto:" + pkg, on).apply(); }

    public long lastRun() { return sp.getLong("lastRun", 0); }
    public void lastRun(long t) { sp.edit().putLong("lastRun", t).apply(); }

    public int lastCount() { return sp.getInt("lastCount", 0); }
    public void lastCount(int n) { sp.edit().putInt("lastCount", n).apply(); }

    public boolean shouldAutoBackup(String pkg) {
        return autoOn(pkg) && !isException(pkg);
    }
}
