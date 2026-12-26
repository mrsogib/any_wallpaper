package com.mrsogib.anywallpaper

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.concurrent.Executors

/** All images with thumbnails; tap one to give it its own view mode. */
class ItemsActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val thumbs = LruCache<String, Picture>(60)
    private var items: List<String> = emptyList()
    private var adapter: BaseAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        items = Store.list(this, "items")
        val rows = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int): Any = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View = row(items[position], convertView)
        }
        adapter = rows
        val list = ListView(this)
        list.fitsSystemWindows = true
        list.adapter = rows
        list.setOnItemClickListener { _, _, position, _ -> choose(items[position]) }
        setContentView(list)
    }

    override fun onResume() {
        super.onResume()
        adapter?.notifyDataSetChanged()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun row(item: String, old: View?): View {
        val row = old as LinearLayout? ?: LinearLayout(this).also {
            it.setPadding(16, 16, 16, 16)
            it.addView(ImageView(this), LinearLayout.LayoutParams(160, 160))
            val t = TextView(this)
            t.setPadding(24, 0, 0, 0)
            it.addView(t)
        }
        val image = row.getChildAt(0) as ImageView
        val own = Store.prefs(this).getInt("fit:$item", -1)
        (row.getChildAt(1) as TextView).text = Store.prefs(this).getString("name:$item", "image") +
            "\n" + (if (own < 0) "Same as all" else Store.FIT_NAMES[own])
        image.tag = item   // rows are reused, so remember which image this one is waiting for
        val cached = thumbs.get(item)
        image.setImageBitmap(cached?.bitmap)
        if (cached == null) worker.execute {
            if (item != image.tag) return@execute   // row already scrolled away
            val loaded = Picture.load(applicationContext, item, 240) ?: return@execute
            if (loaded.bitmap == null) {            // GIF: draw its first frame as the thumbnail
                val first = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
                loaded.draw(Canvas(first), Store.FIT, null, 0)
                loaded.bitmap = first
            }
            runOnUiThread {
                thumbs.put(item, loaded)
                if (item == image.tag) image.setImageBitmap(loaded.bitmap)
            }
        }
        return row
    }

    private fun choose(item: String) {
        val options = arrayOf("Same as all", "Fill", "Fit", "Crop (drag and zoom)", "Stretch")
        AlertDialog.Builder(this).setTitle("View for this image").setItems(options) { _, which ->
            val e = Store.prefs(this).edit()
            if (which == 0) e.remove("fit:$item") else e.putInt("fit:$item", which - 1)
            e.apply()
            adapter?.notifyDataSetChanged()
            if (which - 1 == Store.CROP) startActivity(Intent(this, CropActivity::class.java).putExtra("item", item))
        }.show()
    }
}
