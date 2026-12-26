package com.mrsogib.anywallpaper

import android.app.Activity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Small helpers so the screens can be built in code. */
object Ui {
    /** A scrolling vertical page. */
    fun page(a: Activity): LinearLayout {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        val pad = (16 * a.resources.displayMetrics.density).toInt()
        box.setPadding(pad, pad, pad, pad)
        val scroll = ScrollView(a)
        scroll.fitsSystemWindows = true   // keeps content clear of the status and navigation bars
        scroll.addView(box)
        a.setContentView(scroll)
        return box
    }

    fun button(box: LinearLayout, label: String, action: () -> Unit): Button {
        val b = Button(box.context)
        b.text = label
        b.isAllCaps = false
        b.setOnClickListener { action() }
        box.addView(b)
        return b
    }

    fun text(box: LinearLayout, s: String) {
        val t = TextView(box.context)
        t.text = s
        t.textSize = 16f
        t.setPadding(0, 16, 0, 16)
        box.addView(t)
    }
}
