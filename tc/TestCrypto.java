import com.eid.nostos.Crypto;
import com.eid.nostos.SysBundle;
import java.util.*;

public class TestCrypto {
    public static void main(String[] a) throws Exception {
        char[] pw = "correct horse battery".toCharArray();
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("sms/mmssms.db", "database-bytes".getBytes("UTF-8"));
        files.put("settings/secure.txt", "net_wifi=1\nfoo=bar\n".getBytes("UTF-8"));
        byte[] packed = SysBundle.pack(files);
        byte[] sealed = Crypto.encrypt(packed, pw);
        System.out.println("packed=" + packed.length + " sealed=" + sealed.length + " magic=" + Crypto.isEncrypted(sealed));
        byte[] opened = Crypto.decrypt(sealed, pw);
        Map<String, byte[]> back = SysBundle.unpack(opened);
        System.out.println("files=" + back.size() + " sms=" + new String(back.get("sms/mmssms.db"), "UTF-8")
                + " secure=" + back.get("settings/secure.txt").length);
        try {
            Crypto.decrypt(sealed, "wrong password".toCharArray());
            System.out.println("FAIL wrong password accepted");
        } catch (Exception e) {
            System.out.println("PASS wrong password rejected: " + e.getClass().getSimpleName());
        }
        byte[] salt = Crypto.newSalt();
        String v1 = Crypto.verifier(pw, salt);
        String v2 = Crypto.verifier(pw, salt);
        String v3 = Crypto.verifier("other".toCharArray(), salt);
        System.out.println("verifier stable=" + v1.equals(v2) + " differs=" + !v1.equals(v3) + " len=" + v1.length());
    }
}
