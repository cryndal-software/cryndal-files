/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.util.Log;
import android.os.Looper;
import android.os.StatFs;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int REQ_PERM = 100;
    private static final int ACTION_DIR = 0;
    private static final int ACTION_RECENT = 1;
    private static final int ACTION_TOAST = 2;
    private static final int ACTION_DOWNLOAD = 3;
    private static final int ACTION_AUDIO = 4;
    private static final int ACTION_VIDEO = 5;
    private static final int ACTION_IMAGE = 6;
    private static final int ACTION_DOCUMENT = 7;
    private static final int ACTION_DEBUG = 8;

    private final List<File> entries = new ArrayList<>();
    private final Set<File> selected = new LinkedHashSet<>();
    private final List<File> searchResults = new ArrayList<>();

    private List<File> clipboardFiles = null;
    private boolean clipboardCut = false;

    private boolean selectionMode = false;
    private boolean searchMode = false;
    private boolean showHidden = false;
    private boolean gridMode = false;
    private int sortMode = 0;
    private boolean sortAsc = true;

    private File currentDir;
    private File homeDir;
    private boolean homeMode = true;
    private boolean drawerOpen = false;

    private ScrollView homeScroll;
    private LinearLayout homeView;
    private LinearLayout filesView;
    private LinearLayout storageRow;
    private LinearLayout categoryGrid;
    private LinearLayout shortcutRow;
    private LinearLayout shareRow;
    private ListView listView;
    private GridView gridView;
    private TextView emptyView;
    private TextView topTitle;
    private TextView topSub;
    private TextView crumbTitle;
    private LinearLayout clipboardBar;
    private TextView clipboardText;
    private LinearLayout searchBar;
    private TextView searchText;
    private HorizontalScrollView selectionScroll;
    private TextView selectionCount;
    private Button btnRename, btnInfo, btnUnzip;
    private View scrim;
    private LinearLayout drawerPanel;
    private LinearLayout drawerRows;

    private TextView diskSub, internalSub, appSub, audioSub, docSub, imageSub, recentSub, videoSub, downloadSub;

    private FileAdapter listAdapter;
    private FileAdapter gridAdapter;
    private ImageLoader loader;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private interface TextCallback {
        void onText(String text);
    }

    @Override
    protected void attachBaseContext(Context base) {
        SharedPreferences p = base.getSharedPreferences("files", MODE_PRIVATE);
        int t = p.getInt("theme", 0); // 0 = follow system, 1 = light, 2 = dark
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        if (t == 1) {
            cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_NO;
        } else if (t == 2) {
            cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
        }
        super.attachBaseContext(base.createConfigurationContext(cfg));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Dbg.log("Activity created");

        Dbg.init(this);
        installCrashLogger();
        try {
            String vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            Dbg.log("versionName=" + vn);
        } catch (Throwable ignored) {
        }
        Dbg.log("build 1.0 | sdk=" + Build.VERSION.SDK_INT
                + " | storageDir=" + Environment.getExternalStorageDirectory()
                + " | manager=" + safeManager());

        prefs = getSharedPreferences("files", MODE_PRIVATE);
        loader = new ImageLoader();

        homeDir = Environment.getExternalStorageDirectory();
        if (homeDir == null) homeDir = new File("/storage/emulated/0");
        showHidden = prefs.getBoolean("showHidden", false);
        gridMode = prefs.getBoolean("grid", false);
        sortMode = prefs.getInt("sortMode", 0);
        sortAsc = prefs.getBoolean("sortAsc", true);

        bindViews();
        setupAdapters();
        setupListeners();
        buildHomeCards();
        setupDrawer();

        if (!hasAccess()) {
            showHome();
            ensureAccess();
            toast("Storage permission needed — grant 'All files access' in Settings");
        } else {
            showHome();
        }
        checkUpdates();
    }

    private void bindViews() {
        homeScroll = findViewById(R.id.homeScroll);
        homeView = findViewById(R.id.homeView);
        filesView = findViewById(R.id.filesView);
        storageRow = findViewById(R.id.storageRow);
        categoryGrid = findViewById(R.id.categoryGrid);
        shortcutRow = findViewById(R.id.shortcutRow);
        shareRow = findViewById(R.id.shareRow);
        listView = findViewById(R.id.listView);
        gridView = findViewById(R.id.gridView);
        emptyView = findViewById(R.id.emptyView);
        topTitle = findViewById(R.id.topTitle);
        topSub = findViewById(R.id.topSub);
        crumbTitle = findViewById(R.id.crumbTitle);
        clipboardBar = findViewById(R.id.clipboardBar);
        clipboardText = findViewById(R.id.clipboardText);
        searchBar = findViewById(R.id.searchBar);
        searchText = findViewById(R.id.searchText);
        selectionScroll = findViewById(R.id.selectionScroll);
        selectionCount = findViewById(R.id.selectionCount);
        btnRename = findViewById(R.id.btnRename);
        btnInfo = findViewById(R.id.btnInfo);
        btnUnzip = findViewById(R.id.btnUnzip);
        scrim = findViewById(R.id.scrim);
        drawerPanel = findViewById(R.id.drawerPanel);
        drawerRows = findViewById(R.id.drawerRows);
    }

    private void setupAdapters() {
        Dbg.log("Setting up adapters");
        listAdapter = new FileAdapter(this, entries, selected, loader);
        listAdapter.setGrid(false);
        gridAdapter = new FileAdapter(this, entries, selected, loader);
        gridAdapter.setGrid(true);
        listView.setAdapter(listAdapter);
        gridView.setAdapter(gridAdapter);

        AdapterView.OnItemClickListener click = new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= entries.size()) return;
                File f = entries.get(position);
                if (selectionMode) {
                    toggleSelect(f);
                } else if (f.isDirectory()) {
                    openDir(f);
                } else {
                    openFile(f);
                }
            }
        };
        AdapterView.OnItemLongClickListener longClick = new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= entries.size()) return false;
                showFileActions(entries.get(position));
                return true;
            }
        };
        listView.setOnItemClickListener(click);
        listView.setOnItemLongClickListener(longClick);
        gridView.setOnItemClickListener(click);
        gridView.setOnItemLongClickListener(longClick);
    }

    private void setupListeners() {
        Dbg.log("Setting up listeners");
        findViewById(R.id.btnMenu).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleDrawer(); }
        });
        findViewById(R.id.btnDrop).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleDrawer(); }
        });
        findViewById(R.id.btnSearchTop).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { promptSearch(); }
        });
        findViewById(R.id.btnMoreTop).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showOverflow(v); }
        });
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goUp(); }
        });
        findViewById(R.id.btnHome).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showHome(); }
        });
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); }
        });
        findViewById(R.id.btnDrawerClose).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); }
        });
        findViewById(R.id.btnDrawerAdd).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                addBookmarkDialog();
                rebuildDrawer();
            }
        });

        findViewById(R.id.btnPaste).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doPaste(); }
        });
        findViewById(R.id.btnPasteCancel).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { clipboardFiles = null; updateClipboardBar(); }
        });
        findViewById(R.id.btnSearchClose).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { exitSearch(); }
        });

        findViewById(R.id.btnCopy).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { copySelected(false); }
        });
        findViewById(R.id.btnCut).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { copySelected(true); }
        });
        findViewById(R.id.btnDelete).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { deleteSelected(); }
        });
        findViewById(R.id.btnRename).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { renameSelected(); }
        });
        findViewById(R.id.btnShare).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareSelected(); }
        });
        findViewById(R.id.btnInfo).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showInfo(); }
        });
        findViewById(R.id.btnZip).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { zipSelected(); }
        });
        findViewById(R.id.btnUnzip).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { unzipSelected(); }
        });
        findViewById(R.id.btnAll).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { selectAll(); }
        });
        findViewById(R.id.btnSelClose).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { exitSelection(); }
        });

        findViewById(R.id.btnNavSearch).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { promptSearch(); }
        });
        findViewById(R.id.btnNavView).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                gridMode = !gridMode;
                saveViewPrefs();
                if (homeMode) refreshHomeStats(); else refresh();
                toast(gridMode ? "Grid view" : "List view");
            }
        });
        findViewById(R.id.btnNavHome).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showHome(); }
        });
        findViewById(R.id.btnNavNew).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showNewMenu(v); }
        });
        findViewById(R.id.btnNavMore).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showOverflow(v); }
        });
    }

    // ---------- Home dashboard ----------

    private View makeCard(ViewGroup parent, String title, String sub, int iconRes, int bgRes, TextView[] outSub) {
        View v = getLayoutInflater().inflate(R.layout.item_card, parent, false);
        ImageView icon = v.findViewById(R.id.cardIcon);
        icon.setImageResource(iconRes);
        icon.setBackgroundResource(bgRes);
        TextView t = v.findViewById(R.id.cardTitle);
        t.setText(title);
        TextView s = v.findViewById(R.id.cardSub);
        s.setText(sub);
        if (outSub != null) outSub[0] = s;
        return v;
    }

    private View makeShareCard(ViewGroup parent, String title, String sub, int iconRes, int bgRes) {
        View v = getLayoutInflater().inflate(R.layout.item_share, parent, false);
        ImageView icon = v.findViewById(R.id.shareIcon);
        icon.setImageResource(iconRes);
        icon.setBackgroundResource(bgRes);
        TextView t = v.findViewById(R.id.shareTitle);
        t.setText(title);
        TextView s = v.findViewById(R.id.shareSub);
        s.setText(sub);
        return v;
    }

    private View makeTile(ViewGroup parent, String title, String sub, int iconRes, int bgRes, TextView[] outSub) {        View v = getLayoutInflater().inflate(R.layout.item_tile, parent, false);
        ImageView icon = v.findViewById(R.id.cardIcon);
        icon.setImageResource(iconRes);
        icon.setBackgroundResource(bgRes);
        TextView t = v.findViewById(R.id.cardTitle);
        t.setText(title);
        TextView s = v.findViewById(R.id.cardSub);
        s.setText(sub);
        if (outSub != null) outSub[0] = s;
        return v;
    }

    private void buildHomeCards() {
        Dbg.log("Building home cards");
        storageRow.removeAllViews();
        TextView[] d = new TextView[1];
        TextView[] i = new TextView[1];
        View disk = makeCard(storageRow, "disk", "N/A", R.drawable.ic_sd_w, R.drawable.bg_icon_teal, d);
        View internal = makeCard(storageRow, "Internal storage", "N/A", R.drawable.ic_phone_w, R.drawable.bg_icon_teal, i);
        disk.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                File s = new File("/storage/4E03-0CF2");
                if (s.exists()) openDir(s); else toast("No external disk");
            }
        });
        internal.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDir(homeDir); }
        });
        storageRow.addView(disk);
        storageRow.addView(internal);
        diskSub = d[0];
        internalSub = i[0];

        categoryGrid.removeAllViews();
        TextView[] as = new TextView[1];
        TextView[] au = new TextView[1];
        TextView[] dc = new TextView[1];
        TextView[] im = new TextView[1];
        TextView[] rc = new TextView[1];
        TextView[] vi = new TextView[1];
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r1.setLayoutParams(rowLp);
        r2.setLayoutParams(rowLp);
        View app = makeTile(r1, "App", "N/A", R.drawable.ic_apps_w, R.drawable.bg_icon_blue, as);
        View audio = makeTile(r1, "Audio", "N/A", R.drawable.ic_music_w, R.drawable.bg_icon_orange, au);
        View doc = makeTile(r1, "Document", "N/A", R.drawable.ic_doc_w, R.drawable.bg_icon_beige, dc);
        View image = makeTile(r2, "Image", "N/A", R.drawable.ic_image_w, R.drawable.bg_icon_teal, im);
        View recent = makeTile(r2, "Recent", "N/A", R.drawable.ic_clock_w, R.drawable.bg_icon_green, rc);
        View video = makeTile(r2, "Video", "N/A", R.drawable.ic_video_w, R.drawable.bg_icon_red, vi);
        app.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                toast("Apps: " + getPackageManager().getInstalledApplications(0).size());
            }
        });
        audio.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openDir(publicDir(Environment.DIRECTORY_MUSIC));
            }
        });
        doc.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openDir(publicDir(Environment.DIRECTORY_DOCUMENTS));
            }
        });
        image.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openDir(publicDir(Environment.DIRECTORY_PICTURES));
            }
        });
        recent.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showRecent(); }
        });
        video.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openDir(publicDir(Environment.DIRECTORY_MOVIES));
            }
        });
        r1.addView(app);
        r1.addView(audio);
        r1.addView(doc);
        r2.addView(image);
        r2.addView(recent);
        r2.addView(video);
        categoryGrid.addView(r1);
        categoryGrid.addView(r2);
        appSub = as[0];
        audioSub = au[0];
        docSub = dc[0];
        imageSub = im[0];
        recentSub = rc[0];
        videoSub = vi[0];

        shortcutRow.removeAllViews();
        TextView[] da = new TextView[1];
        TextView[] dl = new TextView[1];
        View data = makeCard(shortcutRow, "Data", "<dir>", R.drawable.ic_bookmark_w, R.drawable.bg_icon_teal, da);
        View download = makeCard(shortcutRow, "Download", "N/A", R.drawable.ic_bookmark_w, R.drawable.bg_icon_teal, dl);
        data.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toast("App data is private"); }
        });
        download.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openDir(publicDir(Environment.DIRECTORY_DOWNLOADS));
            }
        });
        shortcutRow.addView(data);
        shortcutRow.addView(download);
        downloadSub = dl[0];

        // Share over Wi-Fi: two big cards, like a share app
        shareRow.removeAllViews();
        View send = makeShareCard(shareRow, "Sent", "send files",
                R.drawable.ic_upload_w, R.drawable.bg_icon_teal);
        View receive = makeShareCard(shareRow, "Received", "get files",
                R.drawable.ic_download_w, R.drawable.bg_icon_blue);
        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ShareActivity.class));
            }
        });
        receive.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ReceiveActivity.class));
            }
        });
        shareRow.addView(send);
        shareRow.addView(receive);
    }

    private void refreshHomeStats() {
        try {
            StatFs st = new StatFs(homeDir.getAbsolutePath());
            long total = st.getTotalBytes();
            long free = st.getAvailableBytes();
            internalSub.setText(Util.formatSize(total - free) + " / " + Util.formatSize(total));
        } catch (Exception e) {
            internalSub.setText("N/A");
        }
        try {
            File disk = new File("/storage/4E03-0CF2");
            if (disk.exists()) {
                StatFs ds = new StatFs(disk.getAbsolutePath());
                long t2 = ds.getTotalBytes();
                long f2 = ds.getAvailableBytes();
                diskSub.setText(Util.formatSize(t2 - f2) + " / " + Util.formatSize(t2));
            } else {
                diskSub.setText("N/A");
            }
        } catch (Exception e) {
            diskSub.setText("N/A");
        }
        try {
            File dl = publicDir(Environment.DIRECTORY_DOWNLOADS);
            long[] s = scanStats(dl, 2, 1500);
            downloadSub.setText(Util.formatSize(s[1]) + " | " + s[0]);
        } catch (Exception e) {
            downloadSub.setText("N/A");
        }
        new Thread(new Runnable() {
            @Override public void run() {
                final int apps = getPackageManager().getInstalledApplications(0).size();
                final long[] audio = scanStats(publicDir(Environment.DIRECTORY_MUSIC), 3, 3000);
                final long[] image = scanStats(publicDir(Environment.DIRECTORY_PICTURES), 3, 3000);
                final long[] video = scanStats(publicDir(Environment.DIRECTORY_MOVIES), 3, 3000);
                final long[] doc = scanStats(publicDir(Environment.DIRECTORY_DOCUMENTS), 3, 3000);
                final long[] recent = scanRecent(homeDir, System.currentTimeMillis() - 7L * 24 * 3600 * 1000);
                ui.post(new Runnable() {
                    @Override public void run() {
                        appSub.setText(apps + " apps");
                        audioSub.setText(audio[0] == 0 ? "N/A" : Util.formatSize(audio[1]) + " | " + audio[0]);
                        imageSub.setText(image[0] == 0 ? "N/A" : Util.formatSize(image[1]) + " | " + image[0]);
                        videoSub.setText(video[0] == 0 ? "N/A" : Util.formatSize(video[1]) + " | " + video[0]);
                        docSub.setText(doc[0] == 0 ? "N/A" : Util.formatSize(doc[1]) + " | " + doc[0]);
                        recentSub.setText(recent[0] == 0 ? "N/A" : Util.formatSize(recent[1]) + " | " + recent[0]);
                    }
                });
            }
        }).start();
    }

    private static long[] scanStats(File dir, int maxDepth, int maxFiles) {
        long[] out = new long[]{0, 0};
        if (dir == null || !dir.exists()) return out;
        scanStatsRec(dir, out, 0, maxDepth, maxFiles);
        return out;
    }

    private static void scanStatsRec(File dir, long[] out, int depth, int maxDepth, int maxFiles) {
        if (depth > maxDepth || out[0] > maxFiles) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if (!f.getName().startsWith(".")) scanStatsRec(f, out, depth + 1, maxDepth, maxFiles);
            } else {
                out[0]++;
                out[1] += f.length();
            }
            if (out[0] > maxFiles) return;
        }
    }

    private static long[] scanRecent(File dir, long cutoff) {
        long[] out = new long[]{0, 0};
        scanRecentRec(dir, cutoff, out, 0);
        return out;
    }

    private static void scanRecentRec(File dir, long cutoff, long[] out, int depth) {
        if (depth > 6 || out[0] > 2000) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if (!f.getName().startsWith(".")) scanRecentRec(f, cutoff, out, depth + 1);
            } else if (f.lastModified() >= cutoff) {
                out[0]++;
                out[1] += f.length();
            }
            if (out[0] > 2000) return;
        }
    }

    private int countDirs(File dir) {
        if (dir == null) return 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;
        int n = 0;
        for (File f : files) {
            if (f.isDirectory() && !f.getName().startsWith(".")) n++;
        }
        return n;
    }

    private void showRecent() {
        final File root = homeDir;
        if (root == null) return;
        final ProgressDialog pd = progress("Loading recent...");
        new Thread(new Runnable() {
            @Override public void run() {
                final List<File> res = new ArrayList<>();
                collectRecent(root, System.currentTimeMillis() - 7L * 24 * 3600 * 1000, res, 0);
                ui.post(new Runnable() {
                    @Override public void run() {
                        pd.dismiss();
                        searchResults.clear();
                        searchResults.addAll(res);
                        searchMode = true;
                        homeMode = false;
                        homeScroll.setVisibility(View.GONE);
                        filesView.setVisibility(View.VISIBLE);
                        selectionMode = false;
                        selected.clear();
                        searchBar.setVisibility(View.VISIBLE);
                        searchText.setText("Recent — " + res.size() + " results");
                        topTitle.setText("Recent");
                        topSub.setText(res.size() + " files");
                        crumbTitle.setText("Recent");
                        refresh();
                    }
                });
            }
        }).start();
    }

    private static void collectRecent(File dir, long cutoff, List<File> out, int depth) {
        if (depth > 6 || out.size() >= 2000) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) collectRecent(f, cutoff, out, depth + 1);
            else if (f.lastModified() >= cutoff) out.add(f);
            if (out.size() >= 3000) return;
        }
    }

    // ---------- Navigation ----------

    private void showHome() {
        homeMode = true;
        drawerOpen = false;
        closeDrawer();
        homeScroll.setVisibility(View.VISIBLE);
        filesView.setVisibility(View.GONE);
        selectionMode = false;
        selected.clear();
        searchMode = false;
        searchResults.clear();
        searchBar.setVisibility(View.GONE);
        updateTopBar();
        updateSelectionUi();
        refreshHomeStats();
    }

    private boolean rootHidden() {
        return getSharedPreferences("cryndal_files", MODE_PRIVATE)
                .getBoolean("hide_root", false);
    }

    /** Android blocks reading "/" for a normal app, so tell the truth instead of failing. */
    private void showNoRootDialog() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("Root folder needs a rooted phone")
                .setMessage("Android does not let an app read the system folders (/) without root access.\n\n"
                        + "This phone is not rooted, so there is nothing to browse here. "
                        + "If you root the phone later (Magisk or su), tell me and I will turn on the real root browser.")
                .setPositiveButton("OK", null)
                .setNeutralButton("Hide Root", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        getSharedPreferences("cryndal_files", MODE_PRIVATE).edit()
                                .putBoolean("hide_root", true).apply();
                        rebuildDrawer();
                        toast("Root entry hidden — bring it back in About");
                    }
                })
                .show();
    }

    private void openDir(File dir) {
        if (dir == null) {
            Dbg.log("openDir: null folder");
            toast("Folder not available");
            return;
        }
        if ("/".equals(dir.getAbsolutePath()) && !Root.available()) {
            showNoRootDialog();
            return;
        }
        Dbg.log("Opening directory: " + dir.getAbsolutePath());
        homeMode = false;
        homeScroll.setVisibility(View.GONE);
        filesView.setVisibility(View.VISIBLE);
        loadDir(dir);
    }

    private void loadDir(File dir) {
        Dbg.log("Loading directory: " + (dir != null ? dir.getName() : "null"));
        if (dir == null) return;
        if (!dir.exists()) {
            toast("Folder not found");
            dir = homeDir;
        }
        if (!dir.isDirectory()) {
            File parent = dir.getParentFile();
            dir = parent != null ? parent : homeDir;
        }
        currentDir = dir;
        searchMode = false;
        searchResults.clear();
        searchBar.setVisibility(View.GONE);
        selectionMode = false;
        selected.clear();
        prefs.edit().putString("lastDir", dir.getAbsolutePath()).apply();
        updateTopBar();
        refresh();
    }

    private void goUp() {
        Dbg.log("Going up: currentDir=" + (currentDir != null ? currentDir.getName() : "null"));
        if (homeMode) { toast("Already at Home"); return; }
        if (selectionMode) { exitSelection(); return; }
        if (searchMode) { exitSearch(); return; }
        if (currentDir == null) return;
        File parent = currentDir.getParentFile();
        if (parent != null && !currentDir.getAbsolutePath().equals("/")) {
            loadDir(parent);
        } else {
            showHome();
        }
    }

    private void updateTopBar() {
        if (homeMode) {
            topTitle.setText("Home");
            topSub.setText(countDirs(homeDir) + " folders");
            crumbTitle.setText("Home");
        } else if (currentDir != null) {
            topTitle.setText(currentDir.getName());
            topSub.setText(countDirs(currentDir) + " folders");
            crumbTitle.setText(currentDir.getName());
        }
    }

    private void refresh() {
        Dbg.log("Refreshing: homeMode=" + homeMode + ", currentDir=" + (currentDir != null ? currentDir.getName() : "null"));
        if (homeMode) { refreshHomeStats(); return; }
        entries.clear();
        if (searchMode) {
            entries.addAll(searchResults);
        } else if (currentDir != null) {
            File[] files = currentDir.listFiles();
            if (files == null) {
                if (hasAccess()) {
                    toast("This folder cannot be read");
                    Dbg.log("listFiles null but access granted: " + currentDir.getAbsolutePath());
                } else {
                    toast("Storage permission needed — grant 'All files access' in Settings, then try again");
                    Dbg.log("listFiles null, no access: " + currentDir.getAbsolutePath());
                }
                files = new File[0];
            } else {
                Dbg.log("listFiles " + currentDir.getAbsolutePath() + " -> " + files.length + " items");
            }
            for (File f : files) {
                if (!showHidden && f.getName().startsWith(".")) continue;
                entries.add(f);
            }
        }
        sortEntries(entries);
        listAdapter.notifyDataSetChanged();
        gridAdapter.notifyDataSetChanged();

        boolean blank = entries.isEmpty();
        emptyView.setVisibility(blank ? View.VISIBLE : View.GONE);
        emptyView.setText(searchMode ? "Nothing found" : "This folder is empty");

        listView.setVisibility(gridMode ? View.GONE : View.VISIBLE);
        gridView.setVisibility(gridMode ? View.VISIBLE : View.GONE);

        updateBreadcrumb();
        updateClipboardBar();
        updateSelectionUi();
    }

    private void sortEntries(List<File> list) {
        Dbg.log("Sorting entries: mode=" + sortMode);
        final int mode = sortMode;
        final boolean asc = sortAsc;
        Collections.sort(list, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                boolean da = a.isDirectory();
                boolean db = b.isDirectory();
                if (da != db) return da ? -1 : 1;
                int r;
                if (mode == 1) {
                    long x = da ? 0 : a.length();
                    long y = db ? 0 : b.length();
                    r = x < y ? -1 : (x > y ? 1 : 0);
                } else if (mode == 2) {
                    long x = a.lastModified();
                    long y = b.lastModified();
                    r = x < y ? -1 : (x > y ? 1 : 0);
                } else if (mode == 3) {
                    r = Util.ext(a).compareToIgnoreCase(Util.ext(b));
                    if (r == 0) r = a.getName().compareToIgnoreCase(b.getName());
                } else {
                    r = a.getName().compareToIgnoreCase(b.getName());
                }
                return asc ? r : -r;
            }
        });
    }

    private void updateBreadcrumb() {
        // crumb title is updated in updateTopBar
    }

    // ---------- Selection / clipboard ----------

    private void enterSelection(File f) {
        Dbg.log("Entering selection: " + f.getName());
        if (selectionMode && selected.size() == 1 && selected.contains(f)) {
            exitSelection();
            return;
        }
        selectionMode = true;
        selected.clear();
        selected.add(f);
        updateSelectionUi();
        listAdapter.notifyDataSetChanged();
        gridAdapter.notifyDataSetChanged();
    }

    private void toggleSelect(File f) {
        Dbg.log("Toggling select: " + f.getName());
        if (selected.contains(f)) selected.remove(f);
        else selected.add(f);
        if (selected.isEmpty()) selectionMode = false;
        updateSelectionUi();
        listAdapter.notifyDataSetChanged();
        gridAdapter.notifyDataSetChanged();
    }

    private void selectAll() {
        Dbg.log("Selecting all: entries size=" + entries.size());
        selected.clear();
        selected.addAll(entries);
        selectionMode = !entries.isEmpty();
        updateSelectionUi();
        listAdapter.notifyDataSetChanged();
        gridAdapter.notifyDataSetChanged();
    }

    private void exitSelection() {
        Dbg.log("Exiting selection");
        selectionMode = false;
        selected.clear();
        updateSelectionUi();
        listAdapter.notifyDataSetChanged();
        gridAdapter.notifyDataSetChanged();
    }

    private void updateSelectionUi() {
        int n = selected.size();
        Dbg.log("Updating selection UI: mode=" + selectionMode + " selectedCount=" + n);
        selectionScroll.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        if (!selectionMode) return;
        selectionCount.setText(n + " selected");
        boolean single = n == 1;
        boolean canUnzip = false;
        if (single) {
            File f = selected.iterator().next();
            canUnzip = !f.isDirectory() && Util.ext(f).equals("zip");
        }
        setEnabled(btnRename, single);
        setEnabled(btnInfo, single);
        setEnabled(btnUnzip, canUnzip);
    }

    private void setEnabled(View v, boolean enabled) {
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1f : 0.4f);
    }

    private void updateClipboardBar() {
        boolean show = clipboardFiles != null && !clipboardFiles.isEmpty();
        clipboardBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            clipboardText.setText((clipboardCut ? "To move" : "Copied")
                    + " " + clipboardFiles.size() + " items — where to paste?");
        }
    }

    private void copySelected(boolean cut) {
        Dbg.log("Copying selected: count=" + selected.size());
        if (selected.isEmpty()) return;
        clipboardFiles = new ArrayList<>(selected);
        clipboardCut = cut;
        selectionMode = false;
        selected.clear();
        updateSelectionUi();
        listAdapter.notifyDataSetChanged();
        gridAdapter.notifyDataSetChanged();
        updateClipboardBar();
        toast(cut ? "Ready to move — paste now" : "Copied — paste now");
    }

    private void doPaste() {
        Dbg.log("DoPaste: cut=" + clipboardCut + ", files=" + clipboardFiles.size());
        if (clipboardFiles == null || clipboardFiles.isEmpty()) return;
        final List<File> src = new ArrayList<>(clipboardFiles);
        final boolean cut = clipboardCut;
        final File dest = homeMode ? homeDir : currentDir;
        if (dest == null) return;

        final ProgressDialog pd = progress(cut ? "Moving..." : "Copying...");
        new Thread(new Runnable() {
            @Override public void run() {
                int ok = 0, fail = 0;
                for (File s : src) {
                    try {
                        File target = unique(new File(dest, s.getName()));
                        if (cut) {
                            boolean sameDir = s.getParentFile() != null
                                    && s.getParentFile().getAbsolutePath().equals(dest.getAbsolutePath());
                            if (sameDir) {
                                copyRec(s, target);
                                deleteRec(s);
                            } else if (!s.renameTo(target)) {
                                copyRec(s, target);
                                deleteRec(s);
                            }
                        } else {
                            copyRec(s, target);
                        }
                        ok++;
                    } catch (Exception e) {
                        fail++;
                    }
                }
                final int okf = ok, failf = fail;
                ui.post(new Runnable() {
                    @Override public void run() {
                        pd.dismiss();
                        if (cut) {
                            clipboardFiles = null;
                            updateClipboardBar();
                        }
                        refresh();
                        String verb = cut ? "moved" : "copied";
                        if (failf == 0) toast(okf + " items " + verb + " done");
                        else toast(okf + " succeeded, " + failf + " failed");
                    }
                });
            }
        }).start();
    }

    private void deleteSelected() {
        Dbg.log("Delete selected: count=" + selected.size());
        if (selected.isEmpty()) return;
        final List<File> items = new ArrayList<>(selected);
        new AlertDialog.Builder(this)
                .setTitle("Delete?")
                .setMessage(items.size() + " items will be permanently deleted. Cannot be undone.")
                .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        final ProgressDialog pd = progress("Deleting...");
                        new Thread(new Runnable() {
                            @Override public void run() {
                                int fail = 0;
                                for (File f : items) if (!deleteRec(f)) fail++;
                                final int failf = fail;
                                ui.post(new Runnable() {
                                    @Override public void run() {
                                        pd.dismiss();
                                        exitSelection();
                                        refresh();
                                        toast(failf == 0 ? "Deleted"
                                                : failf + " items could not be deleted");
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void renameSelected() {
        if (selected.size() != 1) return;
        final File f = selected.iterator().next();
        Dbg.log("Rename selected: name=" + f.getName());
        promptText("Rename", f.getName(), new TextCallback() {
            @Override public void onText(String name) {
                if (name.isEmpty() || name.equals(f.getName())) return;
                File dst = new File(f.getParentFile(), name);
                if (dst.exists()) { toast("An item with this name already exists"); return; }
                if (f.renameTo(dst)) {
                    exitSelection();
                    refresh();
                    toast("Renamed");
                } else {
                    toast("Could not rename");
                }
            }
        });
    }

    private void shareSelected() {
        Dbg.log("Share selected: count=" + selected.size());
        if (selected.isEmpty()) return;
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : selected) {
            if (!f.isDirectory()) uris.add(FileProviderLite.uriFor(f));
        }
        if (uris.isEmpty()) { toast("Folders cannot be shared"); return; }
        Intent send;
        if (uris.size() == 1) {
            send = new Intent(Intent.ACTION_SEND);
            send.putExtra(Intent.EXTRA_STREAM, uris.get(0));
            send.setType(Util.mime(selected.iterator().next()));
        } else {
            send = new Intent(Intent.ACTION_SEND_MULTIPLE);
            send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            send.setType("*/*");
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(send, "Share"));
        } catch (Exception e) {
            toast("Could not share");
        }
    }

    private void showInfo() {
        Dbg.log("Show info for: name=" + ((selected.size() > 0) ? selected.iterator().next().getName() : "none"));
        if (selected.size() != 1) return;
        File f = selected.iterator().next();
        StringBuilder sb = new StringBuilder();
        sb.append("Name: ").append(f.getName()).append("\n\n");
        sb.append("Path: ").append(f.getAbsolutePath()).append("\n\n");
        sb.append("Type: ").append(f.isDirectory() ? "Folder" : Util.mime(f)).append("\n\n");
        if (!f.isDirectory()) {
            sb.append("Size: ").append(Util.formatSize(f.length()))
                    .append(" (").append(f.length()).append(" bytes)\n\n");
        }
        sb.append("Modified: ").append(Util.date(f.lastModified())).append("\n\n");
        sb.append("Readable: ").append(f.canRead() ? "Yes" : "No").append("\n");
        sb.append("Writable: ").append(f.canWrite() ? "Yes" : "No");
        new AlertDialog.Builder(this)
                .setTitle("Details")
                .setMessage(sb.toString())
                .setPositiveButton("OK", null)
                .show();
    }

    private void zipSelected() {
        Dbg.log("Zip selected: count=" + selected.size());
        if (selected.isEmpty()) return;
        final List<File> items = new ArrayList<>(selected);
        File first = items.get(0);
        String baseName;
        if (items.size() == 1) {
            String nm = first.getName();
            int dot = nm.lastIndexOf('.');
            baseName = dot > 0 && !first.isDirectory() ? nm.substring(0, dot) : nm;
        } else {
            baseName = "archive";
        }
        promptText("Zip file name", baseName + ".zip", new TextCallback() {
            @Override public void onText(String name) {
                if (name.isEmpty()) return;
                if (!name.toLowerCase(Locale.US).endsWith(".zip")) name = name + ".zip";
                final String fname = name;
                final File out = new File(homeMode ? homeDir : currentDir, name);
                if (out.exists()) { toast("A file with this name already exists"); return; }
                final ProgressDialog pd = progress("Creating zip...");
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            ArchiveHelper.zipFiles(items, out);
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    pd.dismiss();
                                    exitSelection();
                                    refresh();
                                    toast("Created: " + fname);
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
        });
    }

    private void unzipSelected() {
        Dbg.log("Unzip selected: name=" + ((selected.size() > 0) ? selected.iterator().next().getName() : "none"));
        if (selected.size() != 1) return;
        final File zip = selected.iterator().next();
        if (zip.isDirectory() || !Util.ext(zip).equals("zip")) return;
        String nm = zip.getName();
        String base = nm.substring(0, nm.length() - 4);
        promptText("Where to extract (folder name)", base, new TextCallback() {
            @Override public void onText(String name) {
                if (name.isEmpty()) return;
                final File out = new File(homeMode ? homeDir : currentDir, name);
                final ProgressDialog pd = progress("Extracting...");
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            ArchiveHelper.extractZip(zip, out);
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    pd.dismiss();
                                    selectionMode = false;
                                    selected.clear();
                                    openDir(out);
                                    toast("Extracted");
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
        });
    }

    private boolean isZip(File f) {
        return !f.isDirectory() && Util.ext(f).equals("zip");
    }

    /** Popup menu shown when a file is long-pressed. All options for that one file. */
    private void showFileActions(final File f) {
        final boolean textOrCode = isTextFile(f) || isCodeFile(f);
        final boolean code = isCodeFile(f);

        final List<String> labels = new ArrayList<String>();
        final List<Runnable> acts = new ArrayList<Runnable>();

        labels.add("Open / View");
        acts.add(new Runnable() {
            @Override public void run() { openFile(f); }
        });

        if (textOrCode) {
            labels.add(code ? "View" : "Edit");
            acts.add(new Runnable() {
                @Override public void run() { openText(f, !code); }
            });
        }

        if (isZip(f)) {
            labels.add("Extract here");
            acts.add(new Runnable() {
                @Override public void run() { extractHere(f); }
            });
            labels.add("Extract to folder…");
            acts.add(new Runnable() {
                @Override public void run() {
                    String nm = f.getName();
                    String base = nm.substring(0, nm.length() - 4);
                    promptText("Extract to folder", base, new TextCallback() {
                        @Override public void onText(String name) {
                            if (name.isEmpty()) return;
                            doExtract(f, new File(f.getParentFile(), name));
                        }
                    });
                }
            });
        }

        labels.add("Copy");
        acts.add(new Runnable() {
            @Override public void run() {
                clipboardFiles = new ArrayList<File>();
                clipboardFiles.add(f);
                clipboardCut = false;
                updateClipboardBar();
                selectionMode = false;
                selected.clear();
                updateSelectionUi();
                listAdapter.notifyDataSetChanged();
                gridAdapter.notifyDataSetChanged();
                toast("Copied — paste now");
            }
        });

        labels.add("Move");
        acts.add(new Runnable() {
            @Override public void run() {
                clipboardFiles = new ArrayList<File>();
                clipboardFiles.add(f);
                clipboardCut = true;
                updateClipboardBar();
                selectionMode = false;
                selected.clear();
                updateSelectionUi();
                listAdapter.notifyDataSetChanged();
                gridAdapter.notifyDataSetChanged();
                toast("Ready to move — paste now");
            }
        });

        labels.add("Rename");
        acts.add(new Runnable() {
            @Override public void run() {
                promptText("Rename", f.getName(), new TextCallback() {
                    @Override public void onText(String name) {
                        if (name.isEmpty() || name.equals(f.getName())) return;
                        File dst = new File(f.getParentFile(), name);
                        if (dst.exists()) { toast("An item with this name already exists"); return; }
                        if (f.renameTo(dst)) { refresh(); toast("Renamed"); }
                        else toast("Could not rename");
                    }
                });
            }
        });

        labels.add("Delete");
        acts.add(new Runnable() {
            @Override public void run() {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Delete?")
                        .setMessage("'" + f.getName() + "' will be permanently deleted. Cannot be undone.")
                        .setPositiveButton("Delete", new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int w) {
                                if (deleteRec(f)) { refresh(); toast("Deleted"); }
                                else toast("Could not delete");
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });

        labels.add("Share");
        acts.add(new Runnable() {
            @Override public void run() {
                ArrayList<Uri> uris = new ArrayList<Uri>();
                uris.add(FileProviderLite.uriFor(f));
                Intent send = new Intent(Intent.ACTION_SEND);
                send.putExtra(Intent.EXTRA_STREAM, uris.get(0));
                send.setType(Util.mime(f));
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(send, "Share"));
                } catch (Exception e) {
                    toast("Could not share");
                }
            }
        });

        labels.add("Send over Wi-Fi");
        acts.add(new Runnable() {
            @Override public void run() { openOfflineShare(f); }
        });

        labels.add("Zip");
        acts.add(new Runnable() {
            @Override public void run() {
                String nm = f.getName();
                int dot = nm.lastIndexOf('.');
                String base = dot > 0 ? nm.substring(0, dot) : nm;
                promptText("Zip file name", base + ".zip", new TextCallback() {
                    @Override public void onText(String name) {
                        if (name.isEmpty()) return;
                        if (!name.toLowerCase(Locale.US).endsWith(".zip")) name = name + ".zip";
                        final String fname = name;
                        final File out = new File(homeMode ? homeDir : currentDir, name);
                        if (out.exists()) { toast("A file with this name already exists"); return; }
                        final ProgressDialog pd = progress("Creating zip...");
                        new Thread(new Runnable() {
                            @Override public void run() {
                                try {
                                    List<File> one = new ArrayList<File>();
                                    one.add(f);
                                    ArchiveHelper.zipFiles(one, out);
                                    ui.post(new Runnable() {
                                        @Override public void run() {
                                            pd.dismiss();
                                            refresh();
                                            toast("Created: " + fname);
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
                });
            }
        });

        labels.add("Properties");
        acts.add(new Runnable() {
            @Override public void run() {
                StringBuilder sb = new StringBuilder();
                sb.append("Name: ").append(f.getName()).append("\n\n");
                sb.append("Path: ").append(f.getAbsolutePath()).append("\n\n");
                sb.append("Type: ").append(f.isDirectory() ? "Folder" : Util.mime(f)).append("\n\n");
                if (!f.isDirectory()) {
                    sb.append("Size: ").append(Util.formatSize(f.length()))
                            .append(" (").append(f.length()).append(" bytes)\n\n");
                }
                sb.append("Modified: ").append(Util.date(f.lastModified())).append("\n\n");
                sb.append("Readable: ").append(f.canRead() ? "Yes" : "No").append("\n");
                sb.append("Writable: ").append(f.canWrite() ? "Yes" : "No");
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Details")
                        .setMessage(sb.toString())
                        .setPositiveButton("OK", null)
                        .show();
            }
        });

        String[] items = labels.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle(f.getName())
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int which) {
                        if (which >= 0 && which < acts.size()) acts.get(which).run();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void selectOne(File f) {
        selected.clear();
        selected.add(f);
        selectionMode = true;
        updateSelectionUi();
        listAdapter.notifyDataSetChanged();
        gridAdapter.notifyDataSetChanged();
    }

    private void extractHere(final File zip) {
        String nm = zip.getName();
        String base = nm.toLowerCase(Locale.US).endsWith(".zip")
                ? nm.substring(0, nm.length() - 4) : nm + "_extracted";
        final File out = new File(zip.getParentFile(), base);
        if (out.exists()) {
            final String baseName = base;
            promptText("Folder already exists — extract as", base + "_1", new TextCallback() {
                @Override public void onText(String name) {
                    if (name.isEmpty()) return;
                    doExtract(zip, new File(zip.getParentFile(), name));
                }
            });
            return;
        }
        doExtract(zip, out);
    }

    private void doExtract(final File zip, final File out) {
        final ProgressDialog pd = progress("Extracting...");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ArchiveHelper.extractZip(zip, out);
                    ui.post(new Runnable() {
                        @Override public void run() {
                            pd.dismiss();
                            selectionMode = false;
                            selected.clear();
                            refresh();
                            toast("Extracted to " + out.getName());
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

    private void openFile(File f) {
        String ext = Util.ext(f);

        // Built-in viewers / editors first
        if (ext.equals("zip")) {
            openZipView(f);
            return;
        }
        if (Util.isImage(f)) {
            openImageView(f);
            return;
        }
        if (isTextFile(f)) {
            openText(f, false);
            return;
        }
        if (isCodeFile(f)) {
            openText(f, true);
            return;
        }

        openFileWithIntent(f);
    }

    private boolean isTextFile(File f) {
        if (f.isDirectory()) return false;
        String e = Util.ext(f);
        return e.equals("txt") || e.equals("md") || e.equals("log") || e.equals("csv")
                || e.equals("rtf") || e.equals("epub") || e.equals("ini")
                || e.equals("properties");
    }

    private boolean isCodeFile(File f) {
        if (f.isDirectory()) return false;
        String e = Util.ext(f);
        return e.equals("java") || e.equals("js") || e.equals("ts") || e.equals("py")
                || e.equals("c") || e.equals("cpp") || e.equals("h") || e.equals("kt")
                || e.equals("sh") || e.equals("php") || e.equals("rb") || e.equals("go")
                || e.equals("rs") || e.equals("sql") || e.equals("yml") || e.equals("yaml")
                || e.equals("gradle") || e.equals("vue") || e.equals("svelte") || e.equals("css")
                || e.equals("json") || e.equals("xml") || e.equals("html") || e.equals("htm");
    }

    private void openText(File f, boolean edit) {
        Intent i = new Intent(this, TextActivity.class);
        i.putExtra("path", f.getAbsolutePath());
        i.putExtra("name", f.getName());
        i.putExtra("edit", edit);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("Could not open: " + e.getMessage());
        }
    }

    private void openZipView(File zip) {
        Intent i = new Intent(this, ZipViewActivity.class);
        i.putExtra("path", zip.getAbsolutePath());
        i.putExtra("name", zip.getName());
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("Could not open zip: " + e.getMessage());
        }
    }

    private void openImageView(File f) {
        Intent i = new Intent(this, ImageViewActivity.class);
        i.putExtra("path", f.getAbsolutePath());
        i.putExtra("name", f.getName());
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("Could not open image: " + e.getMessage());
        }
    }

    private void openOfflineShare(File f) {
        Intent i = new Intent(this, ShareActivity.class);
        i.putExtra("path", f.getAbsolutePath());
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("Could not start share: " + e.getMessage());
        }
    }

    /** Fallback: open with another app (APK, audio, video, unknown types). */
    private void openFileWithIntent(File f) {
        String mime = Util.mime(f);
        Uri uri = FileProviderLite.uriFor(f);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            i.setClipData(ClipData.newRawUri(f.getName(), uri));
        } catch (Exception ignored) {}
        try {
            startActivity(Intent.createChooser(i, "Open"));
        } catch (Exception e) {
            toast("No app to open (" + mime + ")");
        }
    }

    // ---------- Search ----------

    private void promptSearch() {
        final File root = homeMode ? homeDir : currentDir;
        promptText("Search (" + root.getName() + " inside)", "", new TextCallback() {
            @Override public void onText(String q) {
                if (q.isEmpty()) return;
                doSearch(q, root);
            }
        });
    }

    private void doSearch(final String q, final File root) {
        if (root == null) return;
        final ProgressDialog pd = progress("Searching...");
        new Thread(new Runnable() {
            @Override public void run() {
                final List<File> results = new ArrayList<>();
                find(root, q.toLowerCase(Locale.US), results, 0);
                ui.post(new Runnable() {
                    @Override public void run() {
                        pd.dismiss();
                        searchResults.clear();
                        searchResults.addAll(results);
                        searchMode = true;
                        homeMode = false;
                        homeScroll.setVisibility(View.GONE);
                        filesView.setVisibility(View.VISIBLE);
                        selectionMode = false;
                        selected.clear();
                        searchBar.setVisibility(View.VISIBLE);
                        searchText.setText("\"" + q + "\" — " + results.size() + " results");
                        topTitle.setText("Search");
                        topSub.setText(results.size() + " results");
                        crumbTitle.setText("Search");
                        refresh();
                    }
                });
            }
        }).start();
    }

    private static void find(File dir, String q, List<File> out, int depth) {
        Dbg.log("Searching in: dir=" + (dir != null ? dir.getName() : "null") + ", query='" + q + "'");
        if (out.size() >= 3000 || depth > 30) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.getName().toLowerCase(Locale.US).contains(q)) out.add(f);
            if (out.size() >= 3000) return;
            if (f.isDirectory() && !f.getName().startsWith(".")) {
                find(f, q, out, depth + 1);
            }
        }
    }

    private void exitSearch() {
        searchMode = false;
        searchResults.clear();
        searchBar.setVisibility(View.GONE);
        if (homeMode) {
            updateTopBar();
        } else {
            updateTopBar();
            refresh();
        }
    }

    // ---------- Menus ----------

    private void showOverflow(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        android.view.Menu m = pm.getMenu();
        android.view.SubMenu sort = m.addSubMenu(0, 0, 0, "Sort");
        sort.add(0, 101, 0, (sortMode == 0 ? "✓ " : "") + "By name");
        sort.add(0, 102, 1, (sortMode == 1 ? "✓ " : "") + "By size");
        sort.add(0, 103, 2, (sortMode == 2 ? "✓ " : "") + "By date");
        sort.add(0, 104, 3, (sortMode == 3 ? "✓ " : "") + "By type");

        m.add(0, 105, 1, sortAsc ? "Order: Ascending ↑" : "Order: Descending ↓");
        m.add(0, 106, 2, "New folder");
        m.add(0, 107, 3, "New file");
        m.add(0, 108, 4, gridMode ? "List view" : "Grid view");
        m.add(0, 109, 5, showHidden ? "Hide hidden files" : "Show hidden files");
        m.add(0, 110, 6, "Bookmarks");
        m.add(0, 111, 7, "Storage info");
        m.add(0, 112, 8, "About");
        m.add(0, 113, 9, "Storage access");
        m.add(0, 114, 10, "Debug log");
        m.add(0, 115, 11, "Send this folder (Wi-Fi)");
        m.add(0, 116, 12, "Check for updates");

        int theme = prefs.getInt("theme", 0);
        android.view.SubMenu th = m.addSubMenu(0, 0, 11, "Theme");
        th.add(0, 120, 0, (theme == 0 ? "✓ " : "") + "Follow system");
        th.add(0, 121, 1, (theme == 1 ? "✓ " : "") + "Light");
        th.add(0, 122, 2, (theme == 2 ? "✓ " : "") + "Dark");

        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(android.view.MenuItem item) {
                handleMenu(item.getItemId());
                return true;
            }
        });
        pm.show();
    }

    private void showNewMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 106, 0, "New folder");
        pm.getMenu().add(0, 107, 1, "New file");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(android.view.MenuItem item) {
                handleMenu(item.getItemId());
                return true;
            }
        });
        pm.show();
    }

    private void handleMenu(int id) {
        switch (id) {
            case 101: sortMode = 0; saveViewPrefs(); refresh(); break;
            case 102: sortMode = 1; saveViewPrefs(); refresh(); break;
            case 103: sortMode = 2; saveViewPrefs(); refresh(); break;
            case 104: sortMode = 3; saveViewPrefs(); refresh(); break;
            case 105: sortAsc = !sortAsc; saveViewPrefs(); refresh(); break;
            case 106: newFolder(); break;
            case 107: newFile(); break;
            case 108:
                gridMode = !gridMode;
                saveViewPrefs();
                if (homeMode) openDir(homeDir); else refresh();
                break;
            case 109: showHidden = !showHidden; saveViewPrefs(); refresh(); break;
            case 110: toggleDrawer(); break;
            case 111: showStorageInfo(); break;
            case 112: showAbout(); break;
            case 113: openAllFilesSettings(); break;
            case 114: showDebugLog(); break;
            case 115:
                if (homeMode || currentDir == null) toast("Open a folder first");
                else openOfflineShare(currentDir);
                break;
            case 116: checkUpdates(true); break;
            case 120: setThemeMode(0); break;
            case 121: setThemeMode(1); break;
            case 122: setThemeMode(2); break;
            default: break;
        }
    }

    private void setThemeMode(int mode) {
        prefs.edit().putInt("theme", mode).apply();
        Dbg.log("theme changed to " + mode);
        recreate();
    }

    private void saveViewPrefs() {
        prefs.edit()
                .putBoolean("grid", gridMode)
                .putBoolean("showHidden", showHidden)
                .putInt("sortMode", sortMode)
                .putBoolean("sortAsc", sortAsc)
                .apply();
    }

    private void newFolder() {
        final File base = homeMode ? homeDir : currentDir;
        promptText("New folder", "", new TextCallback() {
            @Override public void onText(String name) {
                if (name.isEmpty()) return;
                File d = new File(base, name);
                if (d.exists()) { toast("An item with this name already exists"); return; }
                if (d.mkdirs()) { refresh(); toast("Folder created"); }
                else toast("Could not create");
            }
        });
    }

    private void newFile() {
        final File base = homeMode ? homeDir : currentDir;
        promptText("New file name (e.g., note.txt)", "", new TextCallback() {
            @Override public void onText(String name) {
                if (name.isEmpty()) return;
                File d = new File(base, name);
                if (d.exists()) { toast("An item with this name already exists"); return; }
                try {
                    if (d.createNewFile()) { refresh(); toast("File created"); }
                    else toast("Could not create");
                } catch (IOException e) {
                    toast("Could not create: " + e.getMessage());
                }
            }
        });
    }

    private void showStorageInfo() {
        try {
            StatFs st = new StatFs(homeDir.getAbsolutePath());
            long total = st.getTotalBytes();
            long free = st.getAvailableBytes();
            String msg = "Total: " + Util.formatSize(total)
                    + "\nFree: " + Util.formatSize(free)
                    + "\nUsed: " + Util.formatSize(total - free)
                    + "\n\nStorage path:\n" + homeDir.getAbsolutePath();
            new AlertDialog.Builder(this).setTitle("Storage").setMessage(msg)
                    .setPositiveButton("OK", null).show();
        } catch (Exception e) {
            toast("Info not available");
        }
    }

    private void showAbout() {
        String version = "1.1";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        String msg = "Cryndal Files " + version + "\n\n"
                + "A fast, simple file manager for Android.\n\n"
                + "What you can do\n"
                + "• Browse every folder on internal storage and SD card\n"
                + "• List and grid view, sort by name, size, date or type\n"
                + "• Copy, move, rename, delete and share files\n"
                + "• Create, zip and extract archives\n"
                + "• Search inside any folder\n"
                + "• Image previews, bigger icons for pictures and audio\n"
                + "• Bookmarks, recent files and storage overview\n"
                + "• Dark and light theme\n\n"
                + "Send and receive files\n"
                + "• Wi-Fi Direct: two phones connect directly, no router or internet needed\n"
                + "• Same Wi-Fi or hotspot: both phones on one network\n"
                + "• Browser: open a link on a PC and download the files\n"
                + "• Files arrive in Download/CryndalShare, with live progress on both phones\n"
                + "• A file with the same name is never overwritten\n\n"
                + "Made by Cryndal Software.\n"
                + "© 2026 Cryndal\n\n"
                + "Package: " + getPackageName();
        new AlertDialog.Builder(this).setTitle("About").setMessage(msg)
                .setPositiveButton("Close", null)
                .setNeutralButton(rootHidden() ? "Show Root" : "Hide Root",
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int w) {
                                getSharedPreferences("cryndal_files", MODE_PRIVATE).edit()
                                        .putBoolean("hide_root", !rootHidden()).apply();
                                rebuildDrawer();
                                toast(rootHidden() ? "Root entry hidden" : "Root entry shown");
                            }
                        })
                .show();
    }

    // ---------- update ----------

    /** Called on every launch; the network part runs on its own thread. */
    private void checkUpdates() {
        checkUpdates(false);
    }

    /** Manual check from the menu: shows progress and says when there is nothing new. */
    private void checkUpdates(final boolean manual) {
        final ProgressDialog pd = manual ? new ProgressDialog(this) : null;
        if (pd != null) {
            pd.setMessage("Checking for updates…");
            pd.setIndeterminate(true);
            pd.setCancelable(true);
            pd.show();
        }
        UpdateChecker.check(this, new UpdateChecker.Result() {
            @Override public void done(String version, String apkUrl) {
                if (pd != null) {
                    try { pd.dismiss(); } catch (Exception ignored) { }
                }
                if (isFinishing() || isDestroyed()) return;
                if (version == null) {
                    if (manual) {
                        toast("You have the latest version ("
                                + UpdateChecker.currentVersion(MainActivity.this) + ")");
                    }
                    return;
                }
                showUpdate(version, apkUrl);
            }
        });
    }

    private void showUpdate(final String version, final String apkUrl) {
        new AlertDialog.Builder(this)
                .setTitle("Update available")
                .setMessage("Cryndal Files " + version + " is available.\n\n"
                        + "Download the new version and install it over this one. "
                        + "Files and settings stay as they are.")
                .setPositiveButton("Download", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (apkUrl == null) {
                            try {
                                startActivity(new Intent(Intent.ACTION_VIEW,
                                        Uri.parse(UpdateChecker.REPO + "/releases")));
                            } catch (Exception e) {
                                toast("Open " + UpdateChecker.REPO + "/releases");
                            }
                        } else {
                            downloadUpdate(version, apkUrl);
                        }
                    }
                })
                .setNegativeButton("Later", null)
                .show();
    }

    private void downloadUpdate(final String version, final String url) {
        final ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("Downloading update");
        pd.setMessage(version);
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setIndeterminate(true);
        pd.setCancelable(true);
        pd.show();
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection c = null;
                InputStream in = null;
                FileOutputStream fos = null;
                final File out = new File(getCacheDir(), "CryndalFiles-" + version + ".apk");
                try {
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(30000);
                    c.setRequestProperty("User-Agent", "CryndalFiles");
                    int code = c.getResponseCode();
                    if (code != 200) throw new IOException("HTTP " + code);
                    final long total = c.getContentLength();
                    in = c.getInputStream();
                    fos = new FileOutputStream(out);
                    byte[] buf = new byte[64 * 1024];
                    long done = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            ui.post(new Runnable() {
                                @Override public void run() { pd.setProgress(pct); }
                            });
                        }
                    }
                    fos.close();
                    fos = null;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            try { pd.dismiss(); } catch (Exception ignored) { }
                            installApk(out);
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            try { pd.dismiss(); } catch (Exception ignored) { }
                            toast("Update download failed: " + e.getMessage());
                        }
                    });
                } finally {
                    try { if (fos != null) fos.close(); } catch (Exception ignored) { }
                    try { if (in != null) in.close(); } catch (Exception ignored) { }
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }

    private void installApk(File f) {
        if (!f.exists() || f.length() == 0) {
            toast("Downloaded file is empty");
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(FileProviderLite.uriFor(f),
                    "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("Could not open the installer: " + e.getMessage());
        }
    }

    private static class DrawerItem {
        String title;
        String sub;
        int icon;
        int bg;
        boolean bar;
        int progress;
        File target;
        int action;
        String toast;
        boolean bookmark;
        DrawerItem(String t, String s, int ic, int b, File target, int action) {
            title = t; sub = s; icon = ic; bg = b; target = target; action = action;
        }
        DrawerItem(String t, String s, int ic, int b, File target, int action, String toast) {
            this(t, s, ic, b, target, action);
            this.toast = toast;
        }
    }

    private final List<DrawerItem> drawerItems = new ArrayList<>();

    private void setupDrawer() {
        rebuildDrawer();
    }

    private File publicDir(String type) {
        File base = Environment.getExternalStorageDirectory();
        if (base == null) base = new File("/storage/emulated/0");
        File d = new File(base, type);
        if (d.exists()) return d;
        if (type.equals(Environment.DIRECTORY_DOWNLOADS)) {
            File alt = new File(base, "Downloads");
            if (alt.exists()) return alt;
        }
        if (type.equals(Environment.DIRECTORY_DOCUMENTS)) {
            File alt = new File(base, "Doc");
            if (alt.exists()) return alt;
        }
        try {
            File e = Environment.getExternalStoragePublicDirectory(type);
            if (e != null && e.exists()) return e;
            if (e != null) return e;
        } catch (Throwable ignored) {
        }
        return d;
    }

    private void rebuildDrawer() {
        drawerItems.clear();
        drawerItems.add(new DrawerItem("Home", homeDir.getAbsolutePath(), R.drawable.ic_home_w, R.drawable.bg_icon_teal, homeDir, ACTION_DIR));
        drawerItems.add(new DrawerItem("Internal storage", homeDir.getAbsolutePath(), R.drawable.ic_phone_w, R.drawable.bg_icon_teal, homeDir, ACTION_DIR));
        File disk = new File("/storage/4E03-0CF2");
        if (disk.exists()) {
            drawerItems.add(new DrawerItem("disk", disk.getAbsolutePath(), R.drawable.ic_sd_w, R.drawable.bg_icon_teal, disk, ACTION_DIR));
        }
        if (!rootHidden()) {
            drawerItems.add(new DrawerItem("Root", "/", R.drawable.ic_hash_w, R.drawable.bg_icon_teal, new File("/"), ACTION_DIR));
        }
        File downloadDir = publicDir(Environment.DIRECTORY_DOWNLOADS);
        File audioDir = publicDir(Environment.DIRECTORY_MUSIC);
        File videoDir = publicDir(Environment.DIRECTORY_MOVIES);
        File imageDir = publicDir(Environment.DIRECTORY_PICTURES);
        File docDir = publicDir(Environment.DIRECTORY_DOCUMENTS);
        drawerItems.add(new DrawerItem("Download", "Download", R.drawable.ic_download_w, R.drawable.bg_icon_teal, downloadDir, ACTION_DOWNLOAD));
        drawerItems.add(new DrawerItem("Audio", "Music", R.drawable.ic_music_w, R.drawable.bg_icon_orange, audioDir, ACTION_AUDIO));
        drawerItems.add(new DrawerItem("Video", "Movies", R.drawable.ic_video_w, R.drawable.bg_icon_red, videoDir, ACTION_VIDEO));
        drawerItems.add(new DrawerItem("Image", "Pictures", R.drawable.ic_image_w, R.drawable.bg_icon_teal, imageDir, ACTION_IMAGE));
        drawerItems.add(new DrawerItem("Document", "Documents", R.drawable.ic_doc_w, R.drawable.bg_icon_beige, docDir, ACTION_DOCUMENT));
        drawerItems.add(new DrawerItem("All Files", homeDir.getAbsolutePath(), R.drawable.ic_allfiles_w, R.drawable.bg_icon_grayblue, homeDir, ACTION_DIR));
        drawerItems.add(new DrawerItem("Recent", "Last 7 days", R.drawable.ic_clock_w, R.drawable.bg_icon_green, null, ACTION_RECENT));
        drawerItems.add(new DrawerItem("Recycle bin", "Empty", R.drawable.ic_trash_w, R.drawable.bg_icon_tan, null, ACTION_TOAST, "Recycle bin is empty"));
        drawerItems.add(new DrawerItem("WhatsApp", "Not available", R.drawable.ic_whatsapp_w, R.drawable.bg_icon_green, null, ACTION_TOAST, "WhatsApp not found"));
        drawerItems.add(new DrawerItem("Debug log", "Tap to see what happens", R.drawable.ic_doc_w, R.drawable.bg_icon_grayblue, null, ACTION_DEBUG));
        for (String p : getBookmarks()) {
            DrawerItem bi = new DrawerItem(new File(p).getName(), p, R.drawable.ic_bookmark_w, R.drawable.bg_icon_teal, new File(p), ACTION_DIR);
            bi.bookmark = true;
            drawerItems.add(bi);
        }
        drawerRows.removeAllViews();
        for (DrawerItem it : drawerItems) {
            final DrawerItem item = it;
            Dbg.log("drawer item: '" + item.title + "' action=" + item.action
                    + " target=" + (item.target == null ? "null" : item.target.getAbsolutePath()));
            View row = getLayoutInflater().inflate(R.layout.item_drawer, drawerRows, false);
            ImageView icon = row.findViewById(R.id.dIcon);
            icon.setImageResource(item.icon);
            icon.setBackgroundResource(item.bg);
            TextView t = row.findViewById(R.id.dTitle);
            t.setText(item.title);
            TextView s = row.findViewById(R.id.dSub);
            s.setText(item.sub);
            ProgressBar bar = row.findViewById(R.id.dBar);
            if (item.bar) {
                bar.setVisibility(View.VISIBLE);
                bar.setProgress(item.progress);
            } else {
                bar.setVisibility(View.GONE);
            }
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    activateDrawerItem(item);
                }
            });
            if (item.bookmark) {
                row.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override public boolean onLongClick(View v) {
                        if (item.target != null) {
                            removeBookmark(item.target.getAbsolutePath());
                            rebuildDrawer();
                            toast("Removed");
                        }
                        return true;
                    }
                });
            }
            drawerRows.addView(row);
        }
    }

    private void toggleDrawer() {
        if (drawerOpen) closeDrawer(); else openDrawer();
    }

    private void activateDrawerItem(final DrawerItem item) {
        try {
            Dbg.log("drawer tap: '" + item.title + "' action=" + item.action
                    + " target=" + (item.target == null ? "null" : item.target.getAbsolutePath()));
            if (item.action == ACTION_RECENT) {
                closeDrawer();
                showRecent();
                return;
            }
            if (item.action == ACTION_TOAST) {
                closeDrawer();
                toast(item.toast == null ? item.title : item.toast);
                return;
            }
            if (item.action == ACTION_DEBUG) {
                closeDrawer();
                showDebugLog();
                return;
            }
            File dir = resolveDir(item);
            if (dir == null) {
                closeDrawer();
                toast(item.title + ": folder not found");
                Dbg.log("drawer tap: no usable folder for " + item.title);
                showDebugLog();
                return;
            }
            closeDrawer();
            openDir(dir);
            Dbg.log("drawer tap: opening " + dir.getAbsolutePath());
        } catch (Throwable t) {
            Dbg.logError("drawer tap '" + item.title + "'", t);
            toast("Error: " + t);
        }
    }

    /** First folder that really exists for this drawer row, or null. */
    private File resolveDir(DrawerItem item) {
        List<File> tries = new ArrayList<File>();
        if (item.target != null) tries.add(item.target);

        File ext = Environment.getExternalStorageDirectory();
        if (ext == null) ext = new File("/storage/emulated/0");

        String name = folderNameFor(item);
        if (name != null) {
            tries.add(new File(ext, name));
            tries.add(new File("/storage/emulated/0/" + name));
            tries.add(new File("/sdcard/" + name));
            if (name.equals("Download")) tries.add(new File(ext, "Downloads"));
            if (name.equals("Documents")) tries.add(new File(ext, "Doc"));
        }
        for (File f : tries) {
            dumpDirState("  candidate", f);
        }
        for (File f : tries) {
            if (f != null && f.exists() && f.isDirectory()) return f;
        }
        return tries.isEmpty() ? null : tries.get(0);
    }

    private String folderNameFor(DrawerItem item) {
        switch (item.action) {
            case ACTION_DOWNLOAD: return Environment.DIRECTORY_DOWNLOADS;
            case ACTION_AUDIO: return Environment.DIRECTORY_MUSIC;
            case ACTION_VIDEO: return Environment.DIRECTORY_MOVIES;
            case ACTION_IMAGE: return Environment.DIRECTORY_PICTURES;
            case ACTION_DOCUMENT: return Environment.DIRECTORY_DOCUMENTS;
            default: break;
        }
        String t = item.title == null ? "" : item.title.toLowerCase(Locale.US);
        if (t.equals("download")) return Environment.DIRECTORY_DOWNLOADS;
        if (t.equals("audio")) return Environment.DIRECTORY_MUSIC;
        if (t.equals("video")) return Environment.DIRECTORY_MOVIES;
        if (t.equals("image")) return Environment.DIRECTORY_PICTURES;
        if (t.equals("document")) return Environment.DIRECTORY_DOCUMENTS;
        if (t.equals("home") || t.equals("internal storage") || t.equals("all files")) return "";
        return null;
    }

    private void openDrawer() {
        drawerOpen = true;
        rebuildDrawer();
        scrim.setVisibility(View.VISIBLE);
        drawerPanel.setVisibility(View.VISIBLE);
        drawerPanel.bringToFront();
        Dbg.log("drawer opened, rows=" + drawerRows.getChildCount());
    }

    private void closeDrawer() {
        drawerOpen = false;
        drawerPanel.setVisibility(View.GONE);
        scrim.setVisibility(View.GONE);
    }

    // ---------- Bookmarks ----------

    private List<String> getBookmarks() {
        ArrayList<String> out = new ArrayList<>();
        String s = prefs.getString("bookmarks", "");
        if (s.isEmpty()) return out;
        for (String p : s.split("\n")) if (!p.isEmpty()) out.add(p);
        return out;
    }

    private void saveBookmarks(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String p : list) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(p);
        }
        prefs.edit().putString("bookmarks", sb.toString()).apply();
    }

    private void addBookmarkDialog() {
        final List<String> bms = getBookmarks();
        String p;
        if (homeMode) {
            p = homeDir.getAbsolutePath();
        } else {
            if (currentDir == null) return;
            p = currentDir.getAbsolutePath();
        }
        if (bms.contains(p)) {
            toast("Already in bookmarks");
            return;
        }
        bms.add(p);
        saveBookmarks(bms);
        toast("Added to bookmarks");
    }

    private void removeBookmark(String path) {
        List<String> bms = getBookmarks();
        bms.remove(path);
        saveBookmarks(bms);
    }

    // ---------- Permissions ----------

    private boolean hasAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            return Environment.isExternalStorageManager();
        }
        if (Build.VERSION.SDK_INT >= 23) {
            return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private void ensureAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            new AlertDialog.Builder(this)
                    .setTitle("Storage permission needed")
                    .setMessage(" File manager needs to view, copy, delete and create all files on phone. "
                            + "'Access to manage all files' permission needed.\n\nFind Cryndal Files on the next screen "
                            + "'Access to manage all files' turned on.")
                    .setPositiveButton("Grant permission", new android.content.DialogInterface.OnClickListener() {
                        @Override public void onClick(android.content.DialogInterface d, int w) {
                            openAllFilesSettings();
                        }
                    })
                    .setNegativeButton("Later", null)
                    .show();
        } else if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERM);
        }
    }

    private void openAllFilesSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception e2) {
                toast("Settings could not be opened");
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_PERM) {
            if (homeMode) refreshHomeStats(); else refresh();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasAccess()) {
            if (homeMode) refreshHomeStats();
            else if (currentDir != null) refresh();
        }
    }

    // ---------- Dialogs / helpers ----------

    private ProgressDialog progress(String msg) {
        ProgressDialog pd = new ProgressDialog(this);
        pd.setMessage(msg);
        pd.setCancelable(false);
        pd.show();
        return pd;
    }

    private void promptText(String title, String initial, final TextCallback cb) {
        Dbg.log("Prompt text: title=" + title + ", initial='" + initial + "'");
        final EditText et = new EditText(this);
        et.setText(initial);
        if (initial != null) et.setSelection(initial.length());
        et.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("OK", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        cb.onText(et.getText().toString().trim());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ---------- Debug ----------

    private String safeManager() {
        if (Build.VERSION.SDK_INT < 30) return "n/a";
        try {
            return String.valueOf(Environment.isExternalStorageManager());
        } catch (Throwable t) {
            return "err:" + t;
        }
    }

    private void installCrashLogger() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                Dbg.log("CRASH on thread " + t.getName());
                Dbg.logError("crash", e);
                if (previous != null) previous.uncaughtException(t, e);
            }
        });
    }

    private void showDebugLog() {
        dumpDirState("homeDir", homeDir);
        dumpDirState("/storage/emulated/0", new File("/storage/emulated/0"));
        dumpDirState("/sdcard", new File("/sdcard"));
        dumpDirState("app external", getExternalFilesDir(null));
        Dbg.log("isExternalStorageManager=" + safeManager());
        File storageRoot = new File("/storage");
        String[] vols = storageRoot.list();
        Dbg.log("/storage -> " + (vols == null ? "null" : joinNames(vols)));

        String text = Dbg.dump();
        final TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(10);
        tv.setTextColor(0xFFE0E0E0);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        int pad = (int) (12 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad, pad, pad);

        ScrollView sc = new ScrollView(this);
        sc.addView(tv);

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Debug log")
                .setView(sc)
                .setPositiveButton("Copy", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("Cryndal log", Dbg.dump()));
                            toast("Log copied — paste it in the chat");
                        }
                    }
                })
                .setNeutralButton("Clear", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        Dbg.clear();
                        toast("Log cleared");
                    }
                })
                .setNegativeButton("Close", null);
        b.show();
    }

    private void dumpDirState(String label, File dir) {        if (dir == null) {
            Dbg.log(label + ": null");
            return;
        }
        String[] list = null;
        try {
            list = dir.list();
        } catch (Throwable t) {
            Dbg.log(label + ": list() threw " + t);
            return;
        }
        Dbg.log(label + ": path=" + dir.getAbsolutePath()
                + " exists=" + dir.exists()
                + " dir=" + dir.isDirectory()
                + " canRead=" + dir.canRead()
                + " entries=" + (list == null ? "null" : String.valueOf(list.length)));
    }

    private static String joinNames(String[] names) {
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(n);
        }
        return sb.toString();
    }

    private static boolean deleteRec(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) for (File c : children) deleteRec(c);
        }
        return f.delete();
    }

    private static void copyRec(File src, File dst) throws IOException {
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("mkdir " + dst.getName());
            File[] children = src.listFiles();
            if (children != null) for (File c : children) copyRec(c, new File(dst, c.getName()));
        } else {
            File parent = dst.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileInputStream in = new FileInputStream(src);
            FileOutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
            } finally {
                try { in.close(); } catch (Exception ignored) {}
                try { out.close(); } catch (Exception ignored) {}
            }
            try { dst.setLastModified(src.lastModified()); } catch (Exception ignored) {}
        }
    }

    private static File unique(File f) {
        if (!f.exists()) return f;
        String name = f.getName();
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        File parent = f.getParentFile();
        int i = 1;
        while (i < 100000) {
            File t = new File(parent, base + " (" + i + ")" + ext);
            if (!t.exists()) return t;
            i++;
        }
        return f;
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) { closeDrawer(); return; }
        if (selectionMode) { exitSelection(); return; }
        if (searchMode) { exitSearch(); return; }
        if (!homeMode) {
            File parent = currentDir != null ? currentDir.getParentFile() : null;
            if (currentDir != null && parent != null && !currentDir.getAbsolutePath().equals("/")) {
                loadDir(parent);
                return;
            }
            showHome();
            return;
        }
        super.onBackPressed();
    }
}