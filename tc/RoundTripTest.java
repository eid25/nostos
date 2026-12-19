import com.eid.nostos.Engine;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermission;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Runs the real generated scripts against a fake device tree on the host. */
public class RoundTripTest {

    static String BASE = "/tmp/fake";
    static int failures = 0;

    static void check(String name, boolean cond, String extra) {
        System.out.println((cond ? "PASS " : "FAIL ") + name + (extra == null ? "" : " :: " + extra));
        if (!cond) failures++;
    }

    static void write(String path, String content) throws Exception {
        File f = new File(path);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    static void rmrf(String p) throws Exception {
        File f = new File(p);
        if (!f.exists()) return;
        Files.walk(f.toPath()).sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(x -> x.toFile().delete());
    }

    static String sh(String script) throws Exception {
        File s = new File("/tmp/khazana-test.sh");
        Files.write(s.toPath(), script.getBytes(StandardCharsets.UTF_8));
        ProcessBuilder pb = new ProcessBuilder("bash", s.getAbsolutePath());
        pb.environment().put("PATH", BASE + "/bin:/usr/bin:/bin:/usr/sbin:/sbin");
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return out;
    }

    public static void main(String[] args) throws Exception {
        rmrf(BASE);
        String DATA = BASE + "/data/user/0";
        String DE = BASE + "/data/user_de/0";
        String ALT = BASE + "/data/data";
        String STORE = BASE + "/sdcard/Khazana";
        Engine.DATA_DIR = DATA;
        Engine.DATA_DE_DIR = DE;
        Engine.DATA_ALT_DIR = ALT;
        Engine.STORE_DIR = STORE;
        Engine.LOG_FILE = STORE + "/log.txt";

        // ---- fake device tree
        String pkg = "com.test.app";
        String dir = DATA + "/" + pkg;
        write(dir + "/files/db.sqlite", "DBDATA-1234");
        write(dir + "/shared_prefs/prefs.xml", "<map><string name=\"k\">v</string></map>");
        write(dir + "/cache/tmp.bin", "CACHE");
        write(dir + "/files/odd name.txt", "SPACED");
        write(dir + "/files/nested/deep/leaf.txt", "LEAF");
        new File(dir).setReadable(true, false);
        Files.setPosixFilePermissions(Paths.get(dir + "/files/db.sqlite"),
                new HashSet<>(List.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
        Files.setPosixFilePermissions(Paths.get(dir), new HashSet<>(List.of(
                PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_EXECUTE)));
        write(DE + "/" + pkg + "/de.bin", "DEDATA");
        write(BASE + "/apk/base.apk", "FAKEAPK");
        write(BASE + "/apk/split_config.arm64_v8a.apk", "FAKESPLIT");

        // ---- stub android tools
        write(BASE + "/bin/pm", "#!/bin/bash\n"
                + "if [ \"$1\" = path ]; then\n"
                + "  echo \"package:" + BASE + "/apk/base.apk\"\n"
                + "  echo \"package:" + BASE + "/apk/split_config.arm64_v8a.apk\"\n"
                + "  exit 0\n"
                + "fi\n"
                + "if [ \"$1\" = install-create ]; then echo 'Success: created install session [424242]'; exit 0; fi\n"
                + "if [ \"$1\" = install-write ]; then echo 'Success: streamed bytes'; exit 0; fi\n"
                + "if [ \"$1\" = install-commit ]; then echo 'Success'; exit 0; fi\n"
                + "echo \"pm $@\"\n");
        write(BASE + "/bin/dumpsys", "#!/bin/bash\n"
                + "echo '    codePath=" + BASE + "/apk'\n"
                + "echo '    userId=1000'\n"
                + "echo 'Packages:'\n"
                + "echo '  grantedPermissions:'\n"
                + "echo '    android.permission.CAMERA: granted=true'\n"
                + "echo '    android.permission.POST_NOTIFICATIONS: granted=true'\n"
                + "echo '    android.permission.READ_SMS: granted=false'\n");
        for (String t : new String[]{"am", "restorecon", "chcon"}) {
            write(BASE + "/bin/" + t, "#!/bin/bash\necho \"" + t + " $@\"\n");
        }
        for (File f : new File(BASE + "/bin").listFiles()) f.setExecutable(true);

        String ts = "20261219-120000";
        String dest = Engine.backupDest(pkg, ts);

        // ---- backup
        String out = sh(Engine.backupScript(pkg, ts));
        System.out.println("---- backup output ----\n" + out + "------------------------");
        Map<String, String> kv = Engine.parseKeyValues(out);
        check("backup DONE", "1".equals(kv.get("DONE")), out);
        check("backup DATA=1", "1".equals(kv.get("DATA")), kv.toString());
        check("backup apks copied = 2", "2".equals(kv.get("NAPKS")), kv.get("NAPKS"));
        check("backup uidgid parsed", kv.get("UIDGID") != null && kv.get("UIDGID").matches("[0-9]+:[0-9]+"), kv.get("UIDGID"));
        check("backup mode parsed", "751".equals(kv.get("MODE")), kv.get("MODE"));
        check("backup perms parsed", kv.get("PERMS") != null && kv.get("PERMS").contains("android.permission.CAMERA")
                && !kv.get("PERMS").contains("READ_SMS"), kv.get("PERMS"));
        check("data tar.gz exists", new File(dest + "/data.tar.gz").length() > 0, "" + new File(dest + "/data.tar.gz").length());
        check("user_de tar.gz exists", new File(dest + "/user_de.tar.gz").length() > 0, "");
        check("apk files in backup", new File(dest + "/apks/base.apk").exists()
                && new File(dest + "/apks/split_config.arm64_v8a.apk").exists(), "");

        // ---- meta round trip (base64 write + read)
        String meta = "pkg=" + pkg + "\nlabel=خزانة تجربة\nversionname=1.0\nversioncode=1\n"
                + "uidgid=" + kv.get("UIDGID") + "\nmode=" + kv.get("MODE") + "\nctx=\nsizekb=" + kv.get("SIZEKB")
                + "\nperms=" + kv.get("PERMS") + "\nnapks=2\nuserde=1\nts=" + ts + "\n";
        sh(Engine.writeFileScript(dest + "/meta.txt", meta));
        String back = sh(Engine.readFileScript(dest + "/meta.txt"));
        check("meta written with arabic intact", back.contains("خزانة تجربة"), back);
        Map<String, String> parsed = Engine.parseMeta(back);
        check("meta parsed uidgid", kv.get("UIDGID").equals(parsed.get("uidgid")), parsed.toString());

        // ---- meta index (used for packages that are no longer installed)
        String mi = sh(Engine.metaIndexScript());
        check("meta index line", mi.contains("META|" + pkg + "|خزانة تجربة|44"), mi);

        // ---- list backups
        String list = sh(Engine.listBackupsScript());
        check("list backups shows entry", list.trim().equals(pkg + "/" + ts), list);

        // ---- wipe then restore
        rmrf(dir);
        rmrf(DE + "/" + pkg);
        check("data gone before restore", !new File(dir).exists(), "");
        Map<String, String> rm = new HashMap<>();
        rm.put("uidgid", parsed.get("uidgid"));
        rm.put("mode", parsed.get("mode"));
        rm.put("ctx", "");
        rm.put("perms", parsed.get("perms"));
        String rout = sh(Engine.restoreScript(pkg, ts, rm));
        System.out.println("---- restore output ----\n" + rout + "------------------------");
        Map<String, String> rkv = Engine.parseKeyValues(rout);
        check("restore DONE", "1".equals(rkv.get("DONE")), rout);
        check("restore db content", "DBDATA-1234".equals(read(dir + "/files/db.sqlite")), "");
        check("restore spaced filename", "SPACED".equals(read(dir + "/files/odd name.txt")), "");
        check("restore nested", "LEAF".equals(read(dir + "/files/nested/deep/leaf.txt")), "");
        check("restore prefs", read(dir + "/shared_prefs/prefs.xml").contains("<string name=\"k\">v</string>"), "");
        check("restore user_de", "DEDATA".equals(read(DE + "/" + pkg + "/de.bin")), "");
        Set<PosixFilePermission> perms = Files.getPosixFilePermissions(Paths.get(dir + "/files/db.sqlite"));
        check("restore file mode 600", perms.size() == 2 && perms.contains(PosixFilePermission.OWNER_READ)
                && perms.contains(PosixFilePermission.OWNER_WRITE), perms.toString());
        check("restore dir mode keeps group/other exec", Files.getPosixFilePermissions(Paths.get(dir)).contains(PosixFilePermission.OTHERS_EXECUTE), "");

        // ---- log append / read
        sh(Engine.appendLogScript("1700000000000|" + pkg + "|نسخ|ok|1234|apks=2 data=1"));
        sh(Engine.appendLogScript("1700000000001|" + pkg + "|إرجاع|ok|900|ts=" + ts));
        String log = sh(Engine.readLogScript());
        check("log has 2 arabic lines", log.contains("نسخ") && log.contains("إرجاع"), log);

        // ---- export / import
        File cache = new File(BASE + "/cache");
        cache.mkdirs();
        String eout = sh(Engine.exportScript(pkg, ts, cache.getAbsolutePath(), 10000));
        check("export DONE", Engine.parseKeyValues(eout).get("DONE") != null, eout);
        File exported = new File(cache, "export.tar.gz");
        check("export file exists", exported.length() > 0, "" + exported.length());
        // move it as if it were an imported archive, wipe store, import
        Files.copy(exported.toPath(), new File(cache, "import.tar.gz").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        rmrf(STORE);
        String iout = sh(Engine.importScript(cache.getAbsolutePath()));
        check("import DONE", "1".equals(Engine.parseKeyValues(iout).get("DONE")), iout);
        check("imported backup present", new File(dest + "/data.tar.gz").exists(), "");

        // ---- delete
        String dout = sh(Engine.deleteScript(pkg, ts));
        check("delete DONE", "1".equals(Engine.parseKeyValues(dout).get("DONE")), dout);
        check("deleted dir gone", !new File(dest).exists(), "");

        // ---- nasty package-ish name quoting
        String weird = "com.weird'app";
        Engine.STORE_DIR = STORE;
        String wdest = Engine.backupDest(weird, ts);
        String wout = sh("mkdir -p " + Engine.q(wdest) + " && echo \"DONE=1\"");
        check("quote helper survives single quote", wout.contains("DONE=1") && new File(wdest).exists(), wout);

        // ---- /data/data handling: real separate dir vs symlink to /data/user/0
        rmrf(ALT);
        write(ALT + "/" + pkg + "/alt.txt", "ALTDATA");
        String ts2 = "20261219-130000";
        String out2 = sh(Engine.backupScript(pkg, ts2));
        Map<String, String> kv2 = Engine.parseKeyValues(out2);
        check("alt data backed up when /data/data is separate", "1".equals(kv2.get("ALTDATA")), out2);
        check("alt tar exists", new File(Engine.backupDest(pkg, ts2) + "/data_alt.tar.gz").length() > 0, "");
        // restore it and confirm content came back
        rmrf(ALT + "/" + pkg);
        Map<String, String> rm2 = new HashMap<>();
        rm2.put("uidgid", kv2.get("UIDGID"));
        rm2.put("mode", kv2.get("MODE"));
        rm2.put("ctx", "");
        rm2.put("perms", "");
        sh(Engine.restoreScript(pkg, ts2, rm2));
        check("alt data restored", "ALTDATA".equals(read(ALT + "/" + pkg + "/alt.txt")), "");

        // now make /data/data a symlink to /data/user/0 and check the duplicate is skipped
        rmrf(ALT);
        Files.createSymbolicLink(Paths.get(ALT), Paths.get(DATA));
        String out3 = sh(Engine.backupScript(pkg, "20261219-140000"));
        Map<String, String> kv3 = Engine.parseKeyValues(out3);
        check("alt data skipped when /data/data points at /data/user/0", "0".equals(kv3.get("ALTDATA")), out3);

        // ---- restore must refuse when the data tar is missing
        String tsN = "20261219-160000";
        String dirN = Engine.backupDest(pkg, tsN);
        sh("mkdir -p " + Engine.q(dirN));
        String rN = sh(Engine.restoreScript(pkg, tsN, rm2));
        check("restore without data.tar.gz fails loudly", rN.contains("E=no_data_tar") && !rN.contains("DONE=1"), rN);

        // ---- pm path unsupported: fall back to dumpsys codePath and its .apk files
        write(BASE + "/bin/pm", "#!/bin/bash\nexit 1\n");
        write(BASE + "/bin/dumpsys", "#!/bin/bash\necho '    codePath=" + BASE + "/apk2'\n");
        write(BASE + "/apk2/base.apk", "A");
        write(BASE + "/apk2/split_feature.apk", "B");
        String tsF = "20261219-170000";
        String outF = sh(Engine.backupScript(pkg, tsF));
        Map<String, String> kvF = Engine.parseKeyValues(outF);
        System.out.println("---- fallback output ----\n" + outF + "----");
        check("apk fallback via codePath works", "1".equals(kvF.get("DONE")) && "2".equals(kvF.get("NAPKS")), outF);
        check("apk fallback copied both apks", new File(Engine.backupDest(pkg, tsF) + "/apks/split_feature.apk").exists(), "");

        // ---- diagnostics script produces a file even with no logcat
        String dgout = sh(Engine.diagScript(pkg, "20261219-180000"));
        Map<String, String> dkv = Engine.parseKeyValues(dgout);
        File dfile = new File(STORE + "/diag-" + pkg + "-20261219-180000.txt");
        check("diag script writes a file", "1".equals(dkv.get("DONE")) && dfile.exists(), dgout);
        check("diag file has the package header", read(dfile.getAbsolutePath()).contains("== package: " + pkg), "");


        System.out.println(failures == 0 ? "ALL TESTS PASSED" : (failures + " FAILURES"));
        if (failures > 0) System.exit(1);
    }
}
