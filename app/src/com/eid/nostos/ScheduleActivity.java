package com.eid.nostos;

import android.app.Activity;
import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** When the automatic backup runs and which apps are in it. Saves on every tap. */
public class ScheduleActivity extends BaseActivity {

    private Prefs p;
    private TextView modeDaily, modeWeekly, timeText, daysLabel, appsCount, appsNote;
    private View daysRow;
    private ListView appsList;
    private final List<AppUtil.Item> apps = new ArrayList<>();
    private AppAdapter adapter;

    private static final String[] DAY_IDS = {"sat", "sun", "mon", "tue", "wed", "thu", "fri"};
    private static final int[] DAY_BITS = {6, 0, 1, 2, 3, 4, 5};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = Prefs.get(this);
        setContentView(R.layout.activity_schedule);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        modeDaily = (TextView) findViewById(R.id.modeDaily);
        modeWeekly = (TextView) findViewById(R.id.modeWeekly);
        timeText = (TextView) findViewById(R.id.timeText);
        daysLabel = (TextView) findViewById(R.id.daysLabel);
        daysRow = findViewById(R.id.daysRow);
        appsCount = (TextView) findViewById(R.id.appsCount);
        appsNote = (TextView) findViewById(R.id.appsNote);
        appsList = (ListView) findViewById(R.id.appsList);

        adapter = new AppAdapter();
        appsList.setAdapter(adapter);

        modeDaily.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { setMode(Prefs.DAILY); }
        });
        modeWeekly.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { setMode(Prefs.WEEKLY); }
        });
        findViewById(R.id.btnEditTime).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickTime(); }
        });

        for (int i = 0; i < DAY_IDS.length; i++) {
            final int bit = DAY_BITS[i];
            int id = getResources().getIdentifier("day_" + DAY_IDS[i], "id", getPackageName());
            View chip = findViewById(id);
            if (chip == null) continue;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int mask = p.days() ^ (1 << bit);
                    if (mask == 0) mask = 1 << bit;
                    p.days(mask);
                    refresh();
                }
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadApps();
        refresh();
    }

    private void setMode(String m) {
        p.mode(m);
        Scheduler.apply(this);
        refresh();
    }

    private void pickTime() {
        TimePickerDialog d = new TimePickerDialog(this, new TimePickerDialog.OnTimeSetListener() {
            @Override
            public void onTimeSet(TimePicker view, int h, int m) {
                p.time(h, m);
                Scheduler.apply(ScheduleActivity.this);
                refresh();
            }
        }, p.hour(), p.minute(), true);
        d.show();
    }

    private void reloadApps() {
        apps.clear();
        apps.addAll(AppUtil.userApps(this));
        adapter.notifyDataSetChanged();
    }

    private void refresh() {
        boolean daily = Prefs.DAILY.equals(p.mode());
        boolean weekly = Prefs.WEEKLY.equals(p.mode());
        modeDaily.setBackgroundResource(daily ? R.drawable.bg_pill_on : R.drawable.bg_pill_off);
        modeDaily.setTextColor(getResources().getColor(daily ? R.color.text : R.color.muted));
        modeWeekly.setBackgroundResource(weekly ? R.drawable.bg_pill_on : R.drawable.bg_pill_off);
        modeWeekly.setTextColor(getResources().getColor(weekly ? R.color.text : R.color.muted));

        timeText.setText(AppUtil.clock(this, p.hour(), p.minute()));
        daysRow.setAlpha(weekly ? 1f : 0.35f);
        daysLabel.setAlpha(weekly ? 1f : 0.35f);
        for (int i = 0; i < DAY_IDS.length; i++) {
            int id = getResources().getIdentifier("day_" + DAY_IDS[i], "id", getPackageName());
            TextView chip = (TextView) findViewById(id);
            if (chip == null) continue;
            boolean on = (p.days() & (1 << DAY_BITS[i])) != 0;
            chip.setBackgroundResource(on ? R.drawable.bg_pill_on : R.drawable.bg_pill_off);
            chip.setTextColor(getResources().getColor(on ? R.color.text : R.color.muted));
        }

        int on = 0;
        for (AppUtil.Item it : apps) if (p.shouldAutoBackup(it.pkg)) on++;
        appsCount.setText(getString(R.string.apps_in_auto_count, on));
        Set<String> exc = p.exceptions();
        if (exc.isEmpty()) {
            appsNote.setText(getString(R.string.all_apps_in_auto));
        } else {
            StringBuilder sb = new StringBuilder();
            int n = 0;
            for (String e : exc) {
                if (n == 2) break;
                if (n > 0) sb.append(getString(R.string.comma_space));
                sb.append(AppUtil.labelOf(this, e));
                n++;
            }
            if (exc.size() > n) sb.append(getString(R.string.and_more));
            sb.append(getString(R.string.excluded_note));
            appsNote.setText(sb.toString());
        }
        adapter.notifyDataSetChanged();
    }

    private class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() { return apps.size(); }

        @Override
        public Object getItem(int i) { return apps.get(i); }

        @Override
        public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) {
                v = LayoutInflater.from(ScheduleActivity.this).inflate(R.layout.row_toggle_app, parent, false);
            }
            final AppUtil.Item it = apps.get(pos);
            TextView label = (TextView) v.findViewById(R.id.label);
            TextView pkg = (TextView) v.findViewById(R.id.pkg);
            Switch sw = (Switch) v.findViewById(R.id.sw);
            label.setText(it.label);
            pkg.setText(it.pkg);
            sw.setOnCheckedChangeListener(null);
            sw.setChecked(p.shouldAutoBackup(it.pkg));
            sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                    p.autoOn(it.pkg, on);
                    if (on && p.isException(it.pkg)) p.setException(it.pkg, false);
                    if (!on) p.setException(it.pkg, true);
                    refresh();
                }
            });
            return v;
        }
    }
}
