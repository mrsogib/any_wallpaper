package com.mrsogib.anywallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Added: the change animations.
 * What: draws one frame between the old screen (from) and the new one (to).
 * How: t goes from 0 (all old) to 1 (all new). Why a separate file: keeps WallService readable.
 * (ox, oy) is where circle and ripple start.
 */
class Transition(private val type: Int, val from: Bitmap, val to: Bitmap, private val ox: Float, private val oy: Float) {
    private val w = from.width
    private val h = from.height
    private val screen = Rect(0, 0, w, h)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    // distance from the start point to the farthest corner: a circle this big covers everything
    private val reach = hypot(max(ox, w - ox), max(oy, h - oy))

    // extra buffer, made only for ripple (changed: the pixelate buffer was removed with that animation)
    private val mix = if (type == RIPPLE) Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) else null
    private val verts = FloatArray((MESH_X + 1) * (MESH_Y + 1) * 2)

    fun draw(canvas: Canvas, t: Float) {
        val eased = t * t * (3 - 2 * t)   // gentle start and end
        when (type) {
            CIRCLE -> circle(canvas, eased)
            WIPE -> wipe(canvas, eased)
            ZOOM -> zoom(canvas, eased)
            RIPPLE -> ripple(canvas, t)
            else -> fade(canvas, eased)
        }
    }

    private fun fade(canvas: Canvas, t: Float) {
        canvas.drawBitmap(from, 0f, 0f, null)
        paint.alpha = (255 * t).toInt()
        canvas.drawBitmap(to, 0f, 0f, paint)
    }

    // Draws the new image only where the mask is solid, which gives a soft edge.
    private fun masked(canvas: Canvas, mask: Shader) {
        val image = BitmapShader(to, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        paint.alpha = 255
        paint.shader = ComposeShader(image, mask, PorterDuff.Mode.DST_IN)
        canvas.drawRect(screen, paint)
        paint.shader = null
    }

    private fun circle(canvas: Canvas, t: Float) {
        canvas.drawBitmap(from, 0f, 0f, null)
        if (t <= 0f) return
        val edge = w * .15f                       // width of the soft rim
        val radius = (reach + edge) * t
        val solid = max(0f, radius - edge) / radius
        masked(canvas, RadialGradient(ox, oy, radius, intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT),
            floatArrayOf(0f, solid, 1f), Shader.TileMode.CLAMP))
    }

    private fun wipe(canvas: Canvas, t: Float) {
        canvas.drawBitmap(from, 0f, 0f, null)
        val edge = w * .3f                        // width of the feathered edge
        val x = (w + edge) * t - edge             // sweeps left to right
        masked(canvas, LinearGradient(x, 0f, x + edge, 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP))
    }

    private fun zoom(canvas: Canvas, t: Float) {
        val s = 1f + .25f * t
        canvas.save()
        canvas.scale(s, s, w / 2f, h / 2f)
        paint.alpha = 255
        canvas.drawBitmap(from, 0f, 0f, paint)
        canvas.restore()
        paint.alpha = (255 * t).toInt()
        canvas.drawBitmap(to, 0f, 0f, paint)
    }

    // A circle reveal, then the whole picture is bent like water around the circle's edge.
    private fun ripple(canvas: Canvas, t: Float) {
        val buffer = mix ?: return
        circle(Canvas(buffer), t)
        val radius = reach * t
        val wave = w * .15f                       // width of the wave band
        val height = w * .035f * (1 - t)          // the wave dies down towards the end
        var i = 0
        for (row in 0..MESH_Y) for (col in 0..MESH_X) {
            var x = w * col / MESH_X.toFloat()
            var y = h * row / MESH_Y.toFloat()
            val d = hypot(x - ox, y - oy)
            val off = d - radius
            // border points stay put, so no black gaps appear at the screen edges
            val inside = col in 1 until MESH_X && row in 1 until MESH_Y
            if (inside && d > 1f && abs(off) < wave) {
                val push = sin(off / wave * PI).toFloat() * height
                x += (x - ox) / d * push
                y += (y - oy) / d * push
            }
            verts[i++] = x
            verts[i++] = y
        }
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmapMesh(buffer, MESH_X, MESH_Y, verts, 0, null, 0, null)
    }

    companion object {
        // Changed: pixel dissolve and pixelate removed. The other numbers stay as they were,
        // so an already saved choice still means the same animation.
        const val FADE = 0
        const val CIRCLE = 2
        const val WIPE = 3
        const val ZOOM = 4
        const val RIPPLE = 6
        const val NONE = 7   // added: change without animation
        val IDS = intArrayOf(FADE, CIRCLE, WIPE, ZOOM, RIPPLE, NONE)
        val NAMES = arrayOf("Slow fade", "Circle reveal", "Soft wipe", "Zoom fade", "Ripple", "None")   // same order as IDS

        // Added: the chosen length of one animation in milliseconds (2 seconds unless changed).
        fun duration(c: Context, id: Int): Long = Store.prefs(c).getInt("dur:$id", 2000).toLong()

        /** The saved choice; a removed animation (1 or 5) falls back to slow fade. */
        fun saved(c: Context): Int = Store.prefs(c).getInt("anim", FADE).let { if (it in IDS) it else FADE }
        private const val MESH_X = 30
        private const val MESH_Y = 60
    }
}
