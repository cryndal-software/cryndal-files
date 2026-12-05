/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Looks at GitHub for a newer release of Cryndal Files.
 *
 * The api.github.com endpoint is avoided: shared mobile NATs hit its
 * unauthenticated limit often and answer 403. The redirect of
 * /releases/latest and the releases atom feed carry no such limit.
 */
final class UpdateChecker {

    static final String REPO = "https://github.com/cryndal-software/cryndal-files";
    private static final String ATOM = REPO + "/releases.atom";
    private static final String UA = "Mozilla/5.0 (Linux; Android 13) CryndalFiles";

    private static final Pattern TAG =
            Pattern.compile("releases/tag/([A-Za-z0-9._-]+)");
    private static final Pattern APK_LINK =
            Pattern.compile("href=\"([^\"]+\\.apk)\"", Pattern.CASE_INSENSITIVE);

    interface Result {
        /** version and apkUrl are null when there is nothing new or the check failed. */
        void done(String version, String apkUrl);
    }

    private UpdateChecker() { }

    static String currentVersion(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    /** Runs on a background thread and calls back on the main thread. */
    static void check(final Context ctx, final Result cb) {
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                String version = null;
                String apk = null;
                try {
                    String tag = tagFromRedirect();
                    if (tag == null) tag = tagFromAtom();
                    if (tag != null) {
                        String clean = tag.replaceFirst("^[vV]", "").trim();
                        if (newer(clean, currentVersion(ctx))) {
                            version = clean;
                            apk = apkFor(tag);
                        }
                    }
                } catch (Exception ignored) {
                }
                final String v = version;
                final String a = apk;
                ui.post(new Runnable() {
                    @Override public void run() {
                        try { cb.done(v, a); } catch (Exception ignored) { }
                    }
                });
            }
        }).start();
    }

    private static String tagFromRedirect() {
        HttpURLConnection cn = null;
        try {
            String url = REPO + "/releases/latest";
            for (int i = 0; i < 6; i++) {
                cn = (HttpURLConnection) new URL(url).openConnection();
                cn.setConnectTimeout(10000);
                cn.setReadTimeout(10000);
                cn.setInstanceFollowRedirects(false);
                cn.setRequestProperty("User-Agent", UA);
                int code = cn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = cn.getHeaderField("Location");
                    cn.disconnect();
                    cn = null;
                    if (loc == null) return null;
                    url = new URL(new URL(url), loc).toString();
                    continue;
                }
                if (code == 200) return firstTag(url);
                return null;
            }
            return null;
        } catch (Exception e) {
            return null;
        } finally {
            if (cn != null) cn.disconnect();
        }
    }

    private static String tagFromAtom() {
        String body = get(ATOM);
        return body == null ? null : firstTag(body);
    }

    private static String firstTag(String text) {
        Matcher m = TAG.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /** Finds the APK asset on the release page. */
    private static String apkFor(String tag) {
        String body = get(REPO + "/releases/expanded_assets/" + tag);
        if (body != null) {
            Matcher m = APK_LINK.matcher(body);
            while (m.find()) {
                String href = m.group(1);
                if (href.startsWith("/")) href = "https://github.com" + href;
                return href;
            }
        }
        return null;
    }

    private static String get(String url) {
        HttpURLConnection cn = null;
        InputStream in = null;
        try {
            String u = url;
            for (int i = 0; i < 6; i++) {
                cn = (HttpURLConnection) new URL(u).openConnection();
                cn.setConnectTimeout(10000);
                cn.setReadTimeout(15000);
                cn.setInstanceFollowRedirects(false);
                cn.setRequestProperty("User-Agent", UA);
                int code = cn.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = cn.getHeaderField("Location");
                    cn.disconnect();
                    cn = null;
                    if (loc == null) return null;
                    u = new URL(new URL(u), loc).toString();
                    continue;
                }
                if (code != 200) return null;
                in = cn.getInputStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                return bos.toString("UTF-8");
            }
            return null;
        } catch (Exception e) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
            if (cn != null) cn.disconnect();
        }
    }

    /** "1.2.0" style comparison. A stable build wins over the same number with a suffix. */
    static boolean newer(String a, String b) {
        int[] x = parts(a);
        int[] y = parts(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? x[i] : 0;
            int q = i < y.length ? y[i] : 0;
            if (p != q) return p > q;
        }
        return !prerelease(a) && prerelease(b);
    }

    private static boolean prerelease(String v) {
        return v != null && v.trim().toLowerCase(Locale.US).contains("-");
    }

    private static int[] parts(String v) {
        if (v == null) return new int[0];
        String clean = v.trim().toLowerCase(Locale.US).replaceAll("[^0-9.]", "");
        if (clean.length() == 0) return new int[0];
        String[] bits = clean.split("\\.");
        int[] out = new int[bits.length];
        for (int i = 0; i < bits.length; i++) {
            try { out[i] = Integer.parseInt(bits[i]); } catch (Exception e) { out[i] = 0; }
        }
        return out;
    }
}
