import com.eid.nostos.Engine;
import java.io.*;
import java.nio.file.*;

public class TestVerify {
    public static void main(String[] a) throws Exception {
        String store = "/tmp/fv/store";
        Engine.STORE_DIR = store;
        String dir = store + "/com.test.app/20261219-120000";
        new File(dir).mkdirs();
        Files.write(Paths.get(dir, "data.tar.gz"), "hello".getBytes());
        String sha = sha256(new File(dir, "data.tar.gz"));
        Files.write(Paths.get(dir, "meta.txt"), ("uidgid=1000:1000\nsha_data=" + sha + "\n").getBytes());
        String script = Engine.verifyAllScript(20);
        System.out.println(script);
        System.out.println("----MARK----");
        String verifyOne = Engine.verifyScript("com.test.app", "20261219-120000",
                Engine.parseMeta("uidgid=1000:1000\nsha_data=" + sha + "\n"));
        System.out.println(verifyOne);
        System.out.println("----MARK----");
        System.out.println(Engine.pruneTagScript("com.test.app", "PRERESTORE", 2));
    }

    static String sha256(File f) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        byte[] b = Files.readAllBytes(f.toPath());
        byte[] d = md.digest(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : d) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
