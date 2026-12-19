package com.eid.nostos;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Five rows, each one showing its current value. Nothing has a save button. */
public class SettingsActivity extends BaseActivity {

    private Prefs p;
    private TextView lastRun, valSchedule, valApps, valExc, valKeep, valFolder, valLang;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        p = Prefs.get(this);
        setContentView(R.layout.activity_settings);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        lastRun = (TextView) findViewById(R.id.lastRun);
        valSchedule = (TextView) findViewById(R.id.valSchedule);
        valApps = (TextView) findViewById(R.id.valApps);
        valExc = (TextView) findViewById(R.id.valExc);
        valKeep = (TextView) findViewById(R.id.valKeep);
        valFolder = (TextView) findViewById(R.id.valFolder);
        valLang = (TextView) findViewById(R.id.valLang);
        findViewById(R.id.rowLang).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickLanguage(); }
        });
        findViewById(R.id.rowSysData).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, SysDataActivity.class));
            }
        });

        findViewById(R.id.rowSchedule).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, ScheduleActivity.class));
            }
        });
        findViewById(R.id.rowApps).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, ScheduleActivity.class));
            }
        });
        findViewById(R.id.rowExc).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, ExceptionsActivity.class));
            }
        });
        findViewById(R.id.rowKeep).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickKeep(); }
        });
        findViewById(R.id.rowFolder).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { editFolder(); }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        fill();
    }

    private void fill() {
        long last = p.lastRun();
        if (last <= 0) {
            lastRun.setText(getString(R.string.no_auto_yet));
        } else {
            lastRun.setText(getString(R.string.last_auto_line, AppUtil.ago(this, last), p.lastCount()));
        }

        String mode = p.mode();
        String time = AppUtil.clock(this, p.hour(), p.minute());
        if (Prefs.OFF.equals(mode)) valSchedule.setText(getString(R.string.off));
        else if (Prefs.DAILY.equals(mode)) valSchedule.setText(getString(R.string.every_day_dot) + time);
        else valSchedule.setText(getString(R.string.every_week_dot) + time);

        List<AppUtil.Item> apps = AppUtil.userApps(this);
        int on = 0;
        for (AppUtil.Item it : apps) if (p.shouldAutoBackup(it.pkg)) on++;
        valApps.setText(getString(R.string.apps_count, on));

        int exc = p.exceptions().size();
        valExc.setText(exc == 0 ? getString(R.string.none) : getString(R.string.apps_count, exc));
        valKeep.setText(p.keep() + getString(R.string.per_app));
        valFolder.setText(p.folder());
        String lg = p.lang();
        valLang.setText(LocaleHelper.AUTO.equals(lg) ? getString(R.string.lang_auto)
                : LocaleHelper.AR.equals(lg) ? getString(R.string.lang_ar) : getString(R.string.lang_en));
    }

    private void pickLanguage() {
        final String[] codes = {LocaleHelper.AUTO, LocaleHelper.AR, LocaleHelper.EN};
        String[] labels = {getString(R.string.lang_auto), getString(R.string.lang_ar), getString(R.string.lang_en)};
        new AlertDialog.Builder(this)
                .setTitle(R.string.app_language)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        LocaleHelper.set(SettingsActivity.this, codes[w]);
                    }
                })
                .show();
    }

    private void pickKeep() {
        final int[] opts = {1, 2, 3, 4, 5, 6, 8, 10};
        String[] labels = new String[opts.length];
        for (int i = 0; i < opts.length; i++) labels[i] = opts[i] + getString(R.string.per_app);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.keep_count))
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        p.keep(opts[w]);
                        fill();
                    }
                })
                .show();
    }

    private void editFolder() {
        final EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setText(p.folder());
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(40, 20, 40, 0);
        box.addView(e);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.backup_folder))
                .setView(box)
                .setPositiveButton(getString(R.string.save), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        p.folder(e.getText().toString());
                        fill();
                    }
                })
                .setNegativeButton(getString(R.string.cancel), null)
                .show();
    }
}
