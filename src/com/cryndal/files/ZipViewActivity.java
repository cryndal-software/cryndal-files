/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/** View the contents of a zip archive. Tap an entry to preview it; "Extract all" to unpack. */
public class ZipViewActivity extends Activity {

    private String path;
    private String name;

    private final List<String> entryNames = new ArrayList<String>();
    private final List<Long> entrySizes = new ArrayList<Long>();
    private ZipAdapter adapter;
    private TextView summary;

    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Ui.themed(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        path = getIntent().getStringExtra("path");
        name = getIntent().getStringExtra("name");
        if (path == null) path = "";
        if (name == null) name = "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.color(this, R.color.bg));
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View extract = Ui.pill(this, "Extract all", R.color.teal, new View.OnClickListener() {
            @Override public void onClick(View v) {
                String base = name.toLowerCase(Locale.US).endsWith(".zip")
                        ? name.substring(0, name.length() - 4) : name + "_extracted";
                promptExtractFolder(base);
            }
        });
        root.addView(Ui.topBar(this, name, extract));

        summary = new TextView(this);
        summary.setTextSize(12);
        summary.setTextColor(Ui.color(this, R.color.textSecondary));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 6));
        summary.setLayoutParams(slp);
        summary.setText("Reading archive…");
        root.addView(summary);

        ListView list = new ListView(this);
        list.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        list.setDivider(null);
        list.setDividerHeight(0);
        adapter = new ZipAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> parent, View v,
                                              int position, long id) {
                openEntry(position);
            }
        });
        root.addView(list);

        setContentView(root);
        loadEntries();
    }

    private void loadEntries() {
        new Thread(new Runnable() {
            @Override public void run() {
                final List<String> names = new ArrayList<String>();
                final List<Long> sizes = new ArrayList<Long>();
                try {
                    ZipFile zf = new ZipFile(path);
                    try {
                        Enumeration<? extends ZipEntry> en = zf.entries();
                        while (en.hasMoreElements()) {
                            ZipEntry e = en.nextElement();
                            if (e.isDirectory()) continue;
                            names.add(e.getName());
                            sizes.add(e.getSize());
                        }
                    } finally {
                        try { zf.close(); } catch (Exception ignored) {}
                    }
                    ui.post(new Runnable() {
                        @Override public void run() {
                            entryNames.clear();
                            entryNames.addAll(names);
                            entrySizes.clear();
                            entrySizes.addAll(sizes);
                            adapter.notifyDataSetChanged();
                            long total = 0;
                            for (Long s : sizes) if (s != null && s > 0) total += s;
                            summary.setText(entryNames.size() + " files  •  " + Util.formatSize(total));
                            if (entryNames.isEmpty()) summary.setText("This zip is empty");
                        }
                    });
                } catch (final Exception ex) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            summary.setText("Could not read this zip");
                            toast("Could not read zip: " + ex.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private static String fileName(String entry) {
        int i = entry.lastIndexOf('/');
        return i >= 0 ? entry.substring(i + 1) : entry;
    }

    private static String dirPart(String entry) {
        int i = entry.lastIndexOf('/');
        return i > 0 ? entry.substring(0, i) : "";
    }

    private class ZipAdapter extends BaseAdapter {
        @Override public int getCount() { return entryNames.size(); }
        @Override public Object getItem(int p) { return entryNames.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int p, View cv, ViewGroup parent) {
            View v = cv;
            if (v == null) v = getLayoutInflater().inflate(R.layout.item_file, parent, false);
            ImageView icon = v.findViewById(R.id.icon);
            TextView name = v.findViewById(R.id.name);
            TextView sub = v.findViewById(R.id.sub);
            ImageView check = v.findViewById(R.id.check);
            check.setVisibility(View.GONE);

            String entry = entryNames.get(p);
            icon.setImageResource(Util.iconFor(new File(entry)));
            name.setText(fileName(entry));

            long sz = entrySizes.get(p) != null ? entrySizes.get(p) : -1;
            String sizeText = sz >= 0 ? Util.formatSize(sz) : "";
            String dir = dirPart(entry);
            sub.setText(dir.isEmpty() ? sizeText : sizeText + "  •  " + dir);
            return v;
        }
    }

    private void openEntry(int position) {
        final String entry = entryNames.get(position);
        final ProgressDialog pd = progress("Opening…");
        final File[] outHolder = new File[1];
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    outHolder[0] = extractEntryToCache(entry);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            pd.dismiss();
                            File out = outHolder[0];
                            if (out == null) {
                                toast("Could not extract entry");
                                return;
                            }
                            String ext = Util.ext(out);
                            if (isTextExt(ext) || isCodeExt(ext)) {
                                Intent i = new Intent(ZipViewActivity.this, TextActivity.class);
                                i.putExtra("path", out.getAbsolutePath());
                                i.putExtra("name", entry);
                                i.putExtra("edit", false);
                                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(i);
                            } else if (Util.isImage(out)) {
                                Intent i = new Intent(ZipViewActivity.this, ImageViewActivity.class);
                                i.putExtra("path", out.getAbsolutePath());
                                i.putExtra("name", entry);
                                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(i);
                            } else {
                                openWithIntent(out);
                            }
                        }
                    });
                } catch (final Exception ex) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            pd.dismiss();
                            toast("Could not open entry: " + ex.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private File extractEntryToCache(String entry) throws Exception {
        ZipInputStream zin = new ZipInputStream(
                new java.io.BufferedInputStream(new FileInputStream(path)));
        try {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.getName().equals(entry) && !e.isDirectory()) {
                    File cache = new File(getCacheDir(), safeName(entry));
                    File parent = cache.getParentFile();
                    if (parent != null) parent.mkdirs();
                    FileOutputStream fos = new FileOutputStream(cache);
                    try {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = zin.read(buf)) > 0) fos.write(buf, 0, n);
                    } finally {
                        try { fos.close(); } catch (Exception ignored) {}
                    }
                    zin.closeEntry();
                    return cache;
                }
                zin.closeEntry();
            }
            return null;
        } finally {
            try { zin.close(); } catch (Exception ignored) {}
        }
    }

    private static String safeName(String entry) {
        String s = entry.replace('/', '_').replace('\\', '_');
        if (s.isEmpty()) s = "entry";
        return s;
    }

    private void promptExtractFolder(final String base) {
        final EditText et = new EditText(this);
        et.setText(base);
        et.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Extract all to folder")
                .setView(et)
                .setPositiveButton("Extract", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String nm = et.getText().toString().trim();
                        if (nm.isEmpty()) return;
                        File parent = new File(path).getParentFile();
                        if (parent == null) parent = homeDir();
                        doExtractAll(new File(parent, nm));
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void doExtractAll(final File outDir) {
        final ProgressDialog pd = progress("Extracting…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ArchiveHelper.extractZip(new File(path), outDir);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            pd.dismiss();
                            toast("Extracted to " + outDir.getName());
                            finish();
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            pd.dismiss();
                            toast("Failed: " + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void openWithIntent(File f) {
        String mime = Util.mime(f);
        Uri uri = FileProviderLite.uriFor(f);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(Intent.createChooser(i, "Open"));
        } catch (Exception e) {
            toast("No app to open (" + mime + ")");
        }
    }

    private static boolean isTextExt(String e) {
        return e.equals("txt") || e.equals("md") || e.equals("log") || e.equals("csv")
                || e.equals("rtf") || e.equals("epub") || e.equals("ini")
                || e.equals("properties");
    }

    private static boolean isCodeExt(String e) {
        return e.equals("java") || e.equals("js") || e.equals("ts") || e.equals("py")
                || e.equals("c") || e.equals("cpp") || e.equals("h") || e.equals("kt")
                || e.equals("sh") || e.equals("php") || e.equals("rb") || e.equals("go")
                || e.equals("rs") || e.equals("sql") || e.equals("yml") || e.equals("yaml")
                || e.equals("gradle") || e.equals("vue") || e.equals("svelte") || e.equals("css")
                || e.equals("json") || e.equals("xml") || e.equals("html") || e.equals("htm");
    }

    private File homeDir() {
        File d = android.os.Environment.getExternalStorageDirectory();
        if (d == null) d = new File("/storage/emulated/0");
        return d;
    }

    private ProgressDialog progress(String msg) {
        ProgressDialog pd = new ProgressDialog(this);
        pd.setMessage(msg);
        pd.setCancelable(false);
        pd.show();
        return pd;
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
