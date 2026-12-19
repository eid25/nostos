package com.eid.nostos;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;

import java.util.Locale;

/** Decides which language the app speaks: the phone's, or the user's pick. */
public final class LocaleHelper {

    public static final String AUTO = "auto";
    public static final String AR = "ar";
    public static final String EN = "en";

    private LocaleHelper() {
    }

    /** Arabic keeps Latin digits, the way the screens are drawn. */
    public static Locale locale(Context c) {
        String l = Prefs.get(c).lang();
        if (AR.equals(l)) return Locale.forLanguageTag("ar-EG-u-nu-latn");
        if (EN.equals(l)) return Locale.US;
        Locale sys = Locale.getDefault();
        if ("ar".equals(sys.getLanguage())) return Locale.forLanguageTag("ar-EG-u-nu-latn");
        if ("en".equals(sys.getLanguage())) return Locale.US;
        return sys;
    }

    public static Context wrap(Context base) {
        String l = Prefs.get(base).lang();
        if (AUTO.equals(l)) return base;
        Locale loc = locale(base);
        Locale.setDefault(loc);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.setLocale(loc);
        cfg.setLayoutDirection(loc);
        return base.createConfigurationContext(cfg);
    }

    /** Saves the pick and brings the app back up in it straight away. */
    public static void set(Activity a, String lang) {
        Prefs.get(a).lang(lang);
        Locale.setDefault(locale(a));
        Intent i = new Intent(a, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK);
        a.startActivity(i);
        a.finish();
    }
}
