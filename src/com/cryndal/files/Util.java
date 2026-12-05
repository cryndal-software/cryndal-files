/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Small helper: size, date, extension, mime, icon. */
public final class Util {

    private static final SimpleDateFormat DATE =
            new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US);

    private Util() {}

    public static String formatSize(long bytes) {
        if (bytes < 0) bytes = 0;
        if (bytes < 1024) return bytes + " B";
        double k = bytes / 1024.0;
        if (k < 1024) return String.format(Locale.US, "%.1f KB", k);
        double m = k / 1024.0;
        if (m < 1024) return String.format(Locale.US, "%.1f MB", m);
        double g = m / 1024.0;
        return String.format(Locale.US, "%.2f GB", g);
    }

    public static String date(long ms) {
        return DATE.format(new Date(ms));
    }

    /** File extension, lowercase, without the dot. */
    public static String ext(File f) {
        String n = f.getName();
        int i = n.lastIndexOf('.');
        if (i < 0 || i == n.length() - 1) return "";
        return n.substring(i + 1).toLowerCase(Locale.US);
    }

    public static boolean isImage(File f) {
        if (f.isDirectory()) return false;
        String e = ext(f);
        return e.equals("jpg") || e.equals("jpeg") || e.equals("png") || e.equals("gif")
                || e.equals("webp") || e.equals("bmp") || e.equals("heic") || e.equals("heif");
    }

    public static String mime(File f) {
        if (f.isDirectory()) return "resource/folder";
        String e = ext(f);
        if (e.equals("apk")) return "application/vnd.android.package-archive";
        if (e.equals("zip")) return "application/zip";
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e);
        return m != null ? m : "*/*";
    }

    public static int iconFor(File f) {
        if (f.isDirectory()) return R.drawable.ic_folder;
        String e = ext(f);
        if (e.equals("jpg") || e.equals("jpeg") || e.equals("png") || e.equals("gif")
                || e.equals("webp") || e.equals("bmp") || e.equals("heic") || e.equals("heif"))
            return R.drawable.ic_image;
        if (e.equals("mp4") || e.equals("mkv") || e.equals("3gp") || e.equals("webm")
                || e.equals("avi") || e.equals("mov") || e.equals("flv") || e.equals("m4v"))
            return R.drawable.ic_video;
        if (e.equals("mp3") || e.equals("wav") || e.equals("aac") || e.equals("ogg")
                || e.equals("m4a") || e.equals("flac") || e.equals("opus") || e.equals("amr"))
            return R.drawable.ic_audio;
        if (e.equals("pdf")) return R.drawable.ic_pdf;
        if (e.equals("zip") || e.equals("rar") || e.equals("7z") || e.equals("tar")
                || e.equals("gz") || e.equals("bz2") || e.equals("xz") || e.equals("tgz"))
            return R.drawable.ic_zip;
        if (e.equals("apk") || e.equals("xapk") || e.equals("apks") || e.equals("aab"))
            return R.drawable.ic_apk;
        if (e.equals("java") || e.equals("js") || e.equals("ts") || e.equals("html")
                || e.equals("htm") || e.equals("css") || e.equals("json") || e.equals("xml")
                || e.equals("py") || e.equals("c") || e.equals("cpp") || e.equals("h")
                || e.equals("kt") || e.equals("sh") || e.equals("php") || e.equals("rb")
                || e.equals("go") || e.equals("rs") || e.equals("sql") || e.equals("yml")
                || e.equals("yaml") || e.equals("gradle") || e.equals("vue") || e.equals("svelte"))
            return R.drawable.ic_code;
        if (e.equals("txt") || e.equals("doc") || e.equals("docx") || e.equals("md")
                || e.equals("csv") || e.equals("log") || e.equals("rtf") || e.equals("xls")
                || e.equals("xlsx") || e.equals("ppt") || e.equals("pptx") || e.equals("epub"))
            return R.drawable.ic_doc;
        return R.drawable.ic_file;
    }

    /** Short path like "~/Download/a.txt" when under the home folder. */
    public static String prettyPath(File f, File home) {
        String p = f.getAbsolutePath();
        String h = home.getAbsolutePath();
        if (!h.equals("/") && p.startsWith(h + "/")) return "~/" + p.substring(h.length() + 1);
        return p;
    }

    /** Decode an image file scaled down so the longest side is at most `maxPx`. */
    public static Bitmap decodeBitmap(String path, int maxPx) {
        try {
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, probe);
            if (probe.outWidth <= 0 || probe.outHeight <= 0) return null;
            int scale = 1;
            while (probe.outWidth / scale > maxPx || probe.outHeight / scale > maxPx) {
                scale *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = scale;
            return BitmapFactory.decodeFile(path, opts);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Decode and apply EXIF orientation so phone photos are not sideways. */
    public static Bitmap decodeRotated(String path, int maxPx) {
        Bitmap b = decodeBitmap(path, maxPx);
        if (b == null) return null;
        try {
            android.media.ExifInterface ex = new android.media.ExifInterface(path);
            int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            Matrix m = new Matrix();
            switch (o) {
                case 2: m.postScale(-1, 1); break;
                case 3: m.postRotate(180); break;
                case 4: m.postScale(1, -1); break;
                case 5: m.postScale(-1, 1); m.postRotate(90); break;
                case 6: m.postRotate(90); break;
                case 7: m.postScale(-1, 1); m.postRotate(270); break;
                case 8: m.postRotate(270); break;
                default: return b;
            }
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            return r;
        } catch (Throwable t) {
            return b;
        }
    }
}
