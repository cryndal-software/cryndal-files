/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.Set;

/** List/grid of files and folders (dark theme). */
public class FileAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final List<File> items;
    private final Set<File> selected;
    private final ImageLoader loader;
    private boolean grid = false;

    public FileAdapter(Context ctx, List<File> items, Set<File> selected, ImageLoader loader) {
        this.inflater = LayoutInflater.from(ctx);
        this.items = items;
        this.selected = selected;
        this.loader = loader;
    }

    public void setGrid(boolean grid) {
        this.grid = grid;
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public File getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        File f = getItem(position);
        if (grid) return bindGrid(f, convertView, parent);
        return bindList(f, convertView, parent);
    }

    private View bindList(File f, View convertView, ViewGroup parent) {
        View v = convertView;
        if (v == null) v = inflater.inflate(R.layout.item_file, parent, false);
        ImageView icon = v.findViewById(R.id.icon);
        TextView name = v.findViewById(R.id.name);
        TextView sub = v.findViewById(R.id.sub);
        ImageView check = v.findViewById(R.id.check);

        name.setText(f.getName());
        if (f.isDirectory()) {
            sub.setText("Folder");
        } else {
            sub.setText(Util.formatSize(f.length()) + "  •  " + Util.date(f.lastModified()));
        }
        boolean isSel = selected.contains(f);
        v.setBackgroundColor(isSel ? parent.getContext().getResources().getColor(R.color.cardSel) : 0x00000000);
        check.setVisibility(isSel ? View.VISIBLE : View.GONE);

        // Images and audio: bigger icon + bold name so they stand out
        if (Util.isImage(f) || isAudio(f)) {
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ViewGroup.LayoutParams lp = icon.getLayoutParams();
            lp.width = dp(parent.getContext(), 52);
            lp.height = dp(parent.getContext(), 52);
            icon.setLayoutParams(lp);
            name.setTypeface(null, Typeface.BOLD);
            name.setTextColor(parent.getContext().getResources().getColor(R.color.textPrimary));
        } else {
            icon.setScaleType(ImageView.ScaleType.CENTER);
            ViewGroup.LayoutParams lp = icon.getLayoutParams();
            lp.width = dp(parent.getContext(), 40);
            lp.height = dp(parent.getContext(), 40);
            icon.setLayoutParams(lp);
            name.setTypeface(null, Typeface.NORMAL);
            name.setTextColor(parent.getContext().getResources().getColor(R.color.textPrimary));
        }
        bindIcon(icon, f, 128);
        return v;
    }

    private View bindGrid(File f, View convertView, ViewGroup parent) {
        View v = convertView;
        if (v == null) v = inflater.inflate(R.layout.item_grid, parent, false);
        ImageView icon = v.findViewById(R.id.icon);
        TextView name = v.findViewById(R.id.name);
        TextView sub = v.findViewById(R.id.sub);

        name.setText(f.getName());
        sub.setText(f.isDirectory() ? "Folder" : Util.formatSize(f.length()));
        v.setBackgroundColor(selected.contains(f) ? parent.getContext().getResources().getColor(R.color.cardSel) : 0x00000000);

        // Images and audio: bigger icon in grid
        if (Util.isImage(f) || isAudio(f)) {
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ViewGroup.LayoutParams lp = icon.getLayoutParams();
            lp.width = dp(parent.getContext(), 72);
            lp.height = dp(parent.getContext(), 72);
            icon.setLayoutParams(lp);
            name.setTypeface(null, Typeface.BOLD);
        } else {
            icon.setScaleType(ImageView.ScaleType.CENTER);
            ViewGroup.LayoutParams lp = icon.getLayoutParams();
            lp.width = dp(parent.getContext(), 56);
            lp.height = dp(parent.getContext(), 56);
            icon.setLayoutParams(lp);
            name.setTypeface(null, Typeface.NORMAL);
        }
        bindIcon(icon, f, 160);
        return v;
    }

    private static boolean isAudio(File f) {
        if (f.isDirectory()) return false;
        String e = Util.ext(f);
        return e.equals("mp3") || e.equals("wav") || e.equals("aac") || e.equals("ogg")
                || e.equals("m4a") || e.equals("flac") || e.equals("opus") || e.equals("amr");
    }

    private void bindIcon(final ImageView iv, final File f, final int req) {
        final String path = f.getAbsolutePath();
        iv.setTag(path);
        if (Util.isImage(f)) {
            Bitmap cached = loader.get(path);
            if (cached != null) {
                iv.setImageBitmap(cached);
                return;
            }
            iv.setImageResource(R.drawable.ic_image);
            loader.load(path, req, new ImageLoader.Callback() {
                @Override
                public void onImage(String p, Bitmap b) {
                    if (path.equals(iv.getTag())) {
                        iv.setImageBitmap(b);
                    }
                }
            });
        } else {
            iv.setImageResource(Util.iconFor(f));
        }
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}