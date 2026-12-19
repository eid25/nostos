import com.eid.nostos.Engine;
import com.eid.nostos.SysData;

public class TestSys {
    public static void main(String[] a) {
        Engine.STORE_DIR = "/tmp/fs/store";
        System.out.println(SysData.stageScript("20261219-120000", "/tmp/cache", 10123));
        System.out.println("----MARK----");
        for (String k : new String[]{"sms", "contacts", "wifi", "bluetooth", "settings"}) {
            System.out.println(SysData.applyScript(k, "20261219-120000", "/tmp/cache"));
            System.out.println("----MARK----");
        }
        System.out.println(SysData.publishScript("/tmp/cache/x.nst", "20261219-120000"));
        System.out.println("----MARK----");
        System.out.println(SysData.fetchScript("20261219-120000", "/tmp/cache/y.nst"));
        System.out.println("----MARK----");
        System.out.println(SysData.listSnapshotsScript());
        System.out.println("----MARK----");
        System.out.println(SysData.listPlainScript());
    }
}
