/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.os.Environment;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.Locale;

/**
 * Runs on the phone that is receiving. Answers the discovery broadcast with this
 * phone's name and accepts files pushed by the sending phone.
 */
public class ReceiveServer {

    public interface Listener {
        void onStatus(String line);
        void onProgress(String name, long done, long total);
        void onSaved(File file);
    }

    private ServerSocket server;
    private DatagramSocket udp;
    private volatile boolean running;
    private Listener listener;
    private String deviceName = "Phone";

    public void setListener(Listener l) { listener = l; }

    public boolean isRunning() { return running; }

    public int start(String name) throws IOException {
        return start(name, 0);
    }

    /** Starts on `preferredPort` when possible, otherwise the next free one. */
    public int start(String name, int preferredPort) throws IOException {
        deviceName = Net.clean(name);
        server = null;
        IOException last = null;
        if (preferredPort > 0) {
            for (int p = preferredPort; p < preferredPort + 10; p++) {
                try {
                    server = new ServerSocket(p);
                    break;
                } catch (IOException e) {
                    last = e;
                }
            }
        }
        if (server == null) {
            // No preferred port given (0): take any free port.
            if (preferredPort <= 0) {
                try {
                    server = new ServerSocket(0);
                } catch (IOException e) {
                    throw last != null ? last : e;
                }
            } else {
                // All preferred ports are busy — fall back to any free port.
                // The real port is advertised over UDP discovery (CRYNDAL_HERE|name|port).
                try {
                    server = new ServerSocket(0);
                } catch (IOException e) {
                    throw last != null ? last : e;
                }
            }
        }
        server.setReuseAddress(true);
        final int httpPort = server.getLocalPort();
        running = true;

        startDiscovery(httpPort);

        Thread accept = new Thread(new Runnable() {
            @Override public void run() { acceptLoop(); }
        }, "ReceiveServer-accept");
        accept.setDaemon(true);
        accept.start();
        return httpPort;
    }

    private void startDiscovery(final int httpPort) {
        try {
            udp = new DatagramSocket(null);
            udp.setReuseAddress(true);
            udp.bind(new InetSocketAddress(Net.DISCOVERY_PORT));
            udp.setBroadcast(true);
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    byte[] buf = new byte[512];
                    while (running) {
                        try {
                            DatagramPacket p = new DatagramPacket(buf, buf.length);
                            udp.receive(p);
                            String text = new String(p.getData(), 0, p.getLength(), "UTF-8");
                            if (!text.startsWith("CRYNDAL_FIND")) continue;
                            byte[] reply = ("CRYNDAL_HERE|" + deviceName + "|" + httpPort)
                                    .getBytes("UTF-8");
                            udp.send(new DatagramPacket(reply, reply.length,
                                    p.getAddress(), p.getPort()));
                        } catch (Exception e) {
                            if (running) {
                                // Port taken or socket closed; retry on the next find.
                                try { Thread.sleep(200); } catch (Exception ignored) {}
                            }
                        }
                    }
                }
            }, "ReceiveServer-discovery");
            t.setDaemon(true);
            t.start();
        } catch (Exception e) {
            status("Discovery unavailable: " + e.getMessage());
        }
    }

    public void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        try { if (udp != null) udp.close(); } catch (Exception ignored) {}
        server = null;
        udp = null;
    }

    private void acceptLoop() {
        while (running) {
            try {
                final Socket s = server.accept();
                Thread t = new Thread(new Runnable() {
                    @Override public void run() { handle(s); }
                }, "ReceiveServer-client");
                t.setDaemon(true);
                t.start();
            } catch (Exception e) {
                break;
            }
        }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(60000);
            s.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(s.getInputStream(), 64 * 1024);
            String requestLine = readLine(in);
            if (requestLine == null) { s.close(); return; }

            long contentLength = -1;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                String low = line.toLowerCase(Locale.US);
                if (low.startsWith("content-length:")) {
                    try { contentLength = Long.parseLong(line.substring(15).trim()); }
                    catch (Exception ignored) {}
                }
            }

            String[] parts = requestLine.split(" ");
            String path = parts.length >= 2 ? parts[1] : "/";
            String method = parts.length >= 1 ? parts[0] : "GET";

            if (path.equals("/info")) {
                writeText(s, "CRYNDAL|" + deviceName);
            } else if (method.equals("POST") && path.startsWith("/upload")) {
                String name = queryParam(path, "name");
                if (name == null || name.trim().isEmpty()) name = "file";
                receiveFile(s, in, name, contentLength);
            } else if (path.equals("/") || path.startsWith("/?")) {
                writeText(s, "Cryndal Files - " + deviceName
                        + "\nOpen the Sent screen on the other phone and tap this name.");
            } else {
                OutputStream out = s.getOutputStream();
                byte[] body = "Not found".getBytes("UTF-8");
                out.write(("HTTP/1.1 404 Not Found\r\nContent-Length: " + body.length
                        + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                out.write(body);
                out.flush();
            }
        } catch (Exception e) {
            status("Connection error: " + e.getMessage());
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private void receiveFile(Socket s, InputStream in, String rawName, long length)
            throws IOException {
        String name = safeName(rawName);
        File dir = new File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "CryndalShare");
        if (!dir.exists() && !dir.mkdirs()) {
            status("Could not create Download/CryndalShare");
            writeText(s, "ERROR no storage permission", 500);
            return;
        }
        File target = new File(dir, name);
        if (target.exists()) target = new File(dir, uniqueName(dir, name));

        status("Receiving " + target.getName() + "…");
        FileOutputStream fos;
        try {
            fos = new FileOutputStream(target);
        } catch (Exception e) {
            status("Cannot write to Download/CryndalShare: " + e.getMessage());
            writeText(s, "ERROR cannot write to Download/CryndalShare", 500);
            return;
        }
        long done = 0;
        long lastPost = 0;
        try {
            byte[] buf = new byte[64 * 1024];
            long remaining = length;
            while (remaining > 0) {
                int want = (int) Math.min(buf.length, remaining);
                int n = in.read(buf, 0, want);
                if (n <= 0) break;
                fos.write(buf, 0, n);
                done += n;
                remaining -= n;
                long now = System.currentTimeMillis();
                if (now - lastPost > 200) {
                    lastPost = now;
                    progress(target.getName(), done, length);
                }
            }
            fos.flush();
        } finally {
            try { fos.close(); } catch (Exception ignored) {}
        }

        if (length > 0 && done < length) {
            // Partial upload: keep the file but say so.
            status("Partial file: " + target.getName());
        } else {
            status("Received " + target.getName());
        }
        progress(target.getName(), done, length > 0 ? length : done);
        saved(target);

        OutputStream out = s.getOutputStream();
        byte[] body = "OK".getBytes("UTF-8");
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: "
                + body.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }

    private static void writeText(Socket s, String text, int status) throws IOException {
        byte[] body = text.getBytes("UTF-8");
        OutputStream out = s.getOutputStream();
        String reason = status == 200 ? "OK" : (status == 500 ? "Internal Server Error" : "Error");
        out.write(("HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: text/plain; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\nConnection: close\r\n\r\n")
                .getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }

    private static void writeText(Socket s, String text) throws IOException {
        writeText(s, text, 200);
    }

    /** Reads one CRLF terminated line without buffering past it. */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') bo.write(c);
            if (bo.size() > 8192) break;
        }
        if (c == -1 && bo.size() == 0) return null;
        return bo.toString("UTF-8");
    }

    private static String queryParam(String path, String key) {
        int q = path.indexOf('?');
        if (q < 0) return null;
        String query = path.substring(q + 1);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            if (!pair.substring(0, eq).equals(key)) continue;
            try {
                return URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
            } catch (Exception e) {
                return pair.substring(eq + 1);
            }
        }
        return null;
    }

    private static String safeName(String name) {
        String n = name.replace('/', '_').replace('\\', '_').replace('\n', ' ')
                .replace('\r', ' ').trim();
        if (n.isEmpty()) n = "file";
        if (n.startsWith(".")) n = "file" + n;
        return n;
    }

    private static String uniqueName(File dir, String name) {
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            String candidate = base + " (" + i + ")" + ext;
            if (!new File(dir, candidate).exists()) return candidate;
        }
        return name;
    }

    private void status(String line) {
        if (listener != null) listener.onStatus(line);
    }

    private void progress(String name, long done, long total) {
        if (listener != null) listener.onProgress(name, done, total);
    }

    private void saved(File f) {
        if (listener != null) listener.onSaved(f);
    }
}
