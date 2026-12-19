import com.eid.nostos.Engine;

public class TestSizes {
    public static void main(String[] a) {
        Engine.DATA_DIR = "/tmp/sz/user";
        Engine.DATA_DE_DIR = "/tmp/sz/user_de";
        Engine.STORE_DIR = "/tmp/sz/store";
        System.out.println(Engine.sizesScript());
        System.out.println("----MARK----");
        System.out.println(Engine.backupSizesScript());
    }
}
