/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/** Small network helpers shared by the send and receive screens. */
public final class Net {

    public static final int DISCOVERY_PORT = 45679;

    private Net() {}

    private static boolean isLanIp(String ip) {
        if (ip.startsWith("192.168.") || ip.startsWith("10.")) return true;
        if (ip.startsWith("172.")) {
            try {
                int second = Integer.parseInt(ip.split("\\.")[1]);
                return second >= 16 && second <= 31;
            } catch (Exception ignored) { return false; }
        }
        return false;
    }

    private static boolean isWifiLike(String ifName) {
        String n = ifName.toLowerCase(Locale.US);
        return n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan")
                || n.startsWith("p2p") || n.startsWith("softap") || n.startsWith("wifi");
    }

    private static boolean isCellular(String ifName) {
        String n = ifName.toLowerCase(Locale.US);
        return n.startsWith("ccmni") || n.startsWith("rmnet") || n.startsWith("radio")
                || n.startsWith("pdp") || n.startsWith("vsnet") || n.startsWith("ppp")
                || n.startsWith("tun") || n.startsWith("clat") || n.startsWith("dummy");
    }

    /** Best Wi-Fi / hotspot IPv4 address, or null when not on a LAN. */
    public static String localIp() {
        List<String> p2p = p2pIps();
        List<String> wifi = wifiIps();
        if (!wifi.isEmpty()) return wifi.get(0);
        if (!p2p.isEmpty()) return p2p.get(0);
        return null;
    }

    /** Wi-Fi Direct (p2p0) IPv4 addresses. Empty when no group is active. */
    public static List<String> p2pIps() {
        return interfaceIps(true);
    }

    /** Wi-Fi / hotspot IPv4 addresses. */
    public static List<String> wifiIps() {
        return interfaceIps(false);
    }

    /** All local LAN addresses, Wi-Fi Direct first, for display on the Receive screen. */
    public static List<String> localIps() {
        List<String> out = new ArrayList<String>(p2pIps());
        for (String ip : wifiIps()) {
            if (!out.contains(ip)) out.add(ip);
        }
        return out;
    }

    private static List<String> interfaceIps(boolean wantP2p) {
        List<String> out = new ArrayList<String>();
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                String ifName = ni.getName() == null ? "" : ni.getName();
                if (isCellular(ifName)) continue;
                String n = ifName.toLowerCase(Locale.US);
                boolean isP2p = n.startsWith("p2p");
                if (wantP2p != isP2p) continue;
                if (!wantP2p && !isWifiLike(ifName)) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()
                            || a.isLinkLocalAddress()) continue;
                    String ip = a.getHostAddress();
                    if (!isLanIp(ip) || out.contains(ip)) continue;
                    out.add(ip);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Broadcast addresses to try when looking for the other phone. */
    public static List<InetAddress> broadcastAddresses() {
        List<InetAddress> out = new ArrayList<InetAddress>();
        try {
            out.add(InetAddress.getByName("255.255.255.255"));
        } catch (Exception ignored) {}
        // Wi-Fi Direct group owner is always 192.168.49.1, clients 192.168.49.x.
        try {
            out.add(InetAddress.getByName("192.168.49.255"));
        } catch (Exception ignored) {}
        String ip = localIp();
        if (ip != null) {
            int dot = ip.lastIndexOf('.');
            if (dot > 0) {
                try {
                    out.add(InetAddress.getByName(ip.substring(0, dot) + ".255"));
                } catch (Exception ignored) {}
            }
        }
        for (String other : localIps()) {
            int dot = other.lastIndexOf('.');
            if (dot <= 0) continue;
            try {
                InetAddress a = InetAddress.getByName(other.substring(0, dot) + ".255");
                if (!out.contains(a)) out.add(a);
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** Name shown to the other phone. */
    public static String deviceName(Context c) {
        SharedPreferences p = c.getSharedPreferences("files", Context.MODE_PRIVATE);
        String n = p.getString("device_name", null);
        if (n == null || n.trim().isEmpty()) {
            n = Build.MODEL == null ? "Phone" : Build.MODEL;
        }
        return n;
    }

    public static void setDeviceName(Context c, String name) {
        c.getSharedPreferences("files", Context.MODE_PRIVATE).edit()
                .putString("device_name", name).apply();
    }

    /** Removes characters that would break the tiny wire format. */
    public static String clean(String s) {
        if (s == null) return "Phone";
        return s.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }
}
