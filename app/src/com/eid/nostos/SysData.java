package com.eid.nostos;

/**
 * System data that is not tied to one app: messages, call log, contacts,
 * Wi-Fi networks, paired Bluetooth and the settings tables.
 *
 * The files are staged into the app cache by root, packed and encrypted here,
 * and only the sealed file ever reaches the sdcard.
 */
public final class SysData {

    public static final String DIR = "_system";

    public static final String[] KEYS = {"sms", "calllog", "contacts", "wifi", "bluetooth", "settings"};

    private SysData() {
    }

    public static String storeDir() {
        return Engine.STORE_DIR + "/" + DIR;
    }

    public static String snapshotPath(String ts) {
        return storeDir() + "/" + ts + ".nst";
    }

    /** Where root parks the plain files for the app to read. */
    public static String cacheDir(String cacheRoot, String ts) {
        return cacheRoot + "/sys/" + ts;
    }

    /** Copies the files with their -wal and -shm siblings into the app cache. */
    public static String stageScript(String ts, String cacheRoot, int appUid) {
        String c = cacheDir(cacheRoot, ts);
        StringBuilder b = new StringBuilder();
        b.append("set -u\n");
        b.append("C=").append(Engine.q(c)).append("\n");
        b.append("rm -rf \"$C\" 2>/dev/null; mkdir -p \"$C\" || { echo \"E=cache\"; exit 51; }\n");
        b.append("IDX=\"$C/index.txt\"; : > \"$IDX\"\n");
        b.append("take() {\n");
        b.append("  key=\"$1\"; src=\"$2\"\n");
        b.append("  if [ -f \"$src\" ]; then\n");
        b.append("    mkdir -p \"$C/$key\" 2>/dev/null\n");
        b.append("    cp -f \"$src\" \"$C/$key/\" 2>/dev/null || { echo \"FAIL=$key\" >> \"$IDX\"; return 0; }\n");
        b.append("    for s in -wal -shm; do [ -f \"$src$s\" ] && cp -f \"$src$s\" \"$C/$key/\" 2>/dev/null; done\n");
        b.append("    echo \"OK=$key\" >> \"$IDX\"\n");
        b.append("  else echo \"MISS=$key\" >> \"$IDX\"; fi\n");
        b.append("}\n");
        b.append("TP=/data/data/com.android.providers.telephony/databases\n");
        b.append("take sms \"$TP/mmssms.db\"\n");
        b.append("take calllog \"$TP/calllog.db\"\n");
        b.append("take contacts \"/data/data/com.android.providers.contacts/databases/contacts2.db\"\n");
        b.append("if [ -f /data/misc/apexdata/com.android.wifi/WifiConfigStore.xml ]; then take wifi /data/misc/apexdata/com.android.wifi/WifiConfigStore.xml; ");
        b.append("elif [ -f /data/misc/wifi/WifiConfigStore.xml ]; then take wifi /data/misc/wifi/WifiConfigStore.xml; else echo \"MISS=wifi\" >> \"$IDX\"; fi\n");
        b.append("if [ -f /data/misc/bluedroid/bt_config.conf ]; then take bluetooth /data/misc/bluedroid/bt_config.conf; ");
        b.append("elif [ -f /data/misc/bluedroid/bt_config.xml ]; then take bluetooth /data/misc/bluedroid/bt_config.xml; else echo \"MISS=bluetooth\" >> \"$IDX\"; fi\n");
        b.append("mkdir -p \"$C/settings\" 2>/dev/null\n");
        b.append("settings list system > \"$C/settings/system.txt\" 2>/dev/null && echo \"OK=settings\" >> \"$IDX\" || echo \"MISS=settings\" >> \"$IDX\"\n");
        b.append("settings list secure > \"$C/settings/secure.txt\" 2>/dev/null\n");
        b.append("settings list global > \"$C/settings/global.txt\" 2>/dev/null\n");
        b.append("chown -R ").append(appUid).append(":").append(appUid).append(" \"$C\" 2>/dev/null || true\n");
        b.append("chmod -R u+rwX \"$C\" 2>/dev/null || true\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** Puts one section from the decrypted cache back on the device. */
    public static String applyScript(String key, String ts, String cacheRoot) {
        String c = cacheDir(cacheRoot, ts);
        StringBuilder b = new StringBuilder();
        b.append("set -u\n");
        b.append("C=").append(Engine.q(c)).append("\n");
        b.append("K=").append(Engine.q(key)).append("\n");
        b.append("SRC=\"$C/$K\"\n");
        b.append("[ -d \"$SRC\" ] || { echo \"E=no_section\"; exit 52; }\n");
        b.append("stop_provider() {\n");
        b.append("  case \"$1\" in\n");
        b.append("    sms|calllog) am force-stop com.android.providers.telephony >/dev/null 2>&1 || true ;;\n");
        b.append("    contacts) am force-stop com.android.providers.contacts >/dev/null 2>&1 || true ;;\n");
        b.append("    wifi) svc wifi disable >/dev/null 2>&1 || true ;;\n");
        b.append("    bluetooth) svc bluetooth disable >/dev/null 2>&1 || true ;;\n");
        b.append("  esac\n");
        b.append("}\n");
        b.append("start_again() {\n");
        b.append("  case \"$1\" in\n");
        b.append("    wifi) svc wifi enable >/dev/null 2>&1 || true ;;\n");
        b.append("    bluetooth) svc bluetooth enable >/dev/null 2>&1 || true ;;\n");
        b.append("  esac\n");
        b.append("}\n");
        b.append("put_file() {\n");
        b.append("  S=\"$1\"; T=\"$2\"\n");
        b.append("  [ -f \"$S\" ] || return 0\n");
        b.append("  OWNER=\"$(stat -c '%u:%g' \"$T\" 2>/dev/null || echo 1000:1000)\"\n");
        b.append("  MODE=\"$(stat -c '%a' \"$T\" 2>/dev/null || echo 660)\"\n");
        b.append("  CTX=\"$(ls -Zd \"$T\" 2>/dev/null | grep -o 'u:object_r:[A-Za-z0-9_:,]*' | head -1)\"\n");
        b.append("  cp -f \"$S\" \"$T\" 2>/dev/null || { echo \"E=copy:$T\"; return 1; }\n");
        b.append("  chown \"$OWNER\" \"$T\" 2>/dev/null || true\n");
        b.append("  chmod \"$MODE\" \"$T\" 2>/dev/null || true\n");
        b.append("  if [ -n \"${CTX:-}\" ]; then chcon \"$CTX\" \"$T\" 2>/dev/null || restorecon \"$T\" >/dev/null 2>&1 || true; fi\n");
        b.append("  echo \"PUT=$T\"\n");
        b.append("}\n");
        b.append("case \"$K\" in\n");
        b.append("  sms|calllog)\n");
        b.append("    stop_provider \"$K\"\n");
        b.append("    T=/data/data/com.android.providers.telephony/databases\n");
        b.append("    for f in \"$SRC\"/*; do put_file \"$f\" \"$T/$(basename \"$f\")\"; done\n");
        b.append("    ;;\n");
        b.append("  contacts)\n");
        b.append("    stop_provider contacts\n");
        b.append("    T=/data/data/com.android.providers.contacts/databases\n");
        b.append("    for f in \"$SRC\"/*; do put_file \"$f\" \"$T/$(basename \"$f\")\"; done\n");
        b.append("    ;;\n");
        b.append("  wifi)\n");
        b.append("    stop_provider wifi\n");
        b.append("    for f in \"$SRC\"/*; do\n");
        b.append("      put_file \"$f\" /data/misc/apexdata/com.android.wifi/$(basename \"$f\") || put_file \"$f\" /data/misc/wifi/$(basename \"$f\")\n");
        b.append("    done\n");
        b.append("    start_again wifi\n");
        b.append("    ;;\n");
        b.append("  bluetooth)\n");
        b.append("    stop_provider bluetooth\n");
        b.append("    for f in \"$SRC\"/*; do put_file \"$f\" /data/misc/bluedroid/$(basename \"$f\"); done\n");
        b.append("    start_again bluetooth\n");
        b.append("    ;;\n");
        b.append("  settings)\n");
        b.append("    for ns in system secure global; do\n");
        b.append("      F=\"$SRC/$ns.txt\"\n");
        b.append("      [ -f \"$F\" ] || continue\n");
        b.append("      while IFS= read -r line; do\n");
        b.append("        key=$(echo \"$line\" | sed -n 's/^\\([A-Za-z0-9_.]*\\)=.*/\\1/p')\n");
        b.append("        val=$(echo \"$line\" | sed -n 's/^[A-Za-z0-9_.]*=\\(.*\\)/\\1/p')\n");
        b.append("        [ -n \"$key\" ] && settings put \"$ns\" \"$key\" \"$val\" >/dev/null 2>&1 || true\n");
        b.append("      done < \"$F\"\n");
        b.append("      echo \"PUT_NS=$ns\"\n");
        b.append("    done\n");
        b.append("    ;;\n");
        b.append("  *) echo \"E=unknown_key\"; exit 53 ;;\n");
        b.append("esac\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** Moves the sealed file out of the app cache into the store, and lists snapshots. */
    public static String publishScript(String cacheFile, String ts) {
        StringBuilder b = new StringBuilder();
        b.append("mkdir -p ").append(Engine.q(storeDir())).append(" 2>/dev/null\n");
        b.append("cp -f ").append(Engine.q(cacheFile)).append(" ").append(Engine.q(snapshotPath(ts)));
        b.append(" && chmod 600 ").append(Engine.q(snapshotPath(ts))).append(" && echo \"DONE=1\"\n");
        return b.toString();
    }

    /** Copies a sealed snapshot into the app cache so it can be decrypted here. */
    public static String fetchScript(String ts, String cacheFile) {
        StringBuilder b = new StringBuilder();
        b.append("cp -f ").append(Engine.q(snapshotPath(ts))).append(" ").append(Engine.q(cacheFile));
        b.append(" && chmod 600 ").append(Engine.q(cacheFile)).append(" && echo \"DONE=1\"\n");
        return b.toString();
    }

    /** Old, unencrypted snapshot folders left by an earlier version. */
    public static String listPlainScript() {
        return "ls -1d " + Engine.q(storeDir()) + "/*/ 2>/dev/null | sed 's:/$::'\n";
    }

    public static String deletePlainScript(String ts) {
        return "rm -rf " + Engine.q(storeDir() + "/" + ts) + " && echo \"DONE=1\"\n";
    }

    public static String listSnapshotsScript() {
        return "ls -1 " + Engine.q(storeDir()) + " 2>/dev/null | grep '.nst$' | sort -r\n";
    }
}
