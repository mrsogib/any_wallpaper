package com.mrsogib.anywallpaper

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Canvas
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min

/** Full screen crop: drag to move, pinch to zoom, then Save. */
class CropActivity : Activity() {
    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val item = intent.getStringExtra("item")
        val picture = item?.let { Picture.load(this, it, 2400) }
        if (item == null || picture == null) {
            Toast.makeText(this, "Cannot open this image", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val crop = Store.crop(this, item)
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                crop[2] = (crop[2] * detector.scaleFactor).coerceIn(1f, 5f)
                return true
            }
        })
        val view = object : View(this) {
            override fun onDraw(canvas: Canvas) = picture.draw(canvas, Store.CROP, crop, 0)
        }
        val drag = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                val r = picture.place(Store.CROP, view.width.toFloat(), view.height.toFloat(), crop)
                // limit the centre so dragging past an edge does not build up an unseen offset
                val mx = view.width / 2f / r.width()
                val my = view.height / 2f / r.height()
                crop[0] = max(mx, min(1 - mx, crop[0] + distanceX / r.width()))
                crop[1] = max(my, min(1 - my, crop[1] + distanceY / r.height()))
                return true
            }
        })
        view.setOnTouchListener { v, e ->
            pinch.onTouchEvent(e)
            drag.onTouchEvent(e)
            v.invalidate()
            true
        }
        val save = Button(this)
        save.text = "Save"
        save.setOnClickListener {
            Store.prefs(this).edit().putFloat("cx:$item", crop[0]).putFloat("cy:$item", crop[1]).putFloat("zoom:$item", crop[2]).apply()
            finish()
        }
        val root = FrameLayout(this)
        root.addView(view)
        val lp = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        lp.bottomMargin = (64 * resources.displayMetrics.density).toInt()
        root.addView(save, lp)
        setContentView(root)
    }
}
