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
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/** Pinch-zoom, drag and double-tap-to-zoom image view. */
public class ZoomImageView extends View {

    private final Bitmap bmp;
    private final Matrix matrix = new Matrix();
    private final Matrix fitMatrix = new Matrix();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG
            | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private float fitScale = 1f;
    private float scale = 1f;
    private float lastX, lastY;
    private boolean dragging;

    public ZoomImageView(Context c, Bitmap bitmap) {
        super(c);
        this.bmp = bitmap;

        scaleDetector = new ScaleGestureDetector(c,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector d) {
                        if (bmp == null) return false;
                        float ns = scale * d.getScaleFactor();
                        float min = fitScale;
                        float max = fitScale * 5f;
                        if (ns < min) ns = min;
                        if (ns > max) ns = max;
                        float factor = ns / scale;
                        scale = ns;
                        matrix.postScale(factor, factor, d.getFocusX(), d.getFocusY());
                        invalidate();
                        return true;
                    }
                });

        gestureDetector = new GestureDetector(c,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        if (bmp == null) return false;
                        if (scale > fitScale * 1.1f) {
                            matrix.set(fitMatrix);
                            scale = fitScale;
                        } else {
                            float target = fitScale * 2.5f;
                            float factor = target / scale;
                            scale = target;
                            matrix.postScale(factor, factor, e.getX(), e.getY());
                        }
                        invalidate();
                        return true;
                    }
                });

        setBackgroundColor(0xFF000000);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        computeFit();
    }

    private void computeFit() {
        if (bmp == null || getWidth() == 0 || getHeight() == 0) return;
        float sx = (float) getWidth() / bmp.getWidth();
        float sy = (float) getHeight() / bmp.getHeight();
        fitScale = Math.min(sx, sy);
        float dx = (getWidth() - bmp.getWidth() * fitScale) / 2f;
        float dy = (getHeight() - bmp.getHeight() * fitScale) / 2f;
        fitMatrix.reset();
        fitMatrix.postScale(fitScale, fitScale);
        fitMatrix.postTranslate(dx, dy);
        matrix.set(fitMatrix);
        scale = fitScale;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bmp != null) canvas.drawBitmap(bmp, matrix, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);
        gestureDetector.onTouchEvent(e);
        if (!scaleDetector.isInProgress() && e.getPointerCount() == 1) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = e.getX();
                    lastY = e.getY();
                    dragging = true;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (dragging && scale > fitScale) {
                        float dx = e.getX() - lastX;
                        float dy = e.getY() - lastY;
                        lastX = e.getX();
                        lastY = e.getY();
                        matrix.postTranslate(dx, dy);
                        invalidate();
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    break;
                default:
                    break;
            }
        }
        return true;
    }
}
