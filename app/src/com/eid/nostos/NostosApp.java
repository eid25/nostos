package com.eid.nostos;

import android.app.Application;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Writes any crash to /sdcard/Nostos/crash.txt so it can be sent back for a fix. */
public class NostosApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    File dir = new File(Engine.STORE_DIR);
                    if (!dir.exists()) dir.mkdirs();
                    File f = new File(dir, "crash.txt");
                    PrintWriter w = new PrintWriter(new FileWriter(f, true));
                    w.println("=== " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                            + " | " + t.getName());
                    e.printStackTrace(w);
                    w.flush();
                    w.close();
                } catch (Throwable ignored) {
                }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }
}
