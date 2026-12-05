/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.File;

/**
 * Root detection. Android refuses to list "/" for a normal app (SELinux), and
 * without a rooted phone there is no `su` binary, so real system browsing is
 * impossible. This class only answers "is this phone rooted?" and lists "/" via
 * su when it is.
 */
public final class Root {

    private static Boolean cached;

    private Root() {}

    /** True only when `su -c id` answers with uid=0. Never blocks longer than 2s. */
    public static synchronized boolean available() {
        if (cached != null) return cached;
        if (!hasSuBinary()) {
            cached = Boolean.FALSE;
            return cached;
        }
        cached = trySu() ? Boolean.TRUE : Boolean.FALSE;
        return cached;
    }

    private static boolean hasSuBinary() {
        String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
                "/system/sbin/su", "/vendor/bin/su"};
        for (String p : paths) {
            try {
                if (new File(p).exists()) return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static boolean trySu() {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            final Process proc = p;
            final boolean[] done = {false};
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        BufferedReader r = new BufferedReader(
                                new InputStreamReader(proc.getInputStream()));
                        String line = r.readLine();
                        r.close();
                        done[0] = line != null && line.contains("uid=0");
                    } catch (Throwable ignored) {}
                }
            });
            t.setDaemon(true);
            t.start();
            t.join(1800);
            if (t.isAlive()) {
                try { p.destroy(); } catch (Throwable ignored) {}
                return false;
            }
            return done[0];
        } catch (Throwable t) {
            return false;
        } finally {
            if (p != null) {
                try { p.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    /** Root-only file listing, used when the phone really is rooted. */
    public static String[] listAsRoot(String path) {
        if (!available()) return null;
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "ls -a " + quote(path)});
            p.waitFor();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            java.util.List<String> out = new java.util.ArrayList<String>();
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.isEmpty() && !line.equals(".") && !line.equals("..")) out.add(line);
            }
            r.close();
            return out.isEmpty() ? null : out.toArray(new String[0]);
        } catch (Throwable t) {
            return null;
        } finally {
            if (p != null) {
                try { p.destroy(); } catch (Throwable ignored) {}
            }
        }
    }

    private static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
