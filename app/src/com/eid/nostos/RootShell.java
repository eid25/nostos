package com.eid.nostos;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/** Runs shell scripts as root, preferring the global (mount-master) namespace. */
public final class RootShell {

    public static class Out {
        public int code = -1;
        public String out = "";
        public long ms = 0;
        public boolean mountMaster = false;

        public boolean ok() {
            return code == 0;
        }
    }

    public interface LineListener {
        void onLine(String line);
    }

    private RootShell() {
    }

    public static Out exec(String script, boolean mountMaster) {
        return execStreaming(script, mountMaster, null);
    }

    public static Out execStreaming(String script, boolean mountMaster, final LineListener listener) {
        long t0 = System.currentTimeMillis();
        Out o = new Out();
        o.mountMaster = mountMaster;
        Process p = null;
        try {
            // The script travels as a single argv element to `su -c`; no stdin, no tty needed.
            String[] argv = mountMaster
                    ? new String[]{"su", "--mount-master", "-c", script}
                    : new String[]{"su", "-c", script};
            ProcessBuilder pb = new ProcessBuilder(argv);
            pb.redirectErrorStream(true);
            pb.redirectInput(ProcessBuilder.Redirect.from(new java.io.File("/dev/null")));
            p = pb.start();
            final InputStream in = p.getInputStream();
            final StringBuilder sb = new StringBuilder();
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    BufferedReader br = null;
                    try {
                        br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                        String line;
                        while ((line = br.readLine()) != null) {
                            sb.append(line).append('\n');
                            if (listener != null) {
                                try {
                                    listener.onLine(line);
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    } catch (IOException ignored) {
                    } finally {
                        if (br != null) try { br.close(); } catch (IOException ignored) { }
                    }
                }
            });
            reader.start();
            p.waitFor();
            reader.join(5000);
            o.out = sb.toString();
            o.code = p.exitValue();
        } catch (Exception e) {
            o.code = -1;
            o.out = "E=root:" + e.getClass().getSimpleName() + ":" + e.getMessage();
        } finally {
            if (p != null) p.destroy();
        }
        o.ms = System.currentTimeMillis() - t0;
        return o;
    }

    /**
     * Probe root once. mount-master is preferred, but only if the app data
     * directory is actually visible from that shell: a hidden mount namespace
     * would make every backup come out empty.
     */
    public static Map<String, String> probe() {
        Out a = exec(Engine.probeScript(), true);
        Map<String, String> m = Engine.parseKeyValues(a.out);
        boolean rootA = "0".equals(m.get("UID"));
        long dirsA = num(m.get("DIRS"));

        Out b = exec(Engine.probeScript(), false);
        Map<String, String> m2 = Engine.parseKeyValues(b.out);
        boolean rootB = "0".equals(m2.get("UID"));
        long dirsB = num(m2.get("DIRS"));

        if (rootA && dirsA > 0) {
            m.put("MOUNTMASTER", "1");
            return m;
        }
        if (rootB && dirsB > 0) {
            m2.put("MOUNTMASTER", "0");
            m2.put("WARN", rootA ? "data dir hidden in mount-master" : "");
            return m2;
        }
        if (rootA) {
            m.put("MOUNTMASTER", "1");
            m.put("WARN", "data dir looks empty");
            return m;
        }
        if (rootB) {
            m2.put("MOUNTMASTER", "0");
            m2.put("WARN", "data dir looks empty");
            return m2;
        }
        Map<String, String> fail = new LinkedHashMap<>();
        fail.put("ERROR", a.out.isEmpty() ? b.out : a.out);
        return fail;
    }

    private static long num(String s) {
        try {
            return Long.parseLong(s == null ? "" : s.trim());
        } catch (Exception e) {
            return -1;
        }
    }
}
