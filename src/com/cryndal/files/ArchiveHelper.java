/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Create and open zip (protected against zip-slip). */
public final class ArchiveHelper {

    private ArchiveHelper() {}

    public static void zipFiles(List<File> files, File zipOut) throws IOException {
        ZipOutputStream out = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(zipOut)));
        try {
            for (File f : files) addToZip(f, "", out);
        } finally {
            try { out.close(); } catch (Exception ignored) {}
        }
    }

    /** Zips a whole folder so it can be sent as one file. */
    public static void zipFolder(File dir, File zipOut) throws IOException {
        ZipOutputStream out = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(zipOut), 64 * 1024));
        try {
            addToZip(dir, "", out);
        } finally {
            try { out.close(); } catch (Exception ignored) {}
        }
    }

    private static void addToZip(File f, String base, ZipOutputStream z) throws IOException {
        String entry = base.isEmpty() ? f.getName() : base + "/" + f.getName();
        if (f.isDirectory()) {
            z.putNextEntry(new ZipEntry(entry + "/"));
            z.closeEntry();
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) addToZip(c, entry, z);
            }
        } else {
            z.putNextEntry(new ZipEntry(entry));
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) z.write(buf, 0, n);
            } finally {
                try { in.close(); } catch (Exception ignored) {}
            }
            z.closeEntry();
        }
    }

    public static void extractZip(File zip, File outDir) throws IOException {
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new IOException("Folder could not be created");
        }
        String base = outDir.getCanonicalPath();
        ZipInputStream zin = new ZipInputStream(
                new BufferedInputStream(new FileInputStream(zip)));
        try {
            byte[] buf = new byte[8192];
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                File target = new File(outDir, e.getName());
                String canonical = target.getCanonicalPath();
                if (!canonical.equals(base) && !canonical.startsWith(base + File.separator)) {
                    throw new IOException("Unsafe entry: " + e.getName());
                }
                if (e.isDirectory()) {
                    target.mkdirs();
                } else {
                    File parent = target.getParentFile();
                    if (parent != null) parent.mkdirs();
                    FileOutputStream fos = new FileOutputStream(target);
                    try {
                        int n;
                        while ((n = zin.read(buf)) > 0) fos.write(buf, 0, n);
                    } finally {
                        try { fos.close(); } catch (Exception ignored) {}
                    }
                }
                zin.closeEntry();
            }
        } finally {
            try { zin.close(); } catch (Exception ignored) {}
        }
    }
}
