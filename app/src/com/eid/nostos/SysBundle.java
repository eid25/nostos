package com.eid.nostos;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The payload of a system snapshot: file paths and their bytes, gzipped.
 * Only this app ever reads it, so a simple length prefixed format beats tar.
 */
public final class SysBundle {

    private SysBundle() {
    }

    public static byte[] pack(Map<String, byte[]> files) throws Exception {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(raw);
        out.writeInt(files.size());
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            byte[] name = e.getKey().getBytes("UTF-8");
            out.writeInt(name.length);
            out.write(name);
            out.writeInt(e.getValue().length);
            out.write(e.getValue());
        }
        out.flush();
        ByteArrayOutputStream gz = new ByteArrayOutputStream();
        GZIPOutputStream g = new GZIPOutputStream(gz);
        g.write(raw.toByteArray());
        g.finish();
        g.close();
        return gz.toByteArray();
    }

    public static Map<String, byte[]> unpack(byte[] packed) throws Exception {
        GZIPInputStream g = new GZIPInputStream(new ByteArrayInputStream(packed));
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = g.read(buf)) > 0) raw.write(buf, 0, n);
        g.close();
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw.toByteArray()));
        int count = in.readInt();
        Map<String, byte[]> out = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            int nameLen = in.readInt();
            byte[] name = new byte[nameLen];
            in.readFully(name);
            int size = in.readInt();
            byte[] data = new byte[size];
            in.readFully(data);
            out.put(new String(name, "UTF-8"), data);
        }
        return out;
    }
}
