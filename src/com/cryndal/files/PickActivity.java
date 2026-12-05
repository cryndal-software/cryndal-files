/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Pick files and folders to send over Wi-Fi. Tap a file to tick it, tap a folder to open it. */
public class PickActivity extends Activity {

    private File dir;
    private final List<File> entries = new ArrayList<File>();
    private final Set<File> picked = new LinkedHashSet<File>();
    private PickerAdapter adapter;
    private TextView title;
    private TextView done;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Ui.themed(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        dir = storageRoot();
        ArrayList<String> pre = getIntent().getStringArrayListExtra("picked");
        if (pre != null) {
            for (String p : pre) picked.add(new File(p));
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.color(this, R.color.bg));
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        done = Ui.pill(this, "Done", R.color.teal, new View.OnClickListener() {
            @Override public void onClick(View v) { finishWithResult(); }
        });
        root.addView(Ui.topBar(this, "Choose files", done));

        title = new TextView(this);
        title.setTextSize(12);
        title.setTextColor(Ui.color(this, R.color.textSecondary));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.START);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 6));
        title.setLayoutParams(tlp);
        root.addView(title);

        ListView list = new ListView(this);
        list.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        list.setDivider(null);
        list.setDividerHeight(0);
        adapter = new PickerAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View v, int pos, long id) {
                File f = entries.get(pos);
                if (f.isDirectory()) {
                    dir = f;
                    load();
                } else {
                    toggle(f);
                }
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> parent, View v, int pos, long id) {
                File f = entries.get(pos);
                if (f.isDirectory()) {
                    toggle(f);
                    return true;
                }
                return false;
            }
        });
        root.addView(list);

        setContentView(root);
        load();
    }

    private void toggle(File f) {
        if (picked.contains(f)) picked.remove(f);
        else picked.add(f);
        adapter.notifyDataSetChanged();
        updateDone();
    }

    private void updateDone() {
        done.setText(picked.isEmpty() ? "Done" : "Done (" + picked.size() + ")");
    }

    private void load() {
        entries.clear();
        File[] kids = dir.listFiles();
        if (kids != null) {
            List<File> all = new ArrayList<File>(Arrays.asList(kids));
            Collections.sort(all, new Comparator<File>() {
                @Override public int compare(File a, File b) {
                    if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
            entries.addAll(all);
        }
        title.setText(dir.getAbsolutePath());
        adapter.notifyDataSetChanged();
        updateDone();
    }

    private void finishWithResult() {
        if (picked.isEmpty()) { finish(); return; }
        ArrayList<String> out = new ArrayList<String>();
        for (File f : picked) out.add(f.getAbsolutePath());
        Intent data = new Intent();
        data.putStringArrayListExtra("paths", out);
        setResult(RESULT_OK, data);
        finish();
    }

    private static File storageRoot() {
        File s = Environment.getExternalStorageDirectory();
        if (s != null && s.exists()) return s;
        return new File("/storage/emulated/0");
    }

    private class PickerAdapter extends BaseAdapter {
        @Override public int getCount() { return entries.size(); }
        @Override public Object getItem(int p) { return entries.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int p, View cv, ViewGroup parent) {
            View v = cv;
            if (v == null) v = getLayoutInflater().inflate(R.layout.item_file, parent, false);
            File f = entries.get(p);
            ImageView icon = v.findViewById(R.id.icon);
            TextView name = v.findViewById(R.id.name);
            TextView sub = v.findViewById(R.id.sub);
            ImageView check = v.findViewById(R.id.check);

            icon.setImageResource(Util.iconFor(f));
            name.setText(f.getName());
            boolean isPicked = picked.contains(f);
            check.setVisibility(isPicked ? View.VISIBLE : View.GONE);
            v.setBackgroundColor(isPicked ? Ui.color(PickActivity.this, R.color.cardSel) : 0);

            if (f.isDirectory()) {
                sub.setText("Folder - tap to open, hold to pick");
            } else {
                sub.setText(Util.formatSize(f.length()));
            }
            if (isPicked) name.setTypeface(Typeface.DEFAULT_BOLD);
            else name.setTypeface(Typeface.DEFAULT);
            return v;
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
