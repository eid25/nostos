package com.eid.nostos;

import android.app.Activity;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Review screen only: what is kept out of the automatic backup. */
public class ExceptionsActivity extends BaseActivity {

    private final List<String> pkgs = new ArrayList<>();
    private Adapter adapter;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_exceptions);
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        adapter = new Adapter();
        ((ListView) findViewById(R.id.excList)).setAdapter(adapter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        pkgs.clear();
        pkgs.addAll(Prefs.get(this).exceptions());
        int total = AppUtil.userApps(this).size();
        ((TextView) findViewById(R.id.excCount)).setText(getString(R.string.exceptions_count, pkgs.size(), total));
        adapter.notifyDataSetChanged();
    }

    private class Adapter extends BaseAdapter {
        @Override
        public int getCount() { return pkgs.size(); }

        @Override
        public Object getItem(int i) { return pkgs.get(i); }

        @Override
        public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(ExceptionsActivity.this)
                    .inflate(R.layout.row_exception, parent, false);
            String pkg = pkgs.get(pos);
            String label = AppUtil.labelOf(ExceptionsActivity.this, pkg);
            ((TextView) v.findViewById(R.id.label)).setText(label);
            ((TextView) v.findViewById(R.id.pkg)).setText(pkg);
            ((TextView) v.findViewById(R.id.avatar)).setText(AppUtil.letter(label));
            return v;
        }
    }
}
