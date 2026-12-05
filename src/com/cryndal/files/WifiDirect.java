/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pDeviceList;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/**
 * Wi-Fi Direct (P2P) helper: one phone creates a group, the other finds it and
 * joins. No router and no internet needed. Falls back gracefully when the phone
 * has no Wi-Fi Direct support.
 */
public class WifiDirect {

    public interface Listener {
        void onPeers(List<WifiP2pDevice> peers);
        void onConnected(String groupOwnerIp, boolean isGroupOwner);
        void onState(String text);
    }

    private final Activity activity;
    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private BroadcastReceiver receiver;
    private Listener listener;
    private boolean listening;
    private boolean scanning;
    private String lastOwnerIp;
    private boolean connectedReported;
    private final android.os.Handler handler;

    public WifiDirect(Activity a) {
        activity = a;
        handler = new android.os.Handler(a.getMainLooper());
        try {
            manager = (WifiP2pManager) a.getSystemService(Context.WIFI_P2P_SERVICE);
            if (manager != null) {
                channel = manager.initialize(a, a.getMainLooper(), null);
            }
        } catch (Throwable t) {
            manager = null;
            channel = null;
        }
    }

    public boolean isSupported() {
        return manager != null && channel != null
                && activity.getPackageManager().hasSystemFeature(
                        PackageManager.FEATURE_WIFI_DIRECT);
    }

    /** Runtime permission needed to scan for peers on Android 10+. */
    public static String[] permissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{"android.permission.NEARBY_WIFI_DEVICES"};
        }
        return new String[]{"android.permission.ACCESS_FINE_LOCATION"};
    }

    public static boolean hasPermissions(Activity a) {
        for (String p : permissions()) {
            if (a.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    public void setListener(Listener l) { listener = l; }

    public void start() {
        if (!isSupported() || listening) return;
        listening = true;
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                handle(i);
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        f.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
        f.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            activity.registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            activity.registerReceiver(receiver, f);
        }
    }

    private void handle(Intent i) {
        if (manager == null || channel == null) return;
        String action = i.getAction();
        if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(action)) {
            manager.requestPeers(channel, new WifiP2pManager.PeerListListener() {
                @Override public void onPeersAvailable(WifiP2pDeviceList list) {
                    List<WifiP2pDevice> out = new ArrayList<WifiP2pDevice>();
                    if (list != null) out.addAll(list.getDeviceList());
                    if (listener != null) listener.onPeers(out);
                }
            });
        } else if (WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(action)) {
            connectedReported = false;
            resolveConnection(0);
        }
    }

    /**
     * The system often reports a connection before the group address exists, so
     * keep asking for a few seconds instead of giving up on the first callback.
     */
    private void resolveConnection(final int attempt) {
        manager.requestConnectionInfo(channel, new WifiP2pManager.ConnectionInfoListener() {
            @Override public void onConnectionInfoAvailable(WifiP2pInfo info) {
                boolean formed = info != null && info.groupFormed;
                boolean owner = info != null && info.isGroupOwner;
                String ip = (info != null && info.groupOwnerAddress != null)
                        ? info.groupOwnerAddress.getHostAddress() : null;
                // When this phone is the group owner its own address can be null;
                // report the connection anyway so the caller can scan the subnet.
                if (formed && (ip != null || owner)) {
                    if (connectedReported) return;
                    connectedReported = true;
                    lastOwnerIp = ip;
                    if (listener != null) listener.onConnected(ip, owner);
                    return;
                }
                if (attempt < 12) {
                    handler.postDelayed(new Runnable() {
                        @Override public void run() { resolveConnection(attempt + 1); }
                    }, 700);
                } else if (listener != null && attempt == 12) {
                    listener.onState("Could not get the other phone's address. "
                            + "Turn Wi-Fi off and on, then try again.");
                }
            }
        });
    }

    public void scan() {
        if (!isSupported()) {
            state("This phone has no Wi-Fi Direct");
            return;
        }
        if (scanning) return;
        scanning = true;
        state("Searching for phones…");
        try {
            manager.discoverPeers(channel, new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { }
                @Override public void onFailure(int reason) {
                    scanning = false;
                    state("Search failed (code " + reason + "). Turn Wi-Fi on and try again.");
                }
            });
        } catch (Throwable t) {
            scanning = false;
            state("Wi-Fi Direct error: " + t.getMessage());
        }
    }

    /** Called by the receiving phone: becomes the group owner. */
    public void createGroup() {
        if (!isSupported()) {
            state("This phone has no Wi-Fi Direct");
            return;
        }
        try {
            manager.createGroup(channel, new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() {
                    state("Visible as Wi-Fi Direct device");
                }
                @Override public void onFailure(int reason) {
                    if (reason == WifiP2pManager.ERROR || reason == WifiP2pManager.BUSY) {
                        // Group may already exist; that is fine.
                        state("Wi-Fi Direct group already active");
                    } else {
                        state("Could not start Wi-Fi Direct (code " + reason + ")");
                    }
                }
            });
        } catch (Throwable t) {
            state("Wi-Fi Direct error: " + t.getMessage());
        }
    }

    public void connect(WifiP2pDevice device) {
        if (!isSupported()) return;
        WifiP2pConfig config = new WifiP2pConfig();
        config.deviceAddress = device.deviceAddress;
        config.groupOwnerIntent = 0; // the other phone stays the group owner
        connectedReported = false;
        lastOwnerIp = null;
        try {
            manager.connect(channel, config, new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { state("Connecting…"); }
                @Override public void onFailure(int reason) {
                    state("Could not connect (code " + reason + ")");
                }
            });
        } catch (Throwable t) {
            state("Connect error: " + t.getMessage());
        }
        // Some phones never fire CONNECTION_CHANGED for a P2P group, so poll too.
        handler.removeCallbacks(watch);
        handler.postDelayed(watch, 800);
    }

    private final Runnable watch = new Runnable() {
        int tries;
        @Override public void run() {
            tries++;
            if (connectedReported || tries > 25) return;
            resolveConnection(0);
            handler.postDelayed(this, 800);
        }
    };

    public String groupOwnerIp() { return lastOwnerIp; }

    /** Drops a pending invitation so re-tapping the phone does not stay "invited". */
    public void cancelConnect() {
        if (!isSupported()) return;
        try {
            manager.cancelConnect(channel, new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { }
                @Override public void onFailure(int reason) { }
            });
        } catch (Throwable ignored) {}
    }

    public void removeGroup() {
        if (!isSupported()) return;
        try {
            manager.removeGroup(channel, new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { }
                @Override public void onFailure(int reason) { }
            });
        } catch (Throwable ignored) {}
    }

    public void stop() {
        scanning = false;
        if (listening && receiver != null) {
            try { activity.unregisterReceiver(receiver); } catch (Exception ignored) {}
            listening = false;
        }
        receiver = null;
    }

    public void close() {
        stop();
        removeGroup();
        listener = null;
    }

    private void state(String text) {
        if (listener != null) listener.onState(text);
    }
}
