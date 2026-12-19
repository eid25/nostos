import com.eid.nostos.Engine;
import java.util.*;

public class TestScripts {
    public static void main(String[] a) {
        Engine.STORE_DIR = "/tmp/fs/store";
        Engine.DATA_DIR = "/tmp/fs/data";
        Engine.DATA_DE_DIR = "/tmp/fs/data_de";
        Engine.DATA_ALT_DIR = "/tmp/fs/data_alt";
        System.out.println(Engine.backupScript("com.test.app", "20261219-120000"));
        System.out.println("----MARK----");
        Map<String, String> meta = new HashMap<>();
        meta.put("uidgid", "10001:10001");
        meta.put("mode", "771");
        meta.put("ctx", "u:object_r:app_data_file:s0");
        meta.put("perms", "android.permission.CAMERA,android.permission.POST_NOTIFICATIONS");
        meta.put("whitelist", "1");
        meta.put("notif", "1");
        meta.put("acc_svc", "com.test.app/.AccService");
        System.out.println(Engine.restoreScript("com.test.app", "20261219-120000", meta));
    }
}
