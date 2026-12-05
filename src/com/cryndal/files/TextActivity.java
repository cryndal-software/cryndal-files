/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;

/** Read-only text viewer (edit=false) or text/code editor (edit=true). */
public class TextActivity extends Activity {

    private String path;
    private String name;
    private boolean edit;

    private TextView view;
    private EditText editBox;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Ui.themed(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        path = getIntent().getStringExtra("path");
        name = getIntent().getStringExtra("name");
        edit = getIntent().getBooleanExtra("edit", false);
        if (path == null) path = "";
        if (name == null) name = "";

        int bg = Ui.color(this, R.color.bg);
        int card = Ui.color(this, R.color.card);
        int textPrimary = Ui.color(this, R.color.textPrimary);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top bar with title + primary action
        View action;
        if (edit) {
            action = Ui.pill(this, "Save", R.color.teal, new View.OnClickListener() {
                @Override public void onClick(View v) { save(); }
            });
        } else {
            action = Ui.pill(this, "Copy", R.color.teal, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String t = view != null ? view.getText().toString() : "";
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("Cryndal text", t));
                        toast("Copied to clipboard");
                    }
                }
            });
        }
        root.addView(Ui.topBar(this, name, action));

        // Info line: size + line count
        TextView info = new TextView(this);
        info.setTextSize(12);
        info.setTextColor(Ui.color(this, R.color.textSecondary));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 8));
        info.setLayoutParams(ilp);
        info.setText(infoText());
        root.addView(info);

        // Content card
        LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        contentLp.setMargins(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 12));
        int pad = Ui.dp(this, 16);

        if (edit) {
            editBox = new EditText(this);
            editBox.setLayoutParams(contentLp);
            editBox.setGravity(Gravity.TOP | Gravity.START);
            editBox.setTypeface(Typeface.MONOSPACE);
            editBox.setTextSize(15f);
            editBox.setTextColor(textPrimary);
            editBox.setBackground(Ui.rounded(this, card, 16));
            editBox.setPadding(pad, pad, pad, pad);
            editBox.setVerticalScrollBarEnabled(true);
            editBox.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            editBox.setMinLines(10);
            root.addView(editBox);
        } else {
            ScrollView scroll = new ScrollView(this);
            scroll.setLayoutParams(contentLp);
            scroll.setBackground(Ui.rounded(this, card, 16));
            scroll.setClipToPadding(false);
            scroll.setPadding(pad, pad, pad, pad);

            view = new TextView(this);
            view.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            view.setGravity(Gravity.TOP | Gravity.START);
            view.setTypeface(Typeface.MONOSPACE);
            view.setTextSize(15f);
            view.setTextColor(textPrimary);
            view.setLineSpacing(Ui.dp(this, 4), 1f);
            view.setTextIsSelectable(true);
            view.setMovementMethod(new ScrollingMovementMethod());
            scroll.addView(view);
            root.addView(scroll);
        }

        setContentView(root);
        load();
        info.setText(infoText());
    }

    private String infoText() {
        File f = new File(path);
        String size = f.exists() ? Util.formatSize(f.length()) : "?";
        return size + "  •  " + name;
    }

    private void load() {
        File f = new File(path);
        if (!f.exists() || f.isDirectory()) {
            setText("(Could not read file)");
            return;
        }
        try {
            long len = f.length();
            if (len > 2L * 1024 * 1024) {
                setText("(File too large to open: " + Util.formatSize(len) + ")");
                return;
            }
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            r.close();
            setText(sb.toString());
        } catch (Exception e) {
            setText("(Error reading file: " + e.getMessage() + ")");
        }
    }

    private void setText(String text) {
        if (edit && editBox != null) editBox.setText(text);
        else if (view != null) view.setText(text);
    }

    private void save() {
        if (editBox == null) return;
        try {
            BufferedWriter w = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(new File(path)), "UTF-8"));
            w.write(editBox.getText().toString());
            w.close();
            toast("Saved: " + name);
        } catch (Exception e) {
            toast("Save failed: " + e.getMessage());
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
