package com.eid.nostos;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Small helpers shared by the screens. */
public final class AppUtil {

    public static class Item {
        public String pkg;
        public String label;

        public Item(String p, String l) {
            pkg = p;
            label = l;
        }
    }

    private AppUtil() {
    }

    public static List<Item> userApps(Context c) {
        PackageManager pm = c.getPackageManager();
        List<Item> out = new ArrayList<>();
        for (PackageInfo pi : pm.getInstalledPackages(0)) {
            if ((pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if (pi.packageName.equals(c.getPackageName())) continue;
            out.add(new Item(pi.packageName, labelOf(c, pi.packageName)));
        }
        Collections.sort(out, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return out;
    }

    public static String labelOf(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    public static String letter(String label) {
        if (label == null || label.isEmpty()) return "?";
        return label.trim().substring(0, 1);
    }

    public static String clock(Context c, int h, int m) {
        int h12 = h % 12;
        if (h12 == 0) h12 = 12;
        String ap = c.getString(h < 12 ? R.string.am : R.string.pm);
        return h12 + ":" + (m < 10 ? "0" + m : String.valueOf(m)) + " " + ap;
    }

    public static String dayName(Context c, int idx) {
        int[] ids = {R.string.day_sat, R.string.day_sun, R.string.day_mon, R.string.day_tue,
                R.string.day_wed, R.string.day_thu, R.string.day_fri};
        if (idx < 0 || idx >= ids.length) return "";
        return c.getString(ids[idx]);
    }

    public static String prettyTs(Context c, String ts) {
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
            Date d = in.parse(ts);
            SimpleDateFormat out = new SimpleDateFormat("d MMMM", LocaleHelper.locale(c));
            return out.format(d);
        } catch (Exception e) {
            return ts;
        }
    }

    /** "اليوم 3:00 ص" / "أمس" / "قبل 3 ساعات" from a yyyyMMdd-HHmmss stamp. */
    public static String relative(Context c, String ts) {
        try {
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
            Date d = in.parse(ts);
            long diff = System.currentTimeMillis() - d.getTime();
            java.util.Calendar today = java.util.Calendar.getInstance();
            java.util.Calendar that = java.util.Calendar.getInstance();
            that.setTime(d);
            boolean sameDay = today.get(java.util.Calendar.YEAR) == that.get(java.util.Calendar.YEAR)
                    && today.get(java.util.Calendar.DAY_OF_YEAR) == that.get(java.util.Calendar.DAY_OF_YEAR);
            if (sameDay) {
                java.text.SimpleDateFormat hm = new java.text.SimpleDateFormat("h:mm", LocaleHelper.locale(c));
                String ap = c.getString(that.get(java.util.Calendar.HOUR_OF_DAY) < 12 ? R.string.am : R.string.pm);
                return c.getString(R.string.rel_today, hm.format(d) + " " + ap);
            }
            long minutes = diff / 60000L;
            if (minutes < 60) {
                if (minutes < 2) return c.getString(R.string.rel_just_now);
                return c.getString(R.string.rel_minutes, (int) minutes);
            }
            long hours = minutes / 60;
            if (hours < 24 && !sameDay && diff < 36L * 3600L * 1000L) {
                if (hours == 1) return c.getString(R.string.rel_one_hour);
                return c.getString(R.string.rel_hours, (int) hours);
            }
            long days = diff / 86400000L;
            if (days <= 1) return c.getString(R.string.rel_yesterday);
            if (days < 30) return c.getString(R.string.rel_days, (int) days);
            return prettyTs(c, ts);
        } catch (Exception e) {
            return ts;
        }
    }

    public static String ago(Context c, long millis) {
        if (millis <= 0) return c.getString(R.string.just_now);
        long days = (System.currentTimeMillis() - millis) / 86400000L;
        if (days == 0) return c.getString(R.string.today);
        if (days == 1) return c.getString(R.string.yesterday);
        if (days < 30) return c.getString(R.string.days_ago, (int) days);
        return c.getString(R.string.months_ago, (int) (days / 30));
    }
}
