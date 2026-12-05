/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Browser mode: a small HTTP server so a PC (or any device with a browser) can
 * open http://IP:PORT and download the shared files. No app, no internet.
 */
public class ShareServer {

    public interface Listener {
        void onLog(String line);
        void onProgress(String name, long sent, long total);
    }

    public static class Item {
        public final String name;
        public final File file;
        public final File dir;
        public final long size;
        Item(File f) { name = f.getName(); file = f; dir = null; size = f.length(); }
        Item(File d, boolean folder) { name = d.getName() + ".zip"; file = null; dir = d; size = -1; }
    }

    private final List<Item> items = new ArrayList<Item>();
    private ServerSocket server;
    private volatile boolean running;
    private Listener listener;

    public void add(File f) {
        if (f == null || !f.exists()) return;
        for (Item i : items) {
            File have = i.file != null ? i.file : i.dir;
            if (have != null && have.getAbsolutePath().equals(f.getAbsolutePath())) return;
        }
        items.add(f.isDirectory() ? new Item(f, true) : new Item(f));
    }

    public List<Item> items() { return items; }

    public void setListener(Listener l) { listener = l; }

    public boolean isRunning() { return running && server != null && !server.isClosed(); }

    public int start() throws IOException {
        IOException last = null;
        try {
            server = new ServerSocket(0, 50, InetAddress.getByName("0.0.0.0"));
        } catch (IOException e) {
            last = e;
            try {
                server = new ServerSocket(0);
            } catch (IOException e2) {
                throw last != null ? last : e2;
            }
        }
        server.setReuseAddress(true);
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override public void run() { acceptLoop(); }
        }, "ShareServer-accept");
        t.setDaemon(true);
        t.start();
        log("ShareServer listening on port " + server.getLocalPort());
        return server.getLocalPort();
    }

    public void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        server = null;
    }

    private void acceptLoop() {
        while (running) {
            try {
                final Socket s = server.accept();
                log("ShareServer accepted connection from " + s.getInetAddress().getHostAddress());
                Thread t = new Thread(new Runnable() {
                    @Override public void run() { handle(s); }
                }, "ShareServer-client");
                t.setDaemon(true);
                t.start();
            } catch (Exception e) {
                break;
            }
        }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(120000);
            s.setTcpNoDelay(true);
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(s.getInputStream(), "UTF-8"));
            String requestLine = in.readLine();
            if (requestLine == null) { s.close(); return; }
            String rangeHeader = null;
            String line;
            while ((line = in.readLine()) != null && !line.isEmpty()) {
                if (line.toLowerCase(Locale.US).startsWith("range:")) {
                    rangeHeader = line.substring(6).trim();
                }
            }
            String[] parts = requestLine.split(" ");
            String path = parts.length >= 2 ? parts[1] : "/";

            if (path.equals("/") || path.startsWith("/?")) {
                sendIndex(s);
                log("browser GET / from " + s.getInetAddress().getHostAddress());
            } else if (path.startsWith("/f/")) {
                sendItem(s, parseInt(path.substring(3)), rangeHeader);
            } else if (path.equals("/favicon.ico")) {
                OutputStream out = s.getOutputStream();
                out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
                out.flush();
            } else {
                send404(s);
            }
        } catch (Exception e) {
            log("browser error: " + e);
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    private void sendIndex(Socket s) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html><head><meta charset=utf-8>")
          .append("<meta name=viewport content='width=device-width,initial-scale=1'>")
          .append("<title>Cryndal Files</title><style>")
          .append("body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;margin:0;background:#0f1115;color:#e8eaed;}")
          .append("header{padding:24px 20px;background:#161a20;border-bottom:1px solid #232a33;}")
          .append("h1{font-size:22px;margin:0 0 4px;} .sub{color:#9aa4b2;font-size:13px;}")
          .append("ul{list-style:none;margin:0;padding:14px 16px;max-width:760px;}")
          .append("li{margin:8px 0;}")
          .append("a.card{display:flex;justify-content:space-between;align-items:center;gap:12px;text-decoration:none;color:#e8eaed;background:#1b2027;border:1px solid #232a33;border-radius:14px;padding:16px 18px;}")
          .append("a.card:hover{background:#232a33;} .nm{font-weight:600;word-break:break-word;} .sz{color:#9aa4b2;font-size:12px;white-space:nowrap;}")
          .append(".hint{color:#9aa4b2;font-size:12px;padding:0 20px 18px;}")
          .append("</style></head><body>")
          .append("<header><h1>Cryndal Files</h1><div class=sub>Offline share - click a file to download</div></header><ul>");
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            String sz = it.size >= 0 ? Util.formatSize(it.size) : "folder";
            sb.append("<li><a class=card href='/f/").append(i)
              .append("'><span class=nm>").append(escape(it.name))
              .append("</span><span class=sz>").append(sz).append("</span></a></li>");
        }
        if (items.isEmpty()) sb.append("<li><div class=sub>Nothing is shared yet.</div></li>");
        sb.append("</ul><div class=hint>Keep the phone screen open while downloading.</div>")
          .append("</body></html>");
        write(s, "text/html; charset=utf-8", sb.toString().getBytes("UTF-8"));
    }

    private void write(Socket s, String type, byte[] body) throws IOException {
        OutputStream out = new BufferedOutputStream(s.getOutputStream());
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }

    private void sendItem(Socket s, int idx, String range) throws IOException {
        if (idx < 0 || idx >= items.size()) { send404(s); return; }
        Item it = items.get(idx);
        OutputStream raw = new BufferedOutputStream(s.getOutputStream(), 64 * 1024);

        if (it.file != null) {
            File f = it.file;
            long length = f.length();
            long start = 0, end = length - 1;
            boolean partial = false;
            if (range != null && range.startsWith("bytes=")) {
                try {
                    String r = range.substring(6);
                    int dash = r.indexOf('-');
                    String a = r.substring(0, dash).trim();
                    String b = r.substring(dash + 1).trim();
                    if (!a.isEmpty()) start = Long.parseLong(a);
                    if (!b.isEmpty()) end = Long.parseLong(b);
                    if (end >= length) end = length - 1;
                    if (start < 0) start = 0;
                    if (start > end) { start = 0; end = length - 1; }
                    else partial = true;
                } catch (Exception ignored) {
                    start = 0; end = length - 1; partial = false;
                }
            }
            long len = end - start + 1;
            StringBuilder h = new StringBuilder();
            h.append(partial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
            h.append("Content-Type: ").append(Util.mime(f)).append("\r\n");
            h.append("Content-Length: ").append(len).append("\r\n");
            h.append("Accept-Ranges: bytes\r\n");
            if (partial) {
                h.append("Content-Range: bytes ").append(start).append("-")
                 .append(end).append("/").append(length).append("\r\n");
            }
            h.append("Content-Disposition: attachment; filename=\"")
             .append(sanitize(it.name)).append("\"\r\nConnection: close\r\n\r\n");
            raw.write(h.toString().getBytes("UTF-8"));

            FileInputStream fis = new FileInputStream(f);
            try {
                long skip = start;
                while (skip > 0) {
                    long n = fis.skip(skip);
                    if (n <= 0) break;
                    skip -= n;
                }
                byte[] buf = new byte[64 * 1024];
                long remaining = len, done = 0;
                int n;
                while (remaining > 0
                        && (n = fis.read(buf, 0, (int) Math.min(buf.length, remaining))) > 0) {
                    raw.write(buf, 0, n);
                    remaining -= n;
                    done += n;
                    progress(it.name, done, len);
                }
            } finally {
                try { fis.close(); } catch (Exception ignored) {}
            }
            raw.flush();
            log("downloaded " + it.name + " (" + Util.formatSize(len) + ")");
        } else {
            raw.write(("HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\n"
                    + "Content-Disposition: attachment; filename=\""
                    + sanitize(it.name) + "\"\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            ZipOutputStream zos = new ZipOutputStream(raw);
            try {
                addDir(it.dir, it.dir.getName(), zos);
                zos.finish();
            } finally {
                try { zos.close(); } catch (Exception ignored) {}
            }
            raw.flush();
            log("downloaded folder " + it.name);
        }
    }

    private void addDir(File dir, String base, ZipOutputStream zos) throws IOException {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File c : kids) {
            String entry = base + "/" + c.getName();
            if (c.isDirectory()) {
                addDir(c, entry, zos);
            } else {
                zos.putNextEntry(new ZipEntry(entry));
                FileInputStream in = new FileInputStream(c);
                try {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                } finally {
                    try { in.close(); } catch (Exception ignored) {}
                }
                zos.closeEntry();
            }
        }
    }

    private void send404(Socket s) throws IOException {
        byte[] body = "Not found".getBytes("UTF-8");
        OutputStream out = s.getOutputStream();
        out.write(("HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\nContent-Length: "
                + body.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        out.write(body);
        out.flush();
    }

    private void log(String line) {
        if (listener != null) listener.onLog(line);
    }

    private void progress(String name, long done, long total) {
        if (listener != null) listener.onProgress(name, done, total);
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return -1; }
    }

    private static String sanitize(String s) {
        return s.replace('"', '_').replace('\n', '_').replace('\r', '_');
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
