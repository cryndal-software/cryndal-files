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
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.wifi.p2p.WifiP2pDevice;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * "Received" screen: keep it open on the receiving phone. The other phone finds
 * this phone by name (Wi-Fi Direct by default, or the same Wi-Fi) and sends the
 * files into Download/CryndalShare.
 */
public class ReceiveActivity extends Activity {

    private static final int REQ_PERM = 78;
    private static final int PORT_BASE = 8090;

    private final ReceiveServer server = new ReceiveServer();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<File> received = new ArrayList<File>();

    private WifiDirect direct;
    private TextView nameText;
    private TextView stateText;
    private TextView statusText;
    private TextView progressText;
    private LinearLayout listBox;
    private int port = -1;

    public int getServerPort() {
        return port;
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Ui.themed(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        direct = new WifiDirect(this);
        direct.setListener(new WifiDirect.Listener() {
            @Override public void onPeers(List<WifiP2pDevice> peers) { }
            @Override public void onConnected(final String ownerIp, final boolean isGroupOwner) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        String connected = isGroupOwner
                                ? "A phone connected (owner). Waiting for files…"
                                : "Connected as guest. Waiting for files…";
                        statusText.setText(connected + "\n" + ipPortLine());
                    }
                });
            }
            @Override public void onState(final String text) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        stateText.setText(text);
                    }
                });
            }
        });

        int bg = Ui.color(this, R.color.bg);
        int card = Ui.color(this, R.color.card);
        int textPrimary = Ui.color(this, R.color.textPrimary);
        int textSecondary = Ui.color(this, R.color.textSecondary);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(Ui.topBar(this, "Received", null));

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 20));
        scroll.addView(content);

        // Radar + name
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setBackground(Ui.rounded(this, card, 18));
        hero.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 16));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 12));
        hero.setLayoutParams(hLp);

        FrameLayout radar = new FrameLayout(this);
        int size = Ui.dp(this, 150);
        radar.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        PulseView pulse = new PulseView(this);
        pulse.setColor(Ui.color(this, R.color.teal));
        radar.addView(pulse, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_download_w);
        icon.setColorFilter(Ui.color(this, R.color.teal));
        int is = Ui.dp(this, 52);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(is, is);
        ilp.gravity = Gravity.CENTER;
        radar.addView(icon, ilp);
        hero.addView(radar);

        TextView label = new TextView(this);
        label.setText("THIS PHONE");
        label.setTextSize(11);
        label.setTextColor(Ui.color(this, R.color.sectionHeader));
        label.setLetterSpacing(0.1f);
        hero.addView(label);

        nameText = new TextView(this);
        nameText.setTextSize(22);
        nameText.setTypeface(Typeface.DEFAULT_BOLD);
        nameText.setTextColor(textPrimary);
        nameText.setGravity(Gravity.CENTER);
        nameText.setPadding(Ui.dp(this, 16), Ui.dp(this, 2), Ui.dp(this, 16), 0);
        hero.addView(nameText);

        stateText = new TextView(this);
        stateText.setTextSize(12);
        stateText.setTextColor(Ui.color(this, R.color.teal));
        stateText.setGravity(Gravity.CENTER);
        stateText.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), 0);
        hero.addView(stateText);

        hero.addView(Ui.ghostAction(this, "Change name", R.color.teal,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { askName(); }
                }));
        content.addView(hero);

        statusText = new TextView(this);
        statusText.setTextSize(13);
        statusText.setTextColor(textSecondary);
        statusText.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 10));
        statusText.setLayoutParams(sLp);
        content.addView(statusText);

        progressText = new TextView(this);
        progressText.setTextSize(14);
        progressText.setTypeface(Typeface.DEFAULT_BOLD);
        progressText.setTextColor(Ui.color(this, R.color.teal));
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pLp.setMargins(Ui.dp(this, 4), 0, 0, Ui.dp(this, 10));
        progressText.setLayoutParams(pLp);
        content.addView(progressText);

        TextView listTitle = new TextView(this);
        listTitle.setText("RECEIVED FILES");
        listTitle.setTextSize(12);
        listTitle.setTextColor(Ui.color(this, R.color.sectionHeader));
        listTitle.setLetterSpacing(0.1f);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.setMargins(Ui.dp(this, 4), 0, 0, Ui.dp(this, 8));
        listTitle.setLayoutParams(lLp);
        content.addView(listTitle);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);

        root.addView(scroll);
        setContentView(root);

        nameText.setText(Net.deviceName(this));

        server.setListener(new ReceiveServer.Listener() {
            @Override public void onStatus(final String line) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        statusText.setText(line);
                        updateWaiting();
                    }
                });
            }
            @Override public void onProgress(final String name, final long done, final long total) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        int pct = total > 0 ? (int) (done * 100 / total) : 0;
                        progressText.setText(name + "  " + pct + "%  ("
                                + Util.formatSize(done) + " / " + Util.formatSize(total) + ")");
                    }
                });
            }
            @Override public void onSaved(final File file) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        received.add(file);
                        progressText.setText("");
                        rebuildList();
                        toast("Saved: " + file.getName());
                    }
                });
            }
        });

        startServer();
        startDirect();
        rebuildList();
    }

    private void startServer() {
        try {
            port = server.start(Net.deviceName(this), PORT_BASE);
            updateWaiting();
        } catch (Exception e) {
            statusText.setText("Could not start receiving: " + e.getMessage());
        }
    }

    /** Makes this phone visible to Wi-Fi Direct senders. */
    private void startDirect() {
        if (!direct.isSupported()) {
            stateText.setText("Wi-Fi Direct not available - use the Wi-Fi tab on the other phone");
            return;
        }
        if (!WifiDirect.hasPermissions(this)) {
            requestPermissions(WifiDirect.permissions(), REQ_PERM);
            stateText.setText("Allow nearby devices to be found");
            return;
        }
        direct.start();
        direct.createGroup();
        stateText.setText("Wi-Fi Direct ready");
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_PERM) startDirect();
    }

    private void updateWaiting() {
        if (port <= 0) return;
        String ip = Net.localIp();
        if (ip == null) {
            statusText.setText("No Wi-Fi. Turn on Wi-Fi or hotspot, then open this screen again. "
                    + "Tap here for network settings.");
            statusText.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS));
                    } catch (Exception e) {
                        toast("Open Settings > Wi-Fi");
                    }
                }
            });
            return;
        }
        statusText.setOnClickListener(null);
        statusText.setText("Waiting for files…  Keep this screen open.\n" + ipPortLine(ip));
    }

    /** "Name: …\nIP: … (port …)" — shown on the Receive screen so the sender can see where to connect. */
    private String ipPortLine() { return ipPortLine(Net.localIp()); }

    private String ipPortLine(String ip) {
        List<String> ips = Net.localIps();
        StringBuilder sb = new StringBuilder("Name: ").append(Net.deviceName(this)).append("\nIP: ");
        if (ips.isEmpty()) {
            sb.append(ip);
        } else {
            for (int i = 0; i < ips.size(); i++) {
                if (i > 0) sb.append("  /  ");
                sb.append(ips.get(i));
            }
        }
        sb.append("   port ").append(port);
        return sb.toString();
    }

    private void askName() {
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setText(Net.deviceName(this));
        et.setSelection(et.getText().length());
        new AlertDialog.Builder(this)
                .setTitle("Phone name")
                .setMessage("The other phone will see this name.")
                .setView(et)
                .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String n = et.getText().toString().trim();
                        if (n.isEmpty()) return;
                        Net.setDeviceName(ReceiveActivity.this, n);
                        nameText.setText(n);
                        server.stop();
                        startServer();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void rebuildList() {
        listBox.removeAllViews();
        if (received.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Nothing received yet.");
            empty.setTextSize(13);
            empty.setTextColor(Ui.color(this, R.color.textSecondary));
            empty.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), 0, 0);
            listBox.addView(empty);
            return;
        }
        for (int i = received.size() - 1; i >= 0; i--) {
            final File f = received.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.rounded(this, Ui.color(this, R.color.card), 12));
            row.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(0, 0, 0, Ui.dp(this, 6));
            row.setLayoutParams(rowLp);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));

            TextView nm = new TextView(this);
            nm.setText(f.getName());
            nm.setTextSize(14);
            nm.setTypeface(Typeface.DEFAULT_BOLD);
            nm.setTextColor(Ui.color(this, R.color.textPrimary));
            nm.setSingleLine(true);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            col.addView(nm);

            TextView sub = new TextView(this);
            sub.setText(Util.formatSize(f.length()) + "  •  Download/CryndalShare");
            sub.setTextSize(11);
            sub.setTextColor(Ui.color(this, R.color.textSecondary));
            col.addView(sub);
            row.addView(col);

            row.addView(Ui.ghostAction(this, "Open", R.color.teal,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { openFile(f); }
                    }));
            listBox.addView(row);
        }
    }

    private void openFile(File f) {
        try {
            Uri uri = FileProviderLite.uriFor(f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, Util.mime(f));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "Open"));
        } catch (Exception e) {
            toast("No app to open this file");
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        server.stop();
        if (direct != null) direct.close();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
