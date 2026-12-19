package com.eid.nostos;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Password based encryption for system data: PBKDF2-HMAC-SHA256 to get the key,
 * AES-256-GCM to seal it. The salt and IV travel in the file header; the
 * password itself is never written anywhere.
 */
public final class Crypto {

    private static final byte[] MAGIC = {'N', 'S', 'T', '1'};
    private static final int ITER = 120000;
    private static final int SALT = 16;
    private static final int IV = 12;
    private static final int TAG_BITS = 128;

    private Crypto() {
    }

    public static byte[] newSalt() {
        byte[] s = new byte[SALT];
        new SecureRandom().nextBytes(s);
        return s;
    }

    public static SecretKey derive(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITER, 256);
        try {
            SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] raw = f.generateSecret(spec).getEncoded();
            return new SecretKeySpec(raw, "AES");
        } finally {
            spec.clearPassword();
        }
    }

    /** A short value we can keep to check a typed password without storing it. */
    public static String verifier(char[] password, byte[] salt) throws Exception {
        SecretKey k = derive(password, salt);
        byte[] b = k.getEncoded();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(String.format("%02x", b[i]));
        Arrays.fill(b, (byte) 0);
        return sb.toString();
    }

    public static byte[] encrypt(byte[] plain, char[] password) throws Exception {
        byte[] salt = newSalt();
        byte[] iv = new byte[IV];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, derive(password, salt), new GCMParameterSpec(TAG_BITS, iv));
        byte[] body = c.doFinal(plain);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.write(MAGIC);
        out.writeByte(SALT);
        out.write(salt);
        out.writeByte(IV);
        out.write(iv);
        out.write(body);
        out.flush();
        return bos.toByteArray();
    }

    public static byte[] decrypt(byte[] file, char[] password) throws Exception {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(file));
        byte[] magic = new byte[4];
        in.readFully(magic);
        if (!Arrays.equals(magic, MAGIC)) throw new IllegalStateException("not a Nostos encrypted backup");
        int saltLen = in.readUnsignedByte();
        byte[] salt = new byte[saltLen];
        in.readFully(salt);
        int ivLen = in.readUnsignedByte();
        byte[] iv = new byte[ivLen];
        in.readFully(iv);
        byte[] body = new byte[in.available()];
        in.readFully(body);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, derive(password, salt), new GCMParameterSpec(TAG_BITS, iv));
        return c.doFinal(body);
    }

    public static boolean isEncrypted(byte[] file) {
        return file != null && file.length > 4
                && file[0] == MAGIC[0] && file[1] == MAGIC[1] && file[2] == MAGIC[2] && file[3] == MAGIC[3];
    }
}
