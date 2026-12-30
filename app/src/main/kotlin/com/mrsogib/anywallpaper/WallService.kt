package com.mrsogib.anywallpaper

import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import android.view.ViewConfiguration
import java.util.Calendar
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The live wallpaper: draws the current image, handles double tap, timer and the 2 AM refresh. */
class WallService : WallpaperService() {
    override fun onCreateEngine(): Engine = WallEngine()

    // Added: change at screen unlock.
    // What: Android announces each unlock; if the setting is on, take the next image.
    // How/why: registered once for the whole service, so two engines never skip two images.
    private val engines = mutableSetOf<WallEngine>()
    private val unlock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!Store.onUnlock(context)) return
            Store.next(context, restartTimer = false)   // changed: unlocking does not restart the timer
            engines.toList().forEach { it.update() }   // hidden ones ignore this and catch up when shown
        }
    }

    // Added: notes when the display turns on and off, so only screen-on time is counted.
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_ON) Store.screenOn(context) else Store.screenOff(context)
            // added: plan the next check again after the display changes
            engines.toList().forEach { it.update(); it.backgroundCheck() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON)
        filter.addAction(Intent.ACTION_SCREEN_OFF)
        registerReceiver(screen, filter)
        if ((getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive) Store.screenOn(this)
        registerReceiver(unlock, IntentFilter(Intent.ACTION_USER_PRESENT))
    }

    override fun onDestroy() {
        unregisterReceiver(unlock)
        unregisterReceiver(screen)
        Store.saveUsed(this)   // added: keep the counted time
        super.onDestroy()
    }

    private inner class WallEngine : Engine() {
        private val main = Handler(Looper.getMainLooper())
        private val worker = Executors.newSingleThreadExecutor()   // loading must not freeze the screen
        private var lastTapTime = 0L   // changed: remembers the first tap (replaces the touch detector)
        private var lastTapX = 0
        private var lastTapY = 0
        private var lastTapChange = -10_000L   // added: when a double tap last changed the wallpaper
        private var picture: Picture? = null
        private var shown: String? = null
        private var loading: String? = null
        var isShowing = false   // changed: the service reads it to know whether Home is on screen
            private set
        private var scanning = false
        private var destroyed = false
        private var failures = 0
        // Changed: the running animation (was a fixed crossfade) and its start time.
        private var transition: Transition? = null
        private var noAnimation = false   // added: set for a timer change in background mode
        private var visibleSince = 0L   // added: when the wallpaper last came into view
        private var fadeMs = 2000L   // added: length of the running animation
        private var fadeStart = 0L
        private var tapX = -1f   // where the last double tap was; -1 means start from the centre
        private var tapY = -1f

        private val frame: Runnable = Runnable { draw() }
        private val check: Runnable = Runnable { update() }
        private val away: Runnable = Runnable { backgroundCheck() }   // added

        // Changed: listens to the launcher's "tap" message instead of raw touches.
        // Why: raw touches include taps on app icons; the launcher sends this only for empty home screen space.
        // How: two such taps close together in time and place count as a double tap.
        override fun onCommand(action: String, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP && !isPreview) {
                val now = SystemClock.uptimeMillis()
                val slop = ViewConfiguration.get(this@WallService).scaledDoubleTapSlop
                val isSecond = now - lastTapTime <= ViewConfiguration.getDoubleTapTimeout() &&
                    abs(x - lastTapX) <= slop && abs(y - lastTapY) <= slop
                // Added: what - ignore a repeat double tap. How - compare with the last one that worked.
                // Why - a change is allowed only once every 10 seconds; ignored taps do not extend the wait.
                if (isSecond && now - lastTapChange < 10_000L) {
                    lastTapTime = 0L
                } else if (isSecond) {
                    lastTapChange = now
                    lastTapTime = 0L     // a third tap starts over
                    tapX = x.toFloat()   // circle and ripple start here
                    tapY = y.toFloat()
                    Store.next(this@WallService)
                    update()
                } else {
                    lastTapTime = now
                    lastTapX = x
                    lastTapY = y
                }
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        // Added: lets the service know this engine, so an unlock can redraw it.
        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            engines.add(this)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            isShowing = visible
            if (visible) visibleSince = SystemClock.uptimeMillis()   // added: start of this stay on Home
            if (visible) { failures = 0; update() }
            else stopWork()   // no drawing while hidden, to save battery
            countHome()      // added: tells the timer whether Home is on screen
            if (visible) main.removeCallbacks(away) else backgroundCheck()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            endFade()   // changed: snapshots of the old screen size cannot be reused
            update()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            isShowing = false
            stopWork()
            main.removeCallbacks(away)
            countHome()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            destroyed = true
            engines.remove(this)
            main.removeCallbacksAndMessages(null)
            countHome()
            worker.shutdown()
            super.onDestroy()
        }

        // Changed: stops only the drawing and checking, so an image that is still loading is not lost.
        private fun stopWork() {
            main.removeCallbacks(frame)
            main.removeCallbacks(check)
        }

        private fun countHome() {
            Store.home(this@WallService, engines.any { !it.isPreview && it.isShowing })
        }

        // Added: background mode. What - change while you are away. How - wait for the remaining
        // screen-on time, then load the new image so it is ready before you press Home.
        fun backgroundCheck() {
            val c = this@WallService
            main.removeCallbacks(away)
            if (destroyed || isShowing || isPreview || !Store.displayOn) return
            if (!Store.timerOn(c) || Store.dueMode(c) != Store.BACKGROUND) return
            val interval = Store.minutes(c) * 60_000L
            var left = interval - Store.used(c)
            if (left <= 0) {
                Store.next(c)
                if (Store.fifthAutoChange(c)) scanNow()
                left = interval
                load()
            }
            main.postDelayed(away, max(1000L, left))
        }

        /** Brings the screen up to date: refresh list, change if due, load, draw, schedule. */
        fun update() {   // changed: no longer private, the unlock receiver calls it
            if (!isShowing || destroyed) return
            val c = this@WallService
            main.removeCallbacks(check)
            refreshIfDue()
            var wait = nextTwoAm() - System.currentTimeMillis()
            Store.saveUsed(c)
            if (Store.current(c) == null) {
                Store.next(c)
            } else if (Store.timerOn(c) && !isPreview) {
                // Changed: compares screen-on time (was clock time).
                val interval = Store.minutes(c) * 60_000L
                var left = interval - Store.used(c)
                // Added: what - a due timer change waits until you have stayed on Home for 5 seconds.
                // How - check again when the rest of the 5 seconds has passed; leaving Home cancels that check.
                // Why - the wallpaper must not change at the very moment you press Home.
                val settle = 5_000L - (SystemClock.uptimeMillis() - visibleSince)
                if (left <= 0 && settle > 0 && Store.dueMode(c) == Store.DELAY) {   // changed: only in that mode
                    left = settle
                } else if (left <= 0) {
                    noAnimation = Store.dueMode(c) == Store.BACKGROUND   // added
                    Store.next(c)
                    if (Store.fifthAutoChange(c)) scanNow()   // added: only timer changes are counted
                    left = interval
                }
                wait = min(wait, left)
            }
            main.postDelayed(check, max(1000L, wait))
            load()
            draw()
        }

        // Android may sleep through 2 AM, so compare times: if the last scan is older than the latest 2 AM, scan now.
        private fun refreshIfDue() {
            val lastTwoAm = nextTwoAm() - 24 * 3_600_000L
            if (Store.prefs(this@WallService).getLong("lastScan", 0) >= lastTwoAm) return
            scanNow()
        }

        // Changed: moved into its own function, so the 2 AM check and the 5th-change check share it.
        private fun scanNow() {
            if (scanning) return
            scanning = true
            worker.execute {
                Store.scan(applicationContext)
                main.post { scanning = false; update() }
            }
        }

        private fun nextTwoAm(): Long {
            val c = Calendar.getInstance()
            c.set(Calendar.HOUR_OF_DAY, 2)
            c.set(Calendar.MINUTE, 0)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            if (c.timeInMillis <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_MONTH, 1)
            return c.timeInMillis
        }

        private fun load() {
            val want = Store.current(this@WallService) ?: return
            if (want == shown || want == loading) return
            loading = want
            val screen = resources.displayMetrics
            val maxSide = (max(screen.widthPixels, screen.heightPixels) * 1.5f).toInt()
            worker.execute {
                val p = Picture.load(applicationContext, want, maxSide)
                main.post {
                    loading = null
                    if (!destroyed) {
                        if (p != null) {
                            // changed: photograph the old screen before swapping, so it can fade into the new one
                            startFade()
                            picture = p; shown = want; failures = 0; update()
                        } else if (++failures < 5) {
                            Store.next(this@WallService); update()   // skip an unreadable file
                        }
                    }
                }
            }
        }

        // Keeps what is on screen now as the starting point of the chosen animation.
        private fun startFade() {
            val x = tapX
            val y = tapY
            tapX = -1f   // changed: a tap position is used once, so timer changes start from the centre
            tapY = -1f
            val skip = noAnimation   // added: used once
            noAnimation = false
            if (skip) { endFade(); return }
            if (picture == null || !isShowing) return   // first image, or hidden: nothing to animate from
            val size = surfaceHolder.surfaceFrame
            val w = size.width()
            val h = size.height()
            if (w <= 0 || h <= 0) return
            // added: "None" changes at once, so no snapshots are needed
            if (Transition.saved(this@WallService) == Transition.NONE) { endFade(); return }
            try {
                val from = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                render(Canvas(from))   // if an animation is running, this continues from its half-way look
                val to = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val type = Transition.saved(this@WallService)   // changed: skips removed animations
                fadeMs = Transition.duration(this@WallService, type)   // added: each animation has its own length
                transition = Transition(type, from, to, if (x < 0) w / 2f else x, if (y < 0) h / 2f else y)
                fadeStart = 0L         // the clock starts at the first drawn frame
            } catch (e: OutOfMemoryError) {
                endFade()              // low memory: change without the animation
            }
        }

        private fun endFade() {
            transition = null
        }

        // Changed: drawing the current image moved here from draw(), so the fade can use it too.
        private fun paintCurrent(canvas: Canvas) {
            val p = picture
            val item = shown
            if (p == null || item == null || Store.current(this@WallService) == null) canvas.drawColor(Color.BLACK)
            else p.draw(canvas, Store.fit(this@WallService, item), Store.crop(this@WallService, item), SystemClock.uptimeMillis())
        }

        // Changed: draws one frame of the running animation, or just the image.
        private fun render(canvas: Canvas) {
            val running = transition
            if (running == null) {
                paintCurrent(canvas)
                return
            }
            val now = SystemClock.uptimeMillis()
            val first = fadeStart == 0L
            if (first) fadeStart = now
            val t = ((now - fadeStart) / fadeMs.toFloat()).coerceIn(0f, 1f)
            // a still image is painted into the buffer once; a GIF again on every frame, so it keeps moving
            if (first || picture?.movie != null) paintCurrent(Canvas(running.to))
            running.draw(canvas, t)
            if (t >= 1f) endFade()
        }

        private fun draw() {
            main.removeCallbacks(frame)
            if (!isShowing) return
            val holder = surfaceHolder
            var canvas: Canvas? = null
            try {
                canvas = holder.lockCanvas()
                if (canvas == null) return
                render(canvas)   // changed: was a direct draw, now includes the fade
            } finally {
                if (canvas != null) holder.unlockCanvasAndPost(canvas)
            }
            // changed: fast frames while fading, otherwise only GIFs need more frames
            if (transition != null) main.postDelayed(frame, 16)
            else if (picture?.movie != null) main.postDelayed(frame, 40)
        }
    }
}
