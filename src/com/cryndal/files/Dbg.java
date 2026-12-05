/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Tiny in-app logger. Keeps the last 300 lines in memory and appends them to a
 * file the user can look at from the Debug log screen, so problems can be
 * reported without a PC and without adb.
 */
public class Dbg {

    private static final List<String> lines = new ArrayList<String>();
    private static File logFile;
    private static boolean inited = false;

    public static void init(Context c) {
        if (inited) return;
        inited = true;
        try {
            File dir = c.getExternalFilesDir(null);
            if (dir != null) {
                logFile = new File(dir, "cryndal-debug.log");
            }
        } catch (Throwable t) {
            logFile = null;
        }
        log("---- app started ----");
    }

    public static synchronized void log(String msg) {
        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String line = time + "  " + msg;
        Log.d("CryndalFiles", msg);
        lines.add(line);
        while (lines.size() > 300) {
            lines.remove(0);
        }
        if (logFile != null) {
            FileWriter w = null;
            try {
                w = new FileWriter(logFile, true);
                w.write(line + "\n");
            } catch (Throwable ignored) {
                // logging must never crash the app
            } finally {
                if (w != null) {
                    try { w.close(); } catch (Throwable ignored) { }
                }
            }
        }
    }

    /** Logs the stack trace of a caught exception so it shows up in the log screen. */
    public static void logError(String where, Throwable t) {
        log("ERROR in " + where + ": " + t);
        for (StackTraceElement e : t.getStackTrace()) {
            log("    at " + e.toString());
        }
        Throwable cause = t.getCause();
        if (cause != null) {
            log("  caused by: " + cause);
        }
    }

    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            sb.append(l).append('\n');
        }
        if (sb.length() == 0 && logFile != null && logFile.exists()) {
            BufferedReader r = null;
            try {
                r = new BufferedReader(new FileReader(logFile));
                String l;
                while ((l = r.readLine()) != null) {
                    sb.append(l).append('\n');
                }
            } catch (Throwable ignored) {
            } finally {
                if (r != null) {
                    try { r.close(); } catch (Throwable ignored) { }
                }
            }
        }
        if (sb.length() == 0) {
            return "(log is empty)";
        }
        return sb.toString();
    }

    public static synchronized void clear() {
        lines.clear();
        if (logFile != null && logFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            logFile.delete();
        }
        log("---- log cleared ----");
    }

    public static File file() {
        return logFile;
    }
}
