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
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.wifi.p2p.WifiP2pDevice;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * "Sent" screen. Three ways to send:
 *   1. Wi-Fi Direct (default) - works without any router or internet.
 *   2. Wi-Fi - both phones on the same Wi-Fi / hotspot.
 *   3. Browser - a PC opens a link and downloads the files.
 */
public class ShareActivity extends Activity {

    private static final int REQ_PICK = 21;
    private static final int REQ_PERM = 77;
    private static final int DIRECT_PORT_BASE = 8090;

    private static final int MODE_DIRECT = 0;
    private static final int MODE_LAN = 1;
    private static final int MODE_BROWSER = 2;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<File> files = new ArrayList<File>();
    private final List<WifiP2pDevice> peers = new ArrayList<WifiP2pDevice>();
    private final List<Discover.Device> lanDevices = new ArrayList<Discover.Device>();

    private int mode = MODE_DIRECT;
    private WifiDirect direct;
    private ShareServer browser;
    private int browserPort = -1;

    private LinearLayout modeRow;
    private LinearLayout bodyBox;
    private LinearLayout fileBox;
    private TextView stateText;
    private TextView statusText;
    private ProgressBar progress;
    private TextView scanBtn;

    private boolean scanning = false;
    private boolean sending = false;
    private WifiP2pDevice pendingPeer;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Ui.themed(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ArrayList<String> paths = new ArrayList<String>();
        String single = getIntent().getStringExtra("path");
        if (single != null) paths.add(single);
        ArrayList<String> many = getIntent().getStringArrayListExtra("paths");
        if (many != null) paths.addAll(many);
        for (String p : paths) addFile(new File(p));

        direct = new WifiDirect(this);
        direct.setListener(new WifiDirect.Listener() {
            @Override public void onPeers(List<WifiP2pDevice> list) {
                peers.clear();
                java.util.LinkedHashMap<String, WifiP2pDevice> byAddress =
                        new java.util.LinkedHashMap<String, WifiP2pDevice>();
                java.util.HashSet<String> seenNames = new java.util.HashSet<String>();
                for (WifiP2pDevice d : list) {
                    if (d.status != WifiP2pDevice.AVAILABLE
                            && d.status != WifiP2pDevice.INVITED
                            && d.status != WifiP2pDevice.CONNECTED) continue;
                    String addr = d.deviceAddress == null ? "" : d.deviceAddress;
                    if (byAddress.containsKey(addr)) continue;
                    String nm = d.deviceName == null ? "" : d.deviceName.trim();
                    // the same phone can show up twice (one entry per radio); keep the first
                    if (!nm.isEmpty() && !seenNames.add(nm)) continue;
                    byAddress.put(addr, d);
                    peers.add(d);
                }
                scanning = false;
                if (mode == MODE_DIRECT) rebuildBody();
            }
            @Override public void onConnected(final String ownerIp, boolean isGroupOwner) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (mode != MODE_DIRECT) return;
                        setState("Connected" + (ownerIp != null ? " to " + ownerIp : "")
                                + ".\nFinding the other phone…");
                        sendToDirect(ownerIp, isGroupOwner);
                    }
                });
            }
            @Override public void onState(final String text) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (mode == MODE_DIRECT) setState(text);
                    }
                });
            }
        });

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.color(this, R.color.bg));
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(Ui.topBar(this, "Sent", null));

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 24));
        scroll.addView(content);

        modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams mrp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 10));
        modeRow.setLayoutParams(mrp);
        content.addView(modeRow);

        bodyBox = new LinearLayout(this);
        bodyBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(bodyBox);

        // Files to send
        LinearLayout filesHead = new LinearLayout(this);
        filesHead.setOrientation(LinearLayout.HORIZONTAL);
        filesHead.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.setMargins(Ui.dp(this, 4), Ui.dp(this, 18), 0, Ui.dp(this, 8));
        filesHead.setLayoutParams(fLp);

        TextView filesTitle = new TextView(this);
        filesTitle.setText("FILES TO SEND");
        filesTitle.setTextSize(12);
        filesTitle.setTextColor(Ui.color(this, R.color.sectionHeader));
        filesTitle.setLetterSpacing(0.1f);
        filesTitle.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        filesHead.addView(filesTitle);
        filesHead.addView(Ui.ghostAction(this, "+ Add files", R.color.teal,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickFiles(); }
                }));
        content.addView(filesHead);

        fileBox = new LinearLayout(this);
        fileBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(fileBox);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
        pp.setMargins(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), 0);
        progress.setLayoutParams(pp);
        content.addView(progress);

        statusText = new TextView(this);
        statusText.setTextSize(13);
        statusText.setTextColor(Ui.color(this, R.color.textSecondary));
        statusText.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.setMargins(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), 0);
        statusText.setLayoutParams(sLp);
        content.addView(statusText);

        root.addView(scroll);
        setContentView(root);

        rebuildModeRow();
        rebuildBody();
        rebuildFiles();

        if (files.isEmpty()) pickFiles();
        setMode(MODE_DIRECT);
    }

    // ---------- mode switching ----------

    private void setMode(int m) {
        if (m == mode && (m != MODE_BROWSER || browser != null)) {
            if (m == MODE_DIRECT) startDirectScan();
            else if (m == MODE_LAN) startLanScan();
            else startBrowser();
            return;
        }
        stopModeWork();
        mode = m;
        rebuildModeRow();
        rebuildBody();
        // Nothing starts by itself: the user taps Scan / Start server.
    }

    private void stopModeWork() {
        if (direct != null) {
            direct.stop();
            if (mode == MODE_DIRECT) direct.removeGroup();
        }
        if (browser != null) {
            browser.stop();
            browser = null;
            browserPort = -1;
        }
    }

    private void rebuildModeRow() {
        modeRow.removeAllViews();
        String[] labels = {"Wi-Fi Direct", "Wi-Fi", "Browser"};
        for (int i = 0; i < labels.length; i++) {
            final int m = i;
            boolean active = mode == i;
            TextView b = new TextView(this);
            b.setText(labels[i]);
            b.setTextSize(13);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setGravity(Gravity.CENTER);
            b.setSingleLine(true);
            b.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
            if (active) {
                b.setTextColor(android.graphics.Color.WHITE);
                b.setBackground(Ui.rounded(this, Ui.color(this, R.color.teal), 22));
            } else {
                b.setTextColor(Ui.color(this, R.color.textSecondary));
                b.setBackground(Ui.roundedStroke(this, Ui.color(this, R.color.card),
                        Ui.color(this, R.color.divider), 22));
            }
            b.setClickable(true);
            b.setFocusable(true);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setMode(m); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            lp.setMargins(0, 0, Ui.dp(this, 6), 0);
            b.setLayoutParams(lp);
            modeRow.addView(b);
        }
    }

    private void rebuildBody() {
        bodyBox.removeAllViews();
        if (mode == MODE_DIRECT) buildDirectBody();
        else if (mode == MODE_LAN) buildLanBody();
        else buildBrowserBody();
    }

    // ---------- direct ----------

    private void startDirectScan() {
        if (!direct.isSupported()) {
            setState("This phone has no Wi-Fi Direct. Use the Wi-Fi tab instead.");
            return;
        }
        if (!WifiDirect.hasPermissions(this)) {
            requestPermissions(WifiDirect.permissions(), REQ_PERM);
            setState("Allow nearby devices permission, then tap Scan.");
            return;
        }
        direct.start();
        direct.scan();
        scanning = true;
        setState("Searching for phones near you…");
        rebuildBody();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_PERM) {
            if (WifiDirect.hasPermissions(this)) startDirectScan();
            else setState("Permission denied. Wi-Fi Direct needs \"Nearby devices\".");
        }
    }

    private void buildDirectBody() {
        bodyBox.addView(radarCard("Wi-Fi Direct", R.drawable.ic_upload_w));

        if (peers.isEmpty()) {
            bodyBox.addView(infoCard(scanning ? "Looking for phones…" : "No phone found yet.",
                    "Open Cryndal Files > Received on the other phone, then tap Scan."));
            bodyBox.addView(Ui.pill(this, "Scan", R.color.teal,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { startDirectScan(); }
                    }));
            return;
        }
        for (final WifiP2pDevice d : peers) {
            String name = d.deviceName == null || d.deviceName.trim().isEmpty()
                    ? d.deviceAddress : d.deviceName;
            String status = d.status == WifiP2pDevice.CONNECTED ? "connected"
                    : d.status == WifiP2pDevice.INVITED ? "invited"
                    : "tap to send";
            bodyBox.addView(peerRow(name, status, new View.OnClickListener() {
                @Override public void onClick(View v) { confirmSendDirect(d); }
            }));
        }
        bodyBox.addView(Ui.ghostAction(this, "Scan again", R.color.teal,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { startDirectScan(); }
                }));
        bodyBox.addView(Ui.ghostAction(this, "Enter IP manually", R.color.blue,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { promptManualIp(); }
                }));
    }

    private void confirmSendDirect(final WifiP2pDevice d) {
        if (sending) { toast("Already sending…"); return; }
        if (files.isEmpty()) { toast("Add a file first"); pickFiles(); return; }
        final String name = d.deviceName == null || d.deviceName.trim().isEmpty()
                ? d.deviceAddress : d.deviceName;
        // If already connected to this phone, skip re-connect and go straight
        // to finding the receiver's file port.
        final String alreadyIp = direct.groupOwnerIp();
        final boolean alreadyConnected = alreadyIp != null
                && d.status == WifiP2pDevice.CONNECTED;
        new AlertDialog.Builder(this)
                .setTitle("Send to " + name + "?")
                .setMessage("Wi-Fi Direct will connect the two phones. "
                        + "Accept the connection request on the other phone if it appears.")
                .setPositiveButton("Send", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dlg, int w) {
                        pendingPeer = d;
                        setState("Connecting to " + name + "…");
                        if (alreadyConnected) {
                            sendToDirect(alreadyIp, false);
                        } else {
                            direct.connect(d);
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void sendToDirect(final String ownerIp, final boolean iAmOwner) {
        setState("Connected" + (ownerIp != null ? " to " + ownerIp : "")
                + ".\nLooking for the receiving phone…");
        new Thread(new Runnable() {
            @Override public void run() {
                // UDP discovery is instant when broadcast gets through: the reply
                // arrives from the address the receiver really used.
                List<Discover.Device> udp = Discover.find(2500);
                Discover.Device receiver = null;
                for (Discover.Device d : udp) {
                    receiver = probeOne(d.ip, d.port);
                    if (receiver != null) break;
                }
                if (receiver == null) receiver = scanForReceiver(ownerIp);

                final Discover.Device found = receiver;
                if (found == null) {
                    final int tried = lastProbeCount;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            setState("Connected, but the other phone is not answering.\n"
                                    + "Tried " + tried + " addresses.\n"
                                    + "On that phone: open Received, keep it on screen, "
                                    + "then tap this phone's name again to retry.");
                        }
                    });
                    return;
                }
                ui.post(new Runnable() {
                    @Override public void run() {
                        setState("Receiver found at " + found.ip + ":" + found.port
                                + ".\nSending now…");
                    }
                });
                // sendAll blocks while uploading, so it must stay on this thread.
                sendAll(found.ip, found.port, "Wi-Fi Direct");
            }
        }).start();
    }

    private volatile int lastProbeCount;

    /**
     * Probes the Wi-Fi Direct (and, as a fallback, Wi-Fi) subnet with a small
     * worker pool and gives up after a few seconds. The previous version started
     * one thread per address and port (760+ threads), which can kill the app.
     */
    private Discover.Device scanForReceiver(String ownerIp) {
        java.util.LinkedHashSet<String> ips = new java.util.LinkedHashSet<String>();
        java.util.LinkedHashSet<String> subnets = new java.util.LinkedHashSet<String>();

        if (ownerIp != null && ownerIp.indexOf('.') > 0) {
            ips.add(ownerIp);
            subnets.add(ownerIp.substring(0, ownerIp.lastIndexOf('.') + 1));
        }
        subnets.add("192.168.49."); // Android's Wi-Fi Direct subnet
        for (String ip : Net.p2pIps()) addSubnet(subnets, ip);
        for (String ip : Net.wifiIps()) addSubnet(subnets, ip);

        for (String subnet : subnets) {
            for (int host = 1; host <= 254; host++) ips.add(subnet + host);
        }

        final java.util.concurrent.atomic.AtomicReference<Discover.Device> found =
                new java.util.concurrent.atomic.AtomicReference<Discover.Device>();
        final java.util.concurrent.atomic.AtomicInteger left =
                new java.util.concurrent.atomic.AtomicInteger(ips.size());
        final long deadline = System.currentTimeMillis() + 12000;
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(48);

        for (final String ip : ips) {
            pool.execute(new Runnable() {
                @Override public void run() {
                    try {
                        if (found.get() != null) return;
                        for (int port = DIRECT_PORT_BASE;
                             port < DIRECT_PORT_BASE + 10; port++) {
                            if (found.get() != null
                                    || System.currentTimeMillis() > deadline) return;
                            Discover.Device d = probeOne(ip, port);
                            if (d != null) { found.compareAndSet(null, d); return; }
                        }
                    } finally {
                        left.decrementAndGet();
                    }
                }
            });
        }

        while (found.get() == null && left.get() > 0
                && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(120); } catch (InterruptedException ignored) { break; }
        }
        pool.shutdownNow();
        lastProbeCount = ips.size();
        return found.get();
    }

    private static void addSubnet(java.util.Set<String> set, String ip) {
        if (ip == null) return;
        int dot = ip.lastIndexOf('.');
        if (dot > 0) set.add(ip.substring(0, dot + 1));
    }

    /** Asks /info once. Returns the device when a Cryndal receiver answers. */
    private static Discover.Device probeOne(String ip, int port) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("http://" + ip + ":" + port + "/info").openConnection();
            c.setConnectTimeout(350);
            c.setReadTimeout(350);
            c.setUseCaches(false);
            c.setRequestProperty("Connection", "close");
            if (c.getResponseCode() != 200) return null;
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), "UTF-8"));
            String line = r.readLine();
            r.close();
            if (line != null && line.startsWith("CRYNDAL|")) {
                return new Discover.Device(line.substring(8).trim(), ip, port);
            }
        } catch (Exception ignored) {
            // refused / timeout / firewall — try the next address
        } finally {
            if (c != null) c.disconnect();
        }
        return null;
    }

    // ---------- lan ----------

    private void startLanScan() {
        scanning = true;
        lanDevices.clear();
        rebuildBody();
        new Thread(new Runnable() {
            @Override public void run() {
                final List<Discover.Device> found = Discover.find(8000);
                ui.post(new Runnable() {
                    @Override public void run() {
                        scanning = false;
                        lanDevices.clear();
                        lanDevices.addAll(found);
                        if (mode == MODE_LAN) rebuildBody();
                    }
                });
            }
        }).start();
    }

    private void buildLanBody() {
        bodyBox.addView(radarCard("Same Wi-Fi", R.drawable.ic_upload_w));
        if (lanDevices.isEmpty()) {
            bodyBox.addView(infoCard(scanning ? "Looking for phones…" : "No phone found.",
                    "Both phones must be on the same Wi-Fi or hotspot. "
                            + "If the other phone's name does not appear, type its IP below."));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(Ui.pill(this, "Scan again", R.color.teal,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { startLanScan(); }
                    }));
            row.addView(Ui.ghostAction(this, "Enter IP", R.color.blue,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { promptManualIp(); }
                    }));
            bodyBox.addView(row);
            return;
        }
        for (final Discover.Device d : lanDevices) {
            bodyBox.addView(peerRow(d.name, d.ip + "  •  tap to send",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { confirmSendLan(d); }
                    }));
        }
        bodyBox.addView(Ui.ghostAction(this, "Enter IP manually", R.color.blue,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { promptManualIp(); }
                }));
    }

    /** Firewall / AP isolation can hide UDP discovery, so let the user type the IP (and port). */
    private void promptManualIp() {
        final EditText etIp = new EditText(this);
        etIp.setSingleLine(true);
        etIp.setHint("192.168.0.50");
        final EditText etPort = new EditText(this);
        etPort.setSingleLine(true);
        etPort.setText(String.valueOf(DIRECT_PORT_BASE));
        etPort.setHint("8090");
        new AlertDialog.Builder(this)
                .setTitle("Receiver phone's IP / port")
                .setMessage("Open Received on the other phone. Its IP and port are shown on that screen.")
                .setView(new android.widget.LinearLayout(this) {{
                    setOrientation(android.widget.LinearLayout.VERTICAL);
                    addView(etIp);
                    addView(etPort);
                }})
                .setPositiveButton("Send", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String ip = etIp.getText().toString().trim();
                        String portStr = etPort.getText().toString().trim();
                        if (ip.isEmpty() || !ip.contains(".") || portStr.isEmpty()) {
                            toast("Enter valid IP and port like 192.168.0.50 8090");
                            return;
                        }
                        int port;
                        try {
                            port = Integer.parseInt(portStr);
                        } catch (NumberFormatException e) {
                            toast("Invalid port number");
                            return;
                        }
                        if (files.isEmpty()) { toast("Add a file first"); pickFiles(); return; }
                        new Thread(new Runnable() {
                            @Override public void run() { sendAll(ip, port, "Wi-Fi"); }
                        }).start();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmSendLan(final Discover.Device d) {
        if (sending) { toast("Already sending…"); return; }
        if (files.isEmpty()) { toast("Add a file first"); pickFiles(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Send to " + d.name + "?")
                .setMessage(files.size() + " item(s). Keep both screens open.")
                .setPositiveButton("Send", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface dlg, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() { sendAll(d.ip, d.port, d.name); }
                        }).start();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---------- browser ----------

    private void startBrowser() {
        if (browser != null && browserPort > 0) {
            rebuildBody();
            return;
        }
        if (browser != null) {
            browser.stop();
            browser = null;
            browserPort = -1;
        }
        browser = new ShareServer();
        for (File f : files) browser.add(f);
        browser.setListener(new ShareServer.Listener() {
            @Override public void onLog(final String line) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (mode == MODE_BROWSER) statusText.setText(line);
                    }
                });
            }
            @Override public void onProgress(final String name, final long sent, final long total) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (mode != MODE_BROWSER) return;
                        int pct = total > 0 ? (int) (sent * 100 / total) : 0;
                        progress.setVisibility(View.VISIBLE);
                        progress.setProgress(pct);
                        statusText.setText("Downloading " + name + "  " + pct + "%");
                    }
                });
            }
        });
        try {
            browserPort = browser.start();
            final int selfPort = browserPort;
            setState("Server running on port " + selfPort + ".\nTesting the server…");
            // Self-test: connect to our own server on 127.0.0.1. If this fails,
            // a firewall / network-permission app is blocking the app.
            new Thread(new Runnable() {
                @Override public void run() {
                    String result;
                    try {
                        HttpURLConnection c = (HttpURLConnection)
                                new URL("http://127.0.0.1:" + selfPort + "/info").openConnection();
                        c.setConnectTimeout(1500);
                        c.setReadTimeout(1500);
                        int code = c.getResponseCode();
                        BufferedReader r = new BufferedReader(
                                new InputStreamReader(c.getInputStream(), "UTF-8"));
                        String line = r.readLine();
                        r.close();
                        c.disconnect();
                        if (code == 200 && line != null && line.startsWith("CRYNDAL|")) {
                            result = "Server test PASSED - the phone's network is OK.";
                        } else {
                            result = "Server test FAILED (HTTP " + code + ").";
                        }
                    } catch (Exception e) {
                        result = "Server test FAILED: " + e.getMessage()
                                + "\nA firewall or network-permission app (like Infinix Phone Master) "
                                + "is probably blocking Cryndal Files. Allow network for this app.";
                    }
                    final String msg = result;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            if (mode == MODE_BROWSER) setState(msg);
                        }
                    });
                }
            }).start();
        } catch (Exception e) {
            browser = null;
            browserPort = -1;
            setState("Server could not start: " + e.getMessage());
            rebuildBody();
            return;
        }
        rebuildBody();
    }

    private void stopBrowser() {
        if (browser != null) {
            browser.stop();
            browser = null;
            browserPort = -1;
        }
        setState("Server stopped");
        rebuildBody();
    }

    private void buildBrowserBody() {
        String ip = Net.localIp();
        boolean serverReady = browser != null && browserPort > 0;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, Ui.color(this, R.color.card), 18));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.setMargins(0, 0, 0, Ui.dp(this, 10));
        card.setLayoutParams(cLp);

        TextView hint = new TextView(this);
        if (!serverReady) {
            hint.setText("PC Browser server is OFF. Tap \"Start server\" below.");
        } else {
            hint.setText("Open this address in the PC browser, then click a file");
        }
        hint.setTextSize(13);
        hint.setTextColor(Ui.color(this, R.color.textSecondary));
        card.addView(hint);

        final TextView url = new TextView(this);
        url.setTextSize(20);
        url.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        url.setTextColor(Ui.color(this, R.color.teal));
        url.setTextIsSelectable(true);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        uLp.setMargins(0, Ui.dp(this, 8), 0, Ui.dp(this, 12));
        url.setLayoutParams(uLp);
        url.setText(serverReady
                ? "http://" + (ip == null ? "127.0.0.1" : ip) + ":" + browserPort
                : "Server not started");
        card.addView(url);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (!serverReady) {
            row.addView(Ui.pill(this, "Start server", R.color.teal,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { startBrowser(); }
                    }));
        } else {
            row.addView(Ui.pill(this, "Copy link", R.color.teal, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String u = url.getText().toString();
                    if (!u.startsWith("http")) { toast("No address yet"); return; }
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("share link", u));
                        toast("Link copied");
                    }
                }
            }));
            row.addView(Ui.ghostAction(this, "Open here", R.color.blue, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (browserPort <= 0) return;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("http://127.0.0.1:" + browserPort + "/")));
                    } catch (Exception e) {
                        toast("No browser found");
                    }
                }
            }));
            row.addView(Ui.pill(this, "Stop server", R.color.red,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { stopBrowser(); }
                    }));
        }
        card.addView(row);

        if (browserPort > 0) {
            String link = "http://" + (ip == null ? "127.0.0.1" : ip) + ":" + browserPort;
            View qr = qrView(link);
            if (qr != null) {
                LinearLayout qrWrap = new LinearLayout(this);
                qrWrap.setOrientation(LinearLayout.VERTICAL);
                qrWrap.setGravity(Gravity.CENTER_HORIZONTAL);
                LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                qLp.setMargins(0, Ui.dp(this, 14), 0, 0);
                qrWrap.setLayoutParams(qLp);
                qrWrap.addView(qr);

                TextView scan = new TextView(this);
                scan.setText("Scan with a phone camera to open this link");
                scan.setTextSize(11);
                scan.setTextColor(Ui.color(this, R.color.textSecondary));
                scan.setGravity(Gravity.CENTER);
                scan.setPadding(0, Ui.dp(this, 8), 0, 0);
                qrWrap.addView(scan);
                card.addView(qrWrap);
            }
        }

        bodyBox.addView(card);

        if (files.isEmpty()) {
            bodyBox.addView(infoCard("No files yet.", "Tap \"+ Add files\" below."));
        }
    }

    /** Renders the link as a QR code with a 4-module quiet zone. */
    private View qrView(String text) {
        QrCode.Matrix m = QrCode.encode(text);
        if (m == null) return null;
        final int quiet = 4;
        int modules = m.size + quiet * 2;
        int module = Math.max(2, Ui.dp(this, 230) / modules);
        int dim = modules * module;
        final int dark = 0xFF101418;
        final int light = 0xFFFFFFFF;
        Bitmap bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888);
        int[] row = new int[dim];
        for (int y = 0; y < dim; y++) {
            int my = y / module - quiet;
            for (int x = 0; x < dim; x++) {
                int mx = x / module - quiet;
                boolean d = mx >= 0 && my >= 0 && mx < m.size && my < m.size && m.get(mx, my);
                row[x] = d ? dark : light;
            }
            bmp.setPixels(row, 0, dim, 0, y, dim, 1);
        }
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bmp);
        iv.setBackground(Ui.rounded(this, light, 14));
        int pad = Ui.dp(this, 10);
        iv.setPadding(pad, pad, pad, pad);
        int side = Math.min(dim + pad * 2, Ui.dp(this, 300));
        iv.setLayoutParams(new LinearLayout.LayoutParams(side, side));
        return iv;
    }

    // ---------- small views ----------

    private View radarCard(String title, int iconRes) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(Ui.rounded(this, Ui.color(this, R.color.card), 18));
        box.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, Ui.dp(this, 10));
        box.setLayoutParams(lp);

        FrameLayout radar = new FrameLayout(this);
        int size = Ui.dp(this, 132);
        radar.setLayoutParams(new LinearLayout.LayoutParams(size, size));

        PulseView pulse = new PulseView(this);
        pulse.setColor(Ui.color(this, R.color.teal));
        radar.addView(pulse, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(Ui.color(this, R.color.teal));
        int is = Ui.dp(this, 46);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(is, is);
        ilp.gravity = Gravity.CENTER;
        radar.addView(icon, ilp);
        box.addView(radar);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Ui.color(this, R.color.textPrimary));
        box.addView(t);

        stateText = new TextView(this);
        stateText.setTextSize(12);
        stateText.setTextColor(Ui.color(this, R.color.textSecondary));
        stateText.setGravity(Gravity.CENTER);
        stateText.setPadding(Ui.dp(this, 20), Ui.dp(this, 4), Ui.dp(this, 20), 0);
        box.addView(stateText);
        return box;
    }

    private View infoCard(String title, String sub) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, Ui.color(this, R.color.card), 14));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, Ui.dp(this, 6));
        card.setLayoutParams(lp);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Ui.color(this, R.color.textPrimary));
        card.addView(t);

        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextSize(12);
        s.setTextColor(Ui.color(this, R.color.textSecondary));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.setMargins(0, Ui.dp(this, 3), 0, 0);
        s.setLayoutParams(sp);
        card.addView(s);
        return card;
    }

    private View peerRow(String name, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.rounded(this, Ui.color(this, R.color.card), 14));
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 13), Ui.dp(this, 16), Ui.dp(this, 13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, Ui.dp(this, 6));
        row.setLayoutParams(lp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView nm = new TextView(this);
        nm.setText(name);
        nm.setTextSize(15);
        nm.setTypeface(Typeface.DEFAULT_BOLD);
        nm.setTextColor(Ui.color(this, R.color.textPrimary));
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(nm);

        TextView sb = new TextView(this);
        sb.setText(sub);
        sb.setTextSize(11);
        sb.setTextColor(Ui.color(this, R.color.textSecondary));
        col.addView(sb);
        row.addView(col);

        TextView action = new TextView(this);
        action.setText("SEND");
        action.setTextSize(12);
        action.setTypeface(Typeface.DEFAULT_BOLD);
        action.setTextColor(Ui.color(this, R.color.teal));
        row.addView(action);

        row.setOnClickListener(click);
        return row;
    }

    private void setState(String text) {
        if (stateText != null) stateText.setText(text);
        else statusText.setText(text);
    }

    // ---------- files ----------

    private void addFile(File f) {
        if (f == null || !f.exists()) return;
        for (File x : files) {
            if (x.getAbsolutePath().equals(f.getAbsolutePath())) return;
        }
        files.add(f);
    }

    private void rebuildFiles() {
        fileBox.removeAllViews();
        if (files.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No files yet. Tap \"+ Add files\".");
            empty.setTextSize(13);
            empty.setTextColor(Ui.color(this, R.color.textSecondary));
            empty.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), 0, 0);
            fileBox.addView(empty);
        } else {
            for (final File f : files) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Ui.rounded(this, Ui.color(this, R.color.card), 12));
                row.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 8), Ui.dp(this, 11));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, 0, Ui.dp(this, 6));
                row.setLayoutParams(lp);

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
                sub.setText(f.isDirectory() ? "folder" : Util.formatSize(f.length()));
                sub.setTextSize(11);
                sub.setTextColor(Ui.color(this, R.color.textSecondary));
                col.addView(sub);
                row.addView(col);

                row.addView(Ui.ghostAction(this, "✕", R.color.red, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        files.remove(f);
                        rebuildFiles();
                        if (mode == MODE_BROWSER) restartBrowser();
                    }
                }));
                fileBox.addView(row);
            }
        }

        if (mode == MODE_BROWSER) restartBrowser();
    }

    private void restartBrowser() {
        if (browser == null) return;
        browser.stop();
        browser = null;
        browserPort = -1;
        startBrowser();
    }

    private void pickFiles() {
        Intent i = new Intent(this, PickActivity.class);
        startActivityForResult(i, REQ_PICK);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && res == RESULT_OK && data != null) {
            ArrayList<String> paths = data.getStringArrayListExtra("paths");
            if (paths != null) {
                for (String p : paths) addFile(new File(p));
                rebuildFiles();
            }
        }
    }

    // ---------- transfer ----------

    private void sendAll(String ip, int port, String targetName) {
        final String target = targetName;
        final String host = ip;
        final int p = port;
        final List<File> queue = new ArrayList<File>(files);
        ui.post(new Runnable() {
            @Override public void run() {
                sending = true;
                progress.setVisibility(View.VISIBLE);
                progress.setProgress(0);
                statusText.setText("Sending to " + target + "…");
                setState("Sending to " + target + "…");
            }
        });

        int ok = 0;
        final List<String> failed = new ArrayList<String>();
        for (int i = 0; i < queue.size(); i++) {
            final File f = queue.get(i);
            final int idx = i + 1;
            ui.post(new Runnable() {
                @Override public void run() {
                    statusText.setText("Sending " + idx + "/" + queue.size()
                            + ": " + f.getName());
                    setState("Sending " + idx + " of " + queue.size() + "\n" + f.getName());
                }
            });
            try {
                if (f.isDirectory()) {
                    File zip = zipFolder(f);
                    try { upload(host, p, zip, zip.getName()); }
                    finally { zip.delete(); }
                } else {
                    upload(host, p, f, f.getName());
                }
                ok++;
            } catch (Exception e) {
                failed.add(f.getName() + " (" + e.getMessage() + ")");
            }
        }
        final int doneCount = ok;
        ui.post(new Runnable() {
            @Override public void run() {
                sending = false;
                progress.setProgress(100);
                if (failed.isEmpty()) {
                    statusText.setText("Sent " + doneCount + " file(s) to " + target
                            + ". They are in Download/CryndalShare on that phone.");
                    setState("Sent " + doneCount + " file(s).\n"
                            + "Saved in Download/CryndalShare on that phone.");
                    toast("Sent to " + target);
                } else {
                    statusText.setText("Sent " + doneCount + " file(s). Failed: "
                            + join(failed));
                    setState("Sent " + doneCount + " file(s).\nFailed: " + join(failed));
                    toast("Some files failed");
                }
            }
        });
    }

    private void upload(String ip, int port, File f, String sendName) throws Exception {
        String url = "http://" + ip + ":" + port + "/upload?name="
                + URLEncoder.encode(sendName, "UTF-8");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(8000);
        c.setReadTimeout(120000);
        final long len = f.length();
        c.setFixedLengthStreamingMode(len);
        c.setRequestProperty("Content-Type", "application/octet-stream");

        BufferedInputStream in = new BufferedInputStream(new FileInputStream(f), 64 * 1024);
        OutputStream out = c.getOutputStream();
        try {
            byte[] buf = new byte[64 * 1024];
            long done = 0;
            long lastPost = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                long now = System.currentTimeMillis();
                if (now - lastPost > 200) {
                    lastPost = now;
                    final long dd = done;
                    final String nm = f.getName();
                    ui.post(new Runnable() {
                        @Override public void run() {
                            int pct = len > 0 ? (int) (dd * 100 / len) : 0;
                            progress.setProgress(pct);
                            statusText.setText("Sending " + nm + "  " + pct + "%  ("
                                    + Util.formatSize(dd) + " / " + Util.formatSize(len) + ")");
                        }
                    });
                }
            }
            out.flush();
        } finally {
            try { in.close(); } catch (Exception ignored) {}
            try { out.close(); } catch (Exception ignored) {}
        }
        int code = c.getResponseCode();
        c.disconnect();
        if (code != 200) throw new Exception("HTTP " + code);
    }

    private File zipFolder(File dir) throws Exception {
        File out = new File(getCacheDir(), dir.getName() + ".zip");
        if (out.exists()) out.delete();
        ArchiveHelper.zipFolder(dir, out);
        return out;
    }

    private static String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (direct != null) direct.close();
        if (browser != null) browser.stop();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
