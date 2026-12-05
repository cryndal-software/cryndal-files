/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Finds phones that have the Receive screen open, by UDP broadcast. */
public final class Discover {

    public static class Device {
        public final String name;
        public final String ip;
        public final int port;
        Device(String name, String ip, int port) {
            this.name = name; this.ip = ip; this.port = port;
        }
        public String label() { return name + "  (" + ip + ")"; }
    }

    private Discover() {}

    /** Broadcasts for the given time and returns the phones that answered. */
    public static List<Device> find(int timeoutMs) {
        Map<String, Device> found = new LinkedHashMap<String, Device>();
        DatagramSocket s = null;
        try {
            s = new DatagramSocket();
            s.setBroadcast(true);
            s.setSoTimeout(300);
            byte[] msg = "CRYNDAL_FIND".getBytes("UTF-8");
            List<InetAddress> addrs = Net.broadcastAddresses();
            // Send several broadcast rounds so the receiver is more likely
            // to hear at least one of them (Wi-Fi isolation can drop packets).
            long deadline = System.currentTimeMillis() + timeoutMs;
            int round = 0;
            while (System.currentTimeMillis() < deadline) {
                for (InetAddress addr : addrs) {
                    try {
                        s.send(new DatagramPacket(msg, msg.length, addr, Net.DISCOVERY_PORT));
                    } catch (Exception ignored) {}
                }
                round++;
                // Wait a short while before the next round, but keep listening
                // for replies in between.
                long nextRound = System.currentTimeMillis() + 900;
                while (System.currentTimeMillis() < nextRound
                        && System.currentTimeMillis() < deadline) {
                    DatagramPacket p = new DatagramPacket(new byte[512], 512);
                    try {
                        s.receive(p);
                    } catch (Exception e) {
                        continue;
                    }
                    String text = new String(p.getData(), 0, p.getLength(), "UTF-8");
                    if (!text.startsWith("CRYNDAL_HERE|")) continue;
                    String[] parts = text.split("\\|", 3);
                    if (parts.length < 3) continue;
                    int port;
                    try { port = Integer.parseInt(parts[2].trim()); } catch (Exception e) { continue; }
                    String ip = p.getAddress().getHostAddress();
                    if (ip == null) continue;
                    found.put(ip, new Device(Net.clean(parts[1]), ip, port));
                }
                if (round > 3) break;
            }
        } catch (Exception ignored) {
        } finally {
            if (s != null) s.close();
        }
        return new ArrayList<Device>(found.values());
    }
}
