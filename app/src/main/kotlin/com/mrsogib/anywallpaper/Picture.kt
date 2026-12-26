@file:Suppress("DEPRECATION")   // Movie is old, but plays GIFs on every version from Android 6

package com.mrsogib.anywallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Movie
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.caverock.androidsvg.SVG
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** One loaded image (still or GIF), and how to draw it in each fit mode. */
class Picture private constructor() {
    var bitmap: Bitmap? = null   // still images and SVG
    var movie: Movie? = null     // animated GIF
    var w = 0
    var h = 0

    /** Where the image goes on a screen of vw x vh. */
    fun place(mode: Int, vw: Float, vh: Float, crop: FloatArray?): RectF {
        if (mode == Store.STRETCH) return RectF(0f, 0f, vw, vh)
        var s = if (mode == Store.FIT) min(vw / w, vh / h) else max(vw / w, vh / h)
        var left = (vw - w * s) / 2
        var top = (vh - h * s) / 2
        if (mode == Store.CROP && crop != null) {
            s *= crop[2]
            // keep the chosen centre, but never leave an empty edge
            left = max(vw - w * s, min(0f, vw / 2 - crop[0] * w * s))
            top = max(vh - h * s, min(0f, vh / 2 - crop[1] * h * s))
        }
        return RectF(left, top, left + w * s, top + h * s)
    }

    fun draw(canvas: Canvas, mode: Int, crop: FloatArray?, time: Long) {
        canvas.drawColor(Color.BLACK)   // bars around "Fit", and behind transparency
        val r = place(mode, canvas.width.toFloat(), canvas.height.toFloat(), crop)
        val gif = movie
        if (gif == null) {
            bitmap?.let { canvas.drawBitmap(it, null, r, Paint(Paint.FILTER_BITMAP_FLAG)) }
        } else {
            gif.setTime((time % gif.duration()).toInt())
            canvas.save()
            canvas.translate(r.left, r.top)
            canvas.scale(r.width() / w, r.height() / h)
            gif.draw(canvas, 0f, 0f)
            canvas.restore()
        }
    }

    companion object {
        /** Loads an image; returns null if it cannot be read. maxSide limits memory use. */
        fun load(c: Context, item: String, maxSide: Int): Picture? = try {
            val uri = Uri.parse(item)
            val mime = c.contentResolver.getType(uri) ?: ""
            val name = (Store.prefs(c).getString("name:$item", "") ?: "").lowercase(Locale.ROOT)
            val p = Picture()
            if (mime == "image/gif" || name.endsWith(".gif")) {
                val data = read(c, uri)
                val m: Movie? = Movie.decodeByteArray(data, 0, data.size)
                // a one-frame GIF is loaded as a normal image below
                if (m != null && m.duration() > 0 && m.width() > 0) p.movie = m
            }
            val gif = p.movie
            if (gif != null) {
                p.w = gif.width()
                p.h = gif.height()
                p
            } else {
                val b = if (mime.startsWith("image/svg") || name.endsWith(".svg")) svg(c, uri, maxSide)
                        else bitmap(c, uri, maxSide, mime)
                if (b == null) null else p.apply { bitmap = b; w = b.width; h = b.height }
            }
        } catch (e: Exception) {
            null   // one bad file must not crash the wallpaper
        } catch (e: OutOfMemoryError) {
            null
        }

        private fun open(c: Context, uri: Uri) = c.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open")

        private fun read(c: Context, uri: Uri): ByteArray = open(c, uri).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                if (out.size() > 40_000_000) throw IOException("GIF too large")
            }
            out.toByteArray()
        }

        private fun bitmap(c: Context, uri: Uri, maxSide: Int, mime: String): Bitmap? {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true   // first pass reads only the size
            open(c, uri).use { BitmapFactory.decodeStream(it, null, o) }
            o.inSampleSize = 1
            while (max(o.outWidth, o.outHeight) / o.inSampleSize > maxSide) o.inSampleSize *= 2
            o.inJustDecodeBounds = false
            val b: Bitmap? = open(c, uri).use { BitmapFactory.decodeStream(it, null, o) }
            // Camera JPEGs store rotation separately; apply it (HEIC is already rotated by Android).
            if (b == null || mime != "image/jpeg") return b
            return open(c, uri).use {
                val exif = ExifInterface(it)
                val m = Matrix()
                m.postRotate(exif.rotationDegrees.toFloat())
                if (exif.isFlipped) m.preScale(-1f, 1f)
                if (m.isIdentity) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
            }
        }

        private fun svg(c: Context, uri: Uri, maxSide: Int): Bitmap = open(c, uri).use {
            val svg = SVG.getFromInputStream(it)
            val box: RectF? = svg.documentViewBox
            var w = box?.width() ?: svg.documentWidth
            var h = box?.height() ?: svg.documentHeight
            if (w <= 0 || h <= 0) { w = 1000f; h = 1000f }
            if (box == null) svg.setDocumentViewBox(0f, 0f, w, h)   // lets the drawing scale up sharply
            val s = maxSide / max(w, h)
            val b = Bitmap.createBitmap(max(1, (w * s).toInt()), max(1, (h * s).toInt()), Bitmap.Config.ARGB_8888)
            svg.setDocumentWidth("100%")
            svg.setDocumentHeight("100%")
            svg.renderToCanvas(Canvas(b))
            b
        }
    }
}
