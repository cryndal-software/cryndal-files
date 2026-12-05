/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Soft radar pulse used behind the share and receive icons. */
public class PulseView extends View {

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float phase;
    private ValueAnimator anim;
    private int color = 0xFF00897B;

    public PulseView(Context c) {
        super(c);
        ring.setStyle(Paint.Style.STROKE);
        core.setStyle(Paint.Style.FILL);
    }

    public void setColor(int c) {
        color = c;
        invalidate();
    }

    public void startPulse() {
        if (anim != null && anim.isRunning()) return;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(2200);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                phase = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    public void stopPulse() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startPulse();
    }

    @Override protected void onDetachedFromWindow() {
        stopPulse();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float maxR = Math.min(cx, cy);
        if (maxR <= 0) return;
        int baseAlpha = (color >> 24) & 0xFF;
        if (baseAlpha == 0) baseAlpha = 255;
        int rgb = color & 0x00FFFFFF;

        for (int i = 0; i < 3; i++) {
            float p = (phase + i / 3f) % 1f;
            float r = maxR * (0.30f + 0.70f * p);
            int alpha = (int) (baseAlpha * (1f - p) * 0.45f);
            ring.setColor((alpha << 24) | rgb);
            ring.setStrokeWidth(Math.max(1f, maxR * 0.03f));
            canvas.drawCircle(cx, cy, r, ring);
        }

        core.setColor(((int) (baseAlpha * 0.12f) << 24) | rgb);
        canvas.drawCircle(cx, cy, maxR * 0.30f, core);
    }
}
