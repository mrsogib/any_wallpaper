package com.mrsogib.anywallpaper;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

/** Full screen crop: drag to move, pinch to zoom, then Save. */
public class CropActivity extends Activity {
    private Picture picture;
    private float[] crop;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String item = getIntent().getStringExtra("item");
        crop = Store.crop(this, item);
        picture = Picture.load(this, item, 2400);
        if (picture == null) {
            Toast.makeText(this, "Cannot open this image", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        ScaleGestureDetector pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                crop[2] = Math.max(1f, Math.min(5f, crop[2] * d.getScaleFactor()));
                return true;
            }
        });
        View view = new View(this) {
            @Override protected void onDraw(Canvas canvas) { picture.draw(canvas, Store.CROP, crop, 0); }
        };
        GestureDetector drag = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                RectF r = picture.place(Store.CROP, view.getWidth(), view.getHeight(), crop);
                // limit the centre so dragging past an edge does not build up an unseen offset
                float mx = view.getWidth() / 2f / r.width(), my = view.getHeight() / 2f / r.height();
                crop[0] = Math.max(mx, Math.min(1 - mx, crop[0] + dx / r.width()));
                crop[1] = Math.max(my, Math.min(1 - my, crop[1] + dy / r.height()));
                return true;
            }
        });
        view.setOnTouchListener((v, e) -> {
            pinch.onTouchEvent(e);
            drag.onTouchEvent(e);
            v.invalidate();
            return true;
        });
        Button save = new Button(this);
        save.setText("Save");
        save.setOnClickListener(v -> {
            Store.prefs(this).edit().putFloat("cx:" + item, crop[0]).putFloat("cy:" + item, crop[1]).putFloat("zoom:" + item, crop[2]).apply();
            finish();
        });
        FrameLayout root = new FrameLayout(this);
        root.addView(view);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = (int) (64 * getResources().getDisplayMetrics().density);
        root.addView(save, lp);
        setContentView(root);
    }
}
