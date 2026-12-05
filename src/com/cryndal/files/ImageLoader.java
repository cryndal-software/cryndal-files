/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Loads image thumbnails asynchronously and caches them in memory. */
public class ImageLoader {

    public interface Callback {
        void onImage(String path, Bitmap bitmap);
    }

    private final LruCache<String, Bitmap> cache;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());

    public ImageLoader() {
        int max = (int) (Runtime.getRuntime().maxMemory() / 8);
        if (max < 2 * 1024 * 1024) max = 2 * 1024 * 1024;
        cache = new LruCache<String, Bitmap>(max) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
    }

    public Bitmap get(String path) {
        return cache.get(path);
    }

    public void load(final String path, final int req, final Callback cb) {
        Bitmap cached = cache.get(path);
        if (cached != null) {
            cb.onImage(path, cached);
            return;
        }
        pool.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap b = decode(path, req);
                if (b == null) return;
                cache.put(path, b);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onImage(path, b);
                    }
                });
            }
        });
    }

    private Bitmap decode(String path, int req) {
        try {
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, probe);
            int scale = 1;
            while (probe.outWidth / scale > req * 2 || probe.outHeight / scale > req * 2) {
                scale *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = scale;
            return BitmapFactory.decodeFile(path, opts);
        } catch (Throwable t) {
            return null;
        }
    }
}
