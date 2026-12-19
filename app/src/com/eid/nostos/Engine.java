package com.eid.nostos;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the root shell scripts and parses their output.
 * Pure Java on purpose: a host-side test runs these exact scripts against a fake tree.
 */
public final class Engine {

    public static String DATA_DIR = "/data/user/0";
    public static String DATA_DE_DIR = "/data/user_de/0";
    public static String DATA_ALT_DIR = "/data/data";
    public static String STORE_DIR = "/sdcard/Nostos";
    public static String LOG_FILE = "/sdcard/Nostos/log.txt";

    private Engine() {
    }

    public static String q(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    public static String backupDest(String pkg, String ts) {
        return STORE_DIR + "/" + pkg + "/" + ts;
    }

    public static String probeScript() {
        StringBuilder b = new StringBuilder();
        b.append("echo \"UID=$(id -u 2>/dev/null)\"\n");
        b.append("echo \"DIRS=$(ls -1 ").append(DATA_DIR).append(" 2>/dev/null | wc -l)\"\n");
        b.append("echo \"SDK=$(getprop ro.build.version.sdk)\"\n");
        b.append("echo \"REL=$(getprop ro.build.version.release)\"\n");
        b.append("echo \"DEV=$(getprop ro.product.device)\"\n");
        b.append("echo \"TAR=$(command -v tar)\"\n");
        b.append("echo \"GZ=$(command -v gzip)\"\n");
        b.append("echo \"B64=$(command -v base64)\"\n");
        b.append("echo \"RC=$(command -v restorecon)\"\n");
        b.append("echo \"CHCON=$(command -v chcon)\"\n");
        b.append("echo \"DATA_FREE=$(df -k /data 2>/dev/null | tail -1 | awk '{print $4}')\"\n");
        b.append("echo \"SD_FREE=$(df -k ").append(q(STORE_DIR)).append(" 2>/dev/null | tail -1 | awk '{print $4}')\"\n");
        b.append("echo \"PROBE=1\"\n");
        return b.toString();
    }

    public static String backupScript(String pkg, String ts) {
        String dest = backupDest(pkg, ts);
        StringBuilder b = new StringBuilder();
        b.append("set -u\n");
        b.append("PKG=").append(q(pkg)).append("\n");
        b.append("DEST=").append(q(dest)).append("\n");
        b.append("command -v tar >/dev/null 2>&1 || { echo \"E=no_tar\"; exit 15; }\n");
        b.append("command -v gzip >/dev/null 2>&1 || { echo \"E=no_gzip\"; exit 16; }\n");
        b.append("mkdir -p \"$DEST/apks\" || { echo \"E=mkdir\"; exit 11; }\n");
        b.append("CP=$(dumpsys package \"$PKG\" 2>/dev/null | sed -n 's/^ *codePath=//p' | head -1)\n");
        b.append("if [ -n \"${CP:-}\" ]; then\n");
        b.append("  echo \"APKSRC=codePath\"\n");
        b.append("  if [ -d \"$CP\" ]; then ls -1 \"$CP\"/*.apk 2>/dev/null > \"$DEST/apkpaths.txt\"; else echo \"$CP\" > \"$DEST/apkpaths.txt\"; fi\n");
        b.append("fi\n");
        b.append("if [ ! -s \"$DEST/apkpaths.txt\" ]; then\n");
        b.append("  echo \"APKSRC=pm\"\n");
        b.append("  APKS=$(pm path \"$PKG\" 2>/dev/null)\n");
        b.append("  if [ -z \"${APKS:-}\" ]; then APKS=$(cmd package path \"$PKG\" 2>/dev/null); fi\n");
        b.append("  if [ -n \"${APKS:-}\" ]; then printf '%s\\n' \"$APKS\" | sed 's/^package://' > \"$DEST/apkpaths.txt\"; fi\n");
        b.append("fi\n");
        b.append("if [ ! -s \"$DEST/apkpaths.txt\" ]; then echo \"E=no_apk_path\"; exit 12; fi\n");
        b.append("cp -f \"$DEST/apkpaths.txt\" \"$DEST/apkpaths2.txt\"\n");
        b.append("N=0\n");
        b.append("while IFS= read -r p; do\n");
        b.append("  if [ -n \"$p\" ] && [ -f \"$p\" ]; then\n");
        b.append("    if cp -f \"$p\" \"$DEST/apks/$(basename \"$p\")\" 2>/dev/null; then N=$((N+1)); fi\n");
        b.append("  fi\n");
        b.append("done < \"$DEST/apkpaths2.txt\"\n");
        b.append("rm -f \"$DEST/apkpaths2.txt\"\n");
        b.append("echo \"NAPKS=$N\"\n");
        b.append("if [ \"$N\" -eq 0 ]; then echo \"W=no_apk_copied\"; fi\n");
        b.append("dumpsys package \"$PKG\" > \"$DEST/dumpsys.txt\" 2>/dev/null || true\n");
        b.append("PERMS=$(sed -n 's/^ *\\(android\\.permission\\.[A-Za-z0-9_.]*\\): granted=true.*$/\\1/p' \"$DEST/dumpsys.txt\" 2>/dev/null | sort -u | tr '\\n' ',')\n");
        b.append("echo \"PERMS=$PERMS\"\n");
        b.append("D=\"").append(DATA_DIR).append("/$PKG\"\n");
        b.append("if [ -d \"$D\" ]; then\n");
        b.append("  echo \"UIDGID=$(stat -c '%u:%g' \"$D\" 2>/dev/null)\"\n");
        b.append("  echo \"MODE=$(stat -c '%a' \"$D\" 2>/dev/null)\"\n");
        b.append("  echo \"CTX=$(ls -Zd \"$D\" 2>/dev/null | grep -o 'u:object_r:[A-Za-z0-9_:,]*' | head -1)\"\n");
        b.append("  SIZEKB=$(du -sk \"$D\" 2>/dev/null | cut -f1)\n");
        b.append("  echo \"FILES=$(find \"$D\" 2>/dev/null | wc -l)\"").append("\n");
        b.append("  echo \"SIZEKB=${SIZEKB:-0}\"\n");
        b.append("  FREE=$(df -k \"$DEST\" 2>/dev/null | tail -1 | awk '{print $4}')\n");
        b.append("  if [ -n \"${FREE:-}\" ] && [ \"${SIZEKB:-0}\" -gt 0 ] && [ \"$FREE\" -lt $((SIZEKB + 4096)) ]; then\n");
        b.append("    echo \"E=no_space:free=${FREE}kb need=${SIZEKB}kb\"; exit 17\n");
        b.append("  fi\n");
        b.append("  DU=$(stat -c %u \"$D\" 2>/dev/null)\n");
        b.append("  if [ -n \"${DU:-}\" ] && [ \"$DU\" -ge 10000 ]; then am force-stop \"$PKG\" >/dev/null 2>&1 || true; echo \"STOPPED=1\"; fi\n");
        b.append("  tar -cf \"$DEST/data.tar\" -C ").append(q(DATA_DIR)).append(" \"$PKG\" 2>/dev/null || { echo \"E=tar_data\"; exit 13; }\n");
        b.append("  gzip -1 -f \"$DEST/data.tar\" 2>/dev/null || { echo \"E=gzip_data\"; exit 14; }\n");
        b.append("  echo \"DATA=1\"\n");
        b.append("else echo \"DATA=0\"; fi\n");
        b.append("DE=\"").append(DATA_DE_DIR).append("/$PKG\"\n");
        b.append("if [ -d \"$DE\" ]; then\n");
        b.append("  if tar -cf \"$DEST/user_de.tar\" -C ").append(q(DATA_DE_DIR)).append(" \"$PKG\" 2>/dev/null && gzip -1 -f \"$DEST/user_de.tar\" 2>/dev/null; then echo \"USERDE=1\"; else echo \"USERDE=0\"; fi\n");
        b.append("else echo \"USERDE=0\"; fi\n");
        b.append("ALTD=\"").append(DATA_ALT_DIR).append("/$PKG\"\n");
        b.append("ALTSAME=$(readlink -f ").append(q(DATA_ALT_DIR)).append(" 2>/dev/null)\n");
        b.append("MAINSAME=$(readlink -f ").append(q(DATA_DIR)).append(" 2>/dev/null)\n");
        b.append("if [ -d \"$ALTD\" ] && [ ! -L \"$ALTD\" ] && [ \"${ALTSAME:-x}\" != \"${MAINSAME:-y}\" ]; then\n");
        b.append("  if tar -cf \"$DEST/data_alt.tar\" -C ").append(q(DATA_ALT_DIR)).append(" \"$PKG\" 2>/dev/null && gzip -1 -f \"$DEST/data_alt.tar\" 2>/dev/null; then echo \"ALTDATA=1\"; else echo \"ALTDATA=0\"; fi\n");
        b.append("else echo \"ALTDATA=0\"; fi\n");
        b.append("APPOPF=\"$DEST/appops.txt\"\n");
        b.append("appops get \"$PKG\" > \"$APPOPF\" 2>/dev/null || true\n");
        b.append("echo \"APP_OPS=$(wc -l < \"$APPOPF\" 2>/dev/null)\"\n");
        b.append("WL=$(dumpsys deviceidle whitelist 2>/dev/null | grep -c \"$PKG\")\n");
        b.append("echo \"WHITELIST=${WL:-0}\"\n");
        b.append("NF=$(dumpsys package \"$PKG\" 2>/dev/null | grep -c \"android.permission.POST_NOTIFICATIONS: granted=true\")\n");
        b.append("echo \"NOTIF=${NF:-0}\"\n");
        b.append("ACCSVC=$(settings get secure enabled_accessibility_services 2>/dev/null | tr ':' '\\n' | grep \"$PKG\" | tr '\\n' ':' | sed 's/:$//')\n");
        b.append("echo \"ACC_SVC=${ACCSVC:-}\"\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    public static String restoreScript(String pkg, String ts, Map<String, String> meta) {
        String src = backupDest(pkg, ts);
        String uidgid = meta.get("uidgid");
        if (uidgid == null || !uidgid.matches("[0-9]+:[0-9]+")) uidgid = "";
        String mode = meta.get("mode");
        if (mode == null || !mode.matches("[0-7]{3,4}")) mode = "771";
        String ctx = meta.get("ctx");
        if (ctx != null && !ctx.matches("[A-Za-z0-9_:,.]{5,120}")) ctx = "";
        String perms = meta.get("perms");
        String whitelist = meta.get("whitelist");
        String notif = meta.get("notif");
        String accSvc = meta.get("acc_svc");
        if (accSvc != null && !accSvc.matches("[A-Za-z0-9_.:/,-]{0,400}")) accSvc = "";
        StringBuilder b = new StringBuilder();
        b.append("set -u\n");
        b.append("PKG=").append(q(pkg)).append("\n");
        b.append("SRC=").append(q(src)).append("\n");
        b.append("SAVED_UIDGID=").append(q(uidgid)).append("\n");
        b.append("MODE=").append(q(mode)).append("\n");
        b.append("SAVED_CTX=").append(q(ctx == null ? "" : ctx)).append("\n");
        b.append("WHITELIST=").append(q(whitelist == null ? "0" : whitelist.trim())).append("\n");
        b.append("NOTIF=").append(q(notif == null ? "0" : notif.trim())).append("\n");
        b.append("ACC_SVC=").append(q(accSvc == null ? "" : accSvc)).append("\n");
        b.append("D=\"").append(DATA_DIR).append("/$PKG\"\n");
        b.append("DE=\"").append(DATA_DE_DIR).append("/$PKG\"\n");
        b.append("echo \"STEP=stop\"\n");
        b.append("am force-stop \"$PKG\" >/dev/null 2>&1 || true\n");
        b.append("CPNOW=$(dumpsys package \"$PKG\" 2>/dev/null | sed -n 's/^ *codePath=//p' | head -1)\n");
        b.append("if [ -z \"${CPNOW:-}\" ] || [ ! -e \"$CPNOW\" ]; then\n");
        b.append("  echo \"STEP=install\"\n");
        b.append("  SID=$(pm install-create -r -t --user 0 2>/dev/null | sed -n 's/.*\\[\\([0-9][0-9]*\\)\\].*/\\1/p')\n");
        b.append("  if [ -z \"${SID:-}\" ]; then SID=$(pm install-create -r -t 2>/dev/null | sed -n 's/.*\\[\\([0-9][0-9]*\\)\\].*/\\1/p'); fi\n");
        b.append("  if [ -z \"${SID:-}\" ]; then echo \"E=install_create\"; exit 21; fi\n");
        b.append("  STAGE=/data/local/tmp/khazana-inst\n");
        b.append("  rm -rf \"$STAGE\"; mkdir -p \"$STAGE\"\n");
        b.append("  for f in \"$SRC\"/apks/*.apk; do [ -f \"$f\" ] && cp -f \"$f\" \"$STAGE/$(basename \"$f\")\" && chmod 600 \"$STAGE/$(basename \"$f\")\"; done\n");
        b.append("  restorecon -R \"$STAGE\" >/dev/null 2>&1 || true\n");
        b.append("  for f in \"$STAGE\"/*.apk; do\n");
        b.append("    [ -f \"$f\" ] || continue\n");
        b.append("    b=$(basename \"$f\"); SZ=$(stat -c %s \"$f\")\n");
        b.append("    WO=$(cat \"$f\" | pm install-write -S \"$SZ\" \"$SID\" \"$b\" - 2>&1)\n");
        b.append("    case \"$WO\" in *uccess*) : ;; *)\n");
        b.append("      WO2=$(pm install-write -S \"$SZ\" \"$SID\" \"$b\" \"$f\" 2>&1)\n");
        b.append("      case \"$WO2\" in *uccess*) : ;; *) echo \"W=write_$b:$(echo \"$WO2\" | tr ' ' '_' | head -c 90)\";; esac\n");
        b.append("    ;; esac\n");
        b.append("  done\n");
        b.append("  rm -rf \"$STAGE\"\n");
        b.append("  CO=$(pm install-commit \"$SID\" 2>&1)\n");
        b.append("  case \"$CO\" in *uccess*) echo \"INSTALLED=1\";; *) echo \"E=install_commit:$(echo \"$CO\" | tr ' ' '_' | head -c 120)\"; exit 22;; esac\n");
        b.append("  CPNOW=$(dumpsys package \"$PKG\" 2>/dev/null | sed -n 's/^ *codePath=//p' | head -1)\n");
        b.append("else echo \"INSTALLED=0\"; fi\n");
        b.append("CURUID=$(dumpsys package \"$PKG\" 2>/dev/null | sed -n 's/.*userId=\\([0-9][0-9]*\\).*/\\1/p' | head -1)\n");
        b.append("if [ -z \"${CURUID:-}\" ]; then CURUID=$(pm list packages -U \"$PKG\" 2>/dev/null | sed -n 's/.*uid:\\([0-9][0-9]*\\).*/\\1/p' | head -1); fi\n");
        b.append("if [ -z \"${CURUID:-}\" ]; then CURUID=$(stat -c %u \"").append(DATA_DE_DIR).append("/$PKG\" 2>/dev/null); fi\n");
        b.append("if [ -n \"${CURUID:-}\" ]; then UIDGID=\"$CURUID:$CURUID\"; echo \"OWNER=current:$UIDGID\"; else UIDGID=\"$SAVED_UIDGID\"; echo \"OWNER=saved:$UIDGID\"; fi\n");
        b.append("if [ -z \"${UIDGID:-}\" ]; then echo \"E=no_uid\"; exit 25; fi\n");
        b.append("restore_data() {\n");
        b.append("  RDIR=\"$1\"; TARF=\"$2\"; DMODE=\"$3\"\n");
        b.append("  if [ ! -f \"$TARF\" ]; then echo \"SKIP=$RDIR\"; return 0; fi\n");
        b.append("  am force-stop \"$PKG\" >/dev/null 2>&1 || true\n");
        b.append("  LIVE=$(ls -Zd \"$RDIR\" 2>/dev/null | grep -o 'u:object_r:[A-Za-z0-9_:,]*' | head -1)\n");
        b.append("  rm -rf \"$RDIR\" || { echo \"E=rm:$RDIR\"; return 1; }\n");
        b.append("  gzip -d -c \"$TARF\" 2>/dev/null | tar -xf - -C \"$(dirname \"$RDIR\")\" 2>/dev/null\n");
        b.append("  if [ ! -d \"$RDIR\" ]; then\n");
        b.append("    echo \"E=extract_empty:$RDIR\"\n");
        b.append("    gzip -t \"$TARF\" >/dev/null 2>&1 || echo \"E=tar_corrupt:$TARF\"\n");
        b.append("    return 1\n");
        b.append("  fi\n");
        b.append("  chown -R \"$UIDGID\" \"$RDIR\" 2>/dev/null || echo \"W=chown:$RDIR\"\n");
        b.append("  find \"$RDIR\" -type d -exec chmod 0771 {} + 2>/dev/null || true\n");
        b.append("  find \"$RDIR\" -type f -exec chmod u+rw {} + 2>/dev/null || true\n");
        b.append("  chmod \"$DMODE\" \"$RDIR\" 2>/dev/null || true\n");
        b.append("  restorecon -R \"$RDIR\" >/dev/null 2>&1 || echo \"W=restorecon:$RDIR\"\n");
        b.append("  if [ -n \"${LIVE:-}\" ]; then\n");
        b.append("    find \"$RDIR\" -type d -exec chcon \"$LIVE\" {} + 2>/dev/null || true\n");
        b.append("    find \"$RDIR\" -type f -exec chcon \"$LIVE\" {} + 2>/dev/null || true\n");
        b.append("    chcon \"$LIVE\" \"$RDIR\" 2>/dev/null || echo \"W=chcon:$RDIR\"\n");
        b.append("    echo \"CTXUSE=live:$LIVE\"\n");
        b.append("  else echo \"CTXUSE=none\"; fi\n");
        b.append("  echo \"RESTORED=$RDIR\"\n");
        b.append("  return 0\n");
        b.append("}\n");
        b.append("ensure_dir() {\n");
        b.append("  PD=\"$1\"; PM=\"$2\"\n");
        b.append("  if [ ! -d \"$PD\" ]; then mkdir -p \"$PD\" 2>/dev/null || echo \"E=mkdir:$PD\"; fi\n");
        b.append("  chown \"$UIDGID\" \"$PD\" 2>/dev/null || echo \"W=chown_top:$PD\"\n");
        b.append("  chmod \"$PM\" \"$PD\" 2>/dev/null || true\n");
        b.append("  restorecon \"$PD\" >/dev/null 2>&1 || true\n");
        b.append("  echo \"ENSURED=$PD\"\n");
        b.append("}\n");
        b.append("echo \"STEP=data\"\n");
        b.append("if [ ! -f \"$SRC/data.tar.gz\" ]; then echo \"E=no_data_tar\"; exit 24; fi\n");
        b.append("restore_data \"$D\" \"$SRC/data.tar.gz\" 771 || { echo \"E=data_restore\"; exit 23; }\n");
        b.append("if [ -n \"${CPNOW:-}\" ] && [ -d \"$CPNOW/lib\" ] && [ -d \"$D\" ]; then\n");
        b.append("  rm -rf \"$D/lib\"\n");
        b.append("  ln -s \"$CPNOW/lib\" \"$D/lib\" && echo \"LIBLINK=$CPNOW/lib\"\n");
        b.append("fi\n");
        b.append("restore_data \"$DE\" \"$SRC/user_de.tar.gz\" 771 || echo \"W=user_de\"\n");
        b.append("restore_data \"").append(DATA_ALT_DIR).append("/$PKG\" \"$SRC/data_alt.tar.gz\" 771 || echo \"W=alt_data\"\n");
        b.append("echo \"STEP=verify\"\n");
        b.append("ensure_dir \"$D\" 771\n");
        b.append("ensure_dir \"$DE\" 771\n");
        b.append("OW=$(stat -c '%u:%g' \"$D\" 2>/dev/null)\n");
        b.append("MD=$(stat -c '%a' \"$D\" 2>/dev/null)\n");
        b.append("echo \"VERIFY_OWNER=$OW\"\n");
        b.append("echo \"VERIFY_MODE=$MD\"\n");
        b.append("echo \"VERIFY_CTX=$(ls -Zd \"$D\" 2>/dev/null | grep -o 'u:object_r:[A-Za-z0-9_:,]*' | head -1)\"\n");
        b.append("echo \"VERIFY_FILES=$(find \"$D\" 2>/dev/null | wc -l)\"\n");
        b.append("VF=$(find \"$D\" -type f 2>/dev/null | head -1)\n");
        b.append("echo \"VERIFY_FILE=$VF\"\n");
        b.append("if [ -n \"${VF:-}\" ]; then echo \"VERIFY_FILE_OWNER=$(stat -c '%u:%g' \"$VF\" 2>/dev/null) mode=$(stat -c '%a' \"$VF\" 2>/dev/null) ctx=$(ls -Zd \"$VF\" 2>/dev/null | grep -o 'u:object_r:[A-Za-z0-9_:,]*' | head -1)\"; fi\n");
        b.append("echo \"LS_DIR=$(ls -ldZ \"$D\" 2>/dev/null | tr ' ' '_')\"\n");
        b.append("U=${UIDGID%%:*}\n");
        b.append("SUAS=\"\"\n");
        b.append("if [ \"$(su -u $U -c 'id -u' 2>/dev/null)\" = \"$U\" ]; then SUAS=\"su -u $U -c\"; fi\n");
        b.append("if [ -z \"$SUAS\" ] && [ \"$(su $U -c 'id -u' 2>/dev/null)\" = \"$U\" ]; then SUAS=\"su $U -c\"; fi\n");
        b.append("if [ -n \"$SUAS\" ]; then\n");
        b.append("  echo \"WRITETEST_MODE=as_uid\"\n");
        b.append("  WTOUT=$($SUAS \"echo khazana > $D/.khazana_write_test && rm -f $D/.khazana_write_test\" 2>&1)\n");
        b.append("  if [ -z \"$WTOUT\" ]; then echo \"WRITETEST=ok\"; else echo \"WRITETEST=fail:$WTOUT\"; echo \"E=write_denied:$WTOUT\"; exit 26; fi\n");
        b.append("else\n");
        b.append("  echo \"WRITETEST_MODE=soft\"\n");
        b.append("  if echo khazana > \"$D/.khazana_write_test\" 2>/dev/null; then\n");
        b.append("    chown \"$UIDGID\" \"$D/.khazana_write_test\" 2>/dev/null\n");
        b.append("    echo \"WRITETEST=soft_ok\"\n");
        b.append("    rm -f \"$D/.khazana_write_test\"\n");
        b.append("  else echo \"WRITETEST=soft_fail\"; echo \"E=write_denied:root_cannot_write\"; exit 26; fi\n");
        b.append("  echo \"W=writetest_unavailable\"\n");
        b.append("fi\n");
        b.append("if [ \"$OW\" != \"$UIDGID\" ]; then echo \"W=owner_mismatch:$OW\"; fi\n");
        b.append("echo \"STEP=perms\"\n");
        if (perms != null && !perms.trim().isEmpty()) {
            for (String p : perms.split(",")) {
                String t = p.trim();
                if (!t.matches("android\\.permission\\.[A-Za-z0-9_.]+")) continue;
                b.append("pm grant \"$PKG\" ").append(q(t)).append(" >/dev/null 2>&1 || true\n");
            }
        }
        b.append("echo \"STEP=extra_perms\"\n");
        b.append("if [ -f \"$SRC/appops.txt\" ]; then\n");
        b.append("  while IFS= read -r line; do\n");
        b.append("    OP=$(echo \"$line\" | sed -n 's/^\\([A-Za-z0-9_:]*\\):.*/\\1/p')\n");
        b.append("    MD=$(echo \"$line\" | sed -n 's/^[A-Za-z0-9_:]*: \\(.*\\)/\\1/p')\n");
        b.append("    [ -n \"$OP\" ] && [ -n \"$MD\" ] && appops set \"$PKG\" \"$OP\" \"$MD\" >/dev/null 2>&1 || true\n");
        b.append("  done < \"$SRC/appops.txt\"\n");
        b.append("  echo \"APP_OPS=restored\"\n");
        b.append("fi\n");
        b.append("if [ \"${WHITELIST:-0}\" = \"1\" ]; then dumpsys deviceidle whitelist +\"$PKG\" >/dev/null 2>&1 && echo \"WHITELIST=restored\" || echo \"W=whitelist\"; fi\n");
        b.append("if [ \"${NOTIF:-0}\" = \"1\" ]; then pm grant \"$PKG\" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true; fi\n");
        b.append("if [ -n \"${ACC_SVC:-}\" ]; then\n");
        b.append("  CUR=$(settings get secure enabled_accessibility_services 2>/dev/null)\n");
        b.append("  case \"$CUR\" in\n");
        b.append("    *\"$ACC_SVC\"*) : ;;\n");
        b.append("    *) if [ -z \"$CUR\" ] || [ \"$CUR\" = \"null\" ]; then settings put secure enabled_accessibility_services \"$ACC_SVC\" >/dev/null 2>&1 || true; else settings put secure enabled_accessibility_services \"$CUR:$ACC_SVC\" >/dev/null 2>&1 || true; fi ;;\n");
        b.append("  esac\n");
        b.append("  echo \"ACC=restored\"\n");
        b.append("fi\n");
        b.append("am force-stop \"$PKG\" >/dev/null 2>&1 || true\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    public static String deleteScript(String pkg, String ts) {
        return "rm -rf " + q(backupDest(pkg, ts)) + " && echo \"DONE=1\"\n";
    }

    /** pkg|sizeKb for every app data dir. */
    /** pkg|sizeKb for every app: /data/user/0 plus /data/user_de/0, added together. */
    public static String sizesScript() {
        StringBuilder b = new StringBuilder();
        b.append("for d in ").append(DATA_DIR).append("/*; do\n");
        b.append("  [ -d \"$d\" ] || continue\n");
        b.append("  n=${d##*/}\n");
        b.append("  a=$(du -sk \"$d\" 2>/dev/null | cut -f1)\n");
        b.append("  b=0\n");
        b.append("  if [ -d \"").append(DATA_DE_DIR).append("/$n\" ]; then b=$(du -sk \"").append(DATA_DE_DIR).append("/$n\" 2>/dev/null | cut -f1); fi\n");
        b.append("  echo \"$n|$(( ${a:-0} + ${b:-0} ))\"\n");
        b.append("done\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** pkg|sizeKb of the newest backup of each app, measured from the archive files. */
    public static String backupSizesScript() {
        StringBuilder b = new StringBuilder();
        b.append("for p in ").append(q(STORE_DIR)).append("/*; do\n");
        b.append("  [ -d \"$p\" ] || continue\n");
        b.append("  n=${p##*/}\n");
        b.append("  case \"$n\" in _system|diag*) continue;; esac\n");
        b.append("  newest=$(ls -1 \"$p\" 2>/dev/null | sort -r | head -1)\n");
        b.append("  [ -n \"${newest:-}\" ] || continue\n");
        b.append("  [ -f \"$p/$newest/meta.txt\" ] || continue\n");
        b.append("  s=0\n");
        b.append("  for f in \"$p/$newest/data.tar.gz\" \"$p/$newest/user_de.tar.gz\"; do\n");
        b.append("    if [ -f \"$f\" ]; then k=$(du -k \"$f\" 2>/dev/null | cut -f1); s=$(( s + ${k:-0} )); fi\n");
        b.append("  done\n");
        b.append("  echo \"$n|$s\"\n");
        b.append("done\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** One line per finished backup: pkg/ts. A dir only counts once meta.txt is there. */
    public static String listBackupsScript() {
        StringBuilder b = new StringBuilder();
        b.append("for d in ").append(q(STORE_DIR)).append("/*/*; do\n");
        b.append("  [ -d \"$d\" ] || continue\n");
        b.append("  if [ -f \"$d/meta.txt\" ]; then echo \"${d#").append(STORE_DIR).append("/}\"; fi\n");
        b.append("done\n");
        return b.toString();
    }

    /** META|pkg|label|sizekb for every backup that has a meta.txt (latest wins). */
    public static String metaIndexScript() {
        StringBuilder b = new StringBuilder();
        b.append("for f in ").append(q(STORE_DIR)).append("/*/*/meta.txt; do\n");
        b.append("  [ -f \"$f\" ] || continue\n");
        b.append("  p=${f#").append(STORE_DIR).append("/}\n");
        b.append("  p=${p%%/*}\n");
        b.append("  l=$(sed -n 's/^label=//p' \"$f\" | head -1)\n");
        b.append("  s=$(sed -n 's/^sizekb=//p' \"$f\" | head -1)\n");
        b.append("  echo \"META|$p|$l|$s\"\n");
        b.append("done\n");
        return b.toString();
    }

    /** META|pkg|label|sizekb for every backup that has a meta.txt. */
    public static String writeFileScript(String path, String text) {
        String b64 = b64(text);
        return "mkdir -p \"$(dirname " + q(path) + ")\" 2>/dev/null; "
                + "printf '%s' " + q(b64) + " | base64 -d > " + q(path) + " && chmod 644 " + q(path) + " && echo \"DONE=1\"\n";
    }

    public static String readFileScript(String path) {
        return "cat " + q(path) + " 2>/dev/null\n";
    }

    public static String appendLogScript(String line) {
        String b64 = b64(line + "\n");
        StringBuilder b = new StringBuilder();
        b.append("mkdir -p ").append(q(STORE_DIR)).append(" 2>/dev/null; ");
        b.append("[ -f ").append(q(LOG_FILE)).append(" ] && [ $(wc -c < ").append(q(LOG_FILE)).append(") -gt 524288 ] && mv ").append(q(LOG_FILE)).append(" ").append(q(LOG_FILE + ".1")).append(" 2>/dev/null; ");
        b.append("printf '%s' ").append(q(b64)).append(" | base64 -d >> ").append(q(LOG_FILE)).append(" && echo \"DONE=1\"\n");
        return b.toString();
    }

    public static String readLogScript() {
        return "tail -n 300 " + q(LOG_FILE) + " 2>/dev/null\n";
    }

    public static String exportScript(String pkg, String ts, String cacheDir, int appUid) {
        StringBuilder b = new StringBuilder();
        b.append("set -u\n");
        b.append("C=").append(q(cacheDir)).append("\n");
        b.append("OUT=\"$C/export.tar.gz\"\n");
        b.append("rm -f \"$C/export.tar\" \"$OUT\" 2>/dev/null\n");
        b.append("tar -cf \"$C/export.tar\" -C ").append(q(STORE_DIR)).append(" ").append(q(pkg + "/" + ts)).append(" 2>/dev/null || { echo \"E=tar\"; exit 31; }\n");
        b.append("gzip -1 -f \"$C/export.tar\" 2>/dev/null || { echo \"E=gzip\"; exit 32; }\n");
        b.append("chmod 600 \"$OUT\" 2>/dev/null || true\n");
        b.append("chown ").append(appUid).append(":").append(appUid).append(" \"$OUT\" 2>/dev/null || echo \"W=chown_cache\"\n");
        b.append("echo \"OUT=$OUT\"\n");
        b.append("echo \"SIZE=$(stat -c %s \"$OUT\" 2>/dev/null)\"\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    public static String importScript(String cacheDir) {
        StringBuilder b = new StringBuilder();
        b.append("set -u\n");
        b.append("C=").append(q(cacheDir)).append("\n");
        b.append("IN=\"$C/import.tar.gz\"\n");
        b.append("[ -f \"$IN\" ] || { echo \"E=no_input\"; exit 41; }\n");
        b.append("mkdir -p ").append(q(STORE_DIR)).append(" || { echo \"E=mkdir\"; exit 42; }\n");
        b.append("gzip -d -c \"$IN\" | tar -xf - -C ").append(q(STORE_DIR)).append(" 2>/dev/null || { echo \"E=extract\"; exit 43; }\n");
        b.append("chmod -R 0775 ").append(q(STORE_DIR)).append(" 2>/dev/null || true\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** Crash diagnostics for one package, saved under the store dir. */
    public static String diagScript(String pkg, String ts) {
        String out = STORE_DIR + "/diag-" + pkg + "-" + ts + ".txt";
        StringBuilder b = new StringBuilder();
        b.append("OUT=").append(q(out)).append("\n");
        b.append("mkdir -p ").append(q(STORE_DIR)).append(" 2>/dev/null\n");
        b.append("{\n");
        b.append("  echo \"== package: ").append(pkg).append("\"\n");
        b.append("  echo \"== when: $(date)\"\n");
        b.append("  echo \"== crash buffer entries mentioning the package:\"\n");
        b.append("  logcat -d -b crash -t 4000 2>/dev/null | grep -B 4 -A 80 ").append(q(pkg)).append(" | head -500\n");
        b.append("  echo \"\"\n");
        b.append("  echo \"== recent main-buffer lines mentioning the package:\"\n");
        b.append("  logcat -d -t 3000 2>/dev/null | grep -i ").append(q(pkg)).append(" | tail -150\n");
        b.append("} > \"$OUT\" 2>&1\n");
        b.append("chmod 644 \"$OUT\" 2>/dev/null\n");
        b.append("echo \"OUT=$OUT\"\n");
        b.append("echo \"SIZE=$(wc -c < \"$OUT\" 2>/dev/null)\"\n");
        b.append("echo \"HASCRASH=$(grep -c -i 'FATAL EXCEPTION\\|beginning of crash\\|ANR in' \"$OUT\" 2>/dev/null)\"\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** Crash diagnostics for one package, saved under the store dir. */
    public static String b64(String s) {
        try {
            return java.util.Base64.getEncoder().encodeToString(s.getBytes("UTF-8"));
        } catch (Exception e) {
            return "";
        }
    }

    public static Map<String, String> parseKeyValues(String out) {
        Map<String, String> m = new LinkedHashMap<>();
        if (out == null) return m;
        for (String line : out.split("\n")) {
            int i = line.indexOf('=');
            if (i <= 0) continue;
            String k = line.substring(0, i).trim();
            String v = line.substring(i + 1).trim();
            if (!k.isEmpty()) m.put(k, v);
        }
        return m;
    }

    public static Map<String, String> parseMeta(String text) {
        Map<String, String> m = new LinkedHashMap<>();
        if (text == null) return m;
        for (String line : text.split("\n")) {
            int i = line.indexOf('=');
            if (i <= 0) continue;
            m.put(line.substring(0, i).trim(), line.substring(i + 1).trim());
        }
        return m;
    }

    public static List<String> failures(String out) {
        List<String> list = new ArrayList<>();
        if (out == null) return list;
        for (String line : out.split("\n")) {
            if (line.startsWith("E=") || line.startsWith("W=")) list.add(line);
        }
        return list;
    }

    /** Installed versionCode, or empty when the package is gone. */
    public static String versionScript(String pkg) {
        return "dumpsys package " + q(pkg) + " 2>/dev/null | sed -n 's/^ *versionCode=//p' | head -1\n";
    }

    /** touch or remove a marker file inside one backup dir. */
    public static String markerScript(String pkg, String ts, String marker, boolean on) {
        String f = backupDest(pkg, ts) + "/" + marker;
        if (on) return "mkdir -p " + q(backupDest(pkg, ts)) + " 2>/dev/null; : > " + q(f) + " && echo \"DONE=1\"\n";
        return "rm -f " + q(f) + " && echo \"DONE=1\"\n";
    }

    /**
     * Keep the newest `keep` backups of one package. Backups carrying a PINNED or
     * PREUPDATE marker are never deleted. Prints DEL=<ts> per removed backup.
     */
    public static String pruneScript(String pkg, int keep) {
        StringBuilder b = new StringBuilder();
        String dir = STORE_DIR + "/" + pkg;
        b.append("PKGDIR=").append(q(dir)).append("\n");
        b.append("[ -d \"$PKGDIR\" ] || exit 0\n");
        b.append("n=0\n");
        b.append("for d in $(ls -1 \"$PKGDIR\" | sort -r); do\n");
        b.append("  p=\"$PKGDIR/$d\"\n");
        b.append("  [ -f \"$p/meta.txt\" ] || continue\n");
        b.append("  n=$((n+1))\n");
        b.append("  if [ \"$n\" -le ").append(keep).append(" ]; then continue; fi\n");
        b.append("  if [ -f \"$p/PINNED\" ] || [ -f \"$p/PREUPDATE\" ]; then continue; fi\n");
        b.append("  rm -rf \"$p\" && echo \"DEL=$d\"\n");
        b.append("done\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** PIN=ts / PRE=ts for the backups of one package that carry a marker. */
    public static String markersScript(String pkg) {
        StringBuilder b = new StringBuilder();
        String dir = STORE_DIR + "/" + pkg;
        b.append("for d in ").append(q(dir)).append("/*; do\n");
        b.append("  [ -d \"$d\" ] || continue\n");
        b.append("  n=${d##*/}\n");
        b.append("  [ -f \"$d/PINNED\" ] && echo \"PIN=$n\"\n");
        b.append("  [ -f \"$d/PREUPDATE\" ] && echo \"PRE=$n\"\n");
        b.append("  [ -f \"$d/PRERESTORE\" ] && echo \"RST=$n\"\n");
        b.append("  [ -f \"$d/CORRUPT\" ] && echo \"CRPT=$n\"\n");
        b.append("done\n");
        return b.toString();
    }

    /** Paths inside one backup's data archive (first 3000), without the package prefix. */
    public static String listEntriesScript(String pkg, String ts) {
        String dir = backupDest(pkg, ts);
        StringBuilder b = new StringBuilder();
        b.append("D=").append(q(dir)).append("\n");
        b.append("[ -f \"$D/data.tar.gz\" ] || { echo \"E=no_data\"; exit 31; }\n");
        b.append("gzip -dc \"$D/data.tar.gz\" 2>/dev/null | tar -tf - 2>/dev/null | head -3000 | sed \"s|^").append(pkg).append("/||\"\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /**
     * Put one file or folder from a backup back into the app's data dir.
     * relPath is relative to the app data dir, as printed by listEntriesScript.
     */
    public static String extractOneScript(String pkg, String ts, String relPath, Map<String, String> meta) {
        String dir = backupDest(pkg, ts);
        String uidgid = meta.get("uidgid");
        String ctx = meta.get("ctx");
        StringBuilder b = new StringBuilder();
        b.append("set -u\n");
        b.append("PKG=").append(q(pkg)).append("\n");
        b.append("D=").append(q(dir)).append("\n");
        b.append("REL=").append(q(relPath)).append("\n");
        b.append("T=/data/local/tmp/nostos-one\n");
        b.append("rm -rf \"$T\"; mkdir -p \"$T\" || { echo \"E=tmp\"; exit 32; }\n");
        b.append("gzip -dc \"$D/data.tar.gz\" | tar -xf - -C \"$T\" \"$PKG/$REL\" 2>/dev/null || { echo \"E=extract\"; exit 33; }\n");
        b.append("SRC=\"$T/$PKG/$REL\"\n");
        b.append("[ -e \"$SRC\" ] || { echo \"E=missing\"; exit 34; }\n");
        b.append("am force-stop \"$PKG\" >/dev/null 2>&1 || true\n");
        b.append("DEST=\"/data/user/0/$PKG/$REL\"\n");
        b.append("PARENT=$(dirname \"$DEST\")\n");
        b.append("mkdir -p \"$PARENT\" 2>/dev/null || true\n");
        b.append("rm -rf \"$DEST\" 2>/dev/null || true\n");
        b.append("cp -a \"$SRC\" \"$DEST\" || { echo \"E=copy\"; exit 35; }\n");
        if (uidgid != null && !uidgid.isEmpty()) {
            b.append("chown -R ").append(q(uidgid)).append(" \"$DEST\" 2>/dev/null || true\n");
        }
        b.append("chmod -R u+rwX \"$DEST\" 2>/dev/null || true\n");
        if (ctx != null && !ctx.isEmpty()) {
            b.append("chcon -R ").append(q(ctx)).append(" \"$DEST\" 2>/dev/null || true\n");
        }
        b.append("rm -rf \"$T\" 2>/dev/null || true\n");
        b.append("echo \"RESTORED=$REL\"\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** SHA256 of the archive files of one backup, printed as SHA_DATA / SHA_USERDE. */
    public static String hashScript(String pkg, String ts) {
        String dir = backupDest(pkg, ts);
        StringBuilder b = new StringBuilder();
        b.append("D=").append(q(dir)).append("\n");
        b.append("if [ -f \"$D/data.tar.gz\" ]; then echo \"SHA_DATA=$(sha256sum \"$D/data.tar.gz\" 2>/dev/null | cut -d' ' -f1)\"; fi\n");
        b.append("if [ -f \"$D/user_de.tar.gz\" ]; then echo \"SHA_USERDE=$(sha256sum \"$D/user_de.tar.gz\" 2>/dev/null | cut -d' ' -f1)\"; fi\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /**
     * Re-hashes a backup and compares with what meta.txt recorded.
     * Prints VERIFY=ok, VERIFY=bad or VERIFY=nosha, and drops or clears the CORRUPT marker.
     */
    public static String verifyScript(String pkg, String ts, Map<String, String> meta) {
        String dir = backupDest(pkg, ts);
        String want = meta.get("sha_data");
        StringBuilder b = new StringBuilder();
        b.append("D=").append(q(dir)).append("\n");
        b.append("WANT=").append(q(want == null ? "" : want.trim())).append("\n");
        b.append("[ -f \"$D/data.tar.gz\" ] || { echo \"VERIFY=missing\"; echo \"DONE=1\"; exit 0; }\n");
        b.append("GOT=$(sha256sum \"$D/data.tar.gz\" 2>/dev/null | cut -d' ' -f1)\n");
        b.append("if [ -z \"$WANT\" ]; then echo \"VERIFY=nosha\"; exit 0; fi\n");
        b.append("if [ \"$GOT\" = \"$WANT\" ]; then rm -f \"$D/CORRUPT\" 2>/dev/null; echo \"VERIFY=ok\"; else : > \"$D/CORRUPT\"; echo \"VERIFY=bad\"; fi\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** Verifies the newest `limit` backups of every app and prints one line each. */
    public static String verifyAllScript(int limit) {
        StringBuilder b = new StringBuilder();
        b.append("N=0\n");
        b.append("for d in $(ls -1dt ").append(q(STORE_DIR)).append("/*/* 2>/dev/null | head -").append(limit).append("); do\n");
        b.append("  [ -d \"$d\" ] || continue\n");
        b.append("  [ -f \"$d/meta.txt\" ] || continue\n");
        b.append("  WANT=$(sed -n 's/^sha_data=//p' \"$d/meta.txt\" | head -1)\n");
        b.append("  [ -n \"$WANT\" ] || continue\n");
        b.append("  GOT=$(sha256sum \"$d/data.tar.gz\" 2>/dev/null | cut -d' ' -f1)\n");
        b.append("  if [ \"$GOT\" = \"$WANT\" ]; then rm -f \"$d/CORRUPT\" 2>/dev/null; echo \"OK=${d#").append(STORE_DIR).append("/}\"; else : > \"$d/CORRUPT\"; echo \"BAD=${d#").append(STORE_DIR).append("/}\"; fi\n");
        b.append("done\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }

    /** Deletes the oldest backups carrying `marker`, keeping the newest `keep`. */
    public static String pruneTagScript(String pkg, String marker, int keep) {
        String dir = STORE_DIR + "/" + pkg;
        StringBuilder b = new StringBuilder();
        b.append("D=").append(q(dir)).append("\n");
        b.append("[ -d \"$D\" ] || exit 0\n");
        b.append("n=0\n");
        b.append("for d in $(ls -1 \"$D\" | sort -r); do\n");
        b.append("  [ -f \"$D/$d/").append(marker).append("\" ] || continue\n");
        b.append("  n=$((n+1))\n");
        b.append("  if [ \"$n\" -gt ").append(keep).append(" ]; then rm -rf \"$D/$d\" && echo \"DEL=$d\"; fi\n");
        b.append("done\n");
        b.append("echo \"DONE=1\"\n");
        return b.toString();
    }
}
