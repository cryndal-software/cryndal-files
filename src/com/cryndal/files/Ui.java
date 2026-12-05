/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Tiny UI kit so the viewer screens share one clean, themed look. */
public final class Ui {

    private Ui() {}

    /** Builds a themed context from the app's stored theme choice (system / light / dark). */
    public static Context themed(Context base) {
        SharedPreferences p = base.getSharedPreferences("files", Context.MODE_PRIVATE);
        int t = p.getInt("theme", 0);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        if (t == 1) {
            cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_NO;
        } else if (t == 2) {
            cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
        }
        return base.createConfigurationContext(cfg);
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static int color(Context c, int res) {
        return c.getResources().getColor(res);
    }

    /** Rounded solid background. */
    public static GradientDrawable rounded(Context c, int fill, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    /** Rounded solid background with a thin border. */
    public static GradientDrawable roundedStroke(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable d = rounded(c, fill, radiusDp);
        d.setStroke(dp(c, 1f), stroke);
        return d;
    }

    /** Filled pill button with bold white text. */
    public static TextView pill(Activity a, String label, int fillColorRes, View.OnClickListener l) {
        TextView b = new TextView(a);
        b.setText(label);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(a, 18), dp(a, 10), dp(a, 18), dp(a, 10));
        b.setBackground(rounded(a, color(a, fillColorRes), 22));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(l);
        return b;
    }

    /** Text-only action (for secondary actions). */
    public static TextView ghostAction(Activity a, String label, int textColorRes, View.OnClickListener l) {
        TextView b = new TextView(a);
        b.setText(label);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(color(a, textColorRes));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(l);
        return b;
    }

    /**
     * Standard top bar: back arrow, bold title, optional right-side view.
     * Returns the bar; caller adds it to the column.
     */
    public static LinearLayout topBar(final Activity a, String title, View right) {
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(color(a, R.color.bg));
        bar.setPadding(dp(a, 4), dp(a, 6), dp(a, 10), dp(a, 6));
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageButton back = new ImageButton(a);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(color(a, R.color.iconDefault));
        back.setBackgroundColor(Color.TRANSPARENT);
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        back.setPadding(dp(a, 10), dp(a, 10), dp(a, 10), dp(a, 10));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44));
        back.setLayoutParams(blp);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.onBackPressed(); }
        });
        bar.addView(back);

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(19);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(color(a, R.color.textPrimary));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        tlp.setMargins(dp(a, 4), 0, dp(a, 8), 0);
        t.setLayoutParams(tlp);
        bar.addView(t);

        if (right != null) {
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.gravity = Gravity.CENTER_VERTICAL;
            right.setLayoutParams(rlp);
            bar.addView(right);
        }
        return bar;
    }
}
