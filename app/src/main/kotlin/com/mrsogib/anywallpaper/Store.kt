package com.mrsogib.anywallpaper

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import org.json.JSONArray
import org.json.JSONException
import java.util.Collections
import java.util.Locale
import kotlin.random.Random

/** All saved settings and the image list. The app screens and the wallpaper both use it. */
object Store {
    const val FILL = 0
    const val FIT = 1
    const val CROP = 2
    const val STRETCH = 3
    val FIT_NAMES = arrayOf("Fill", "Fit", "Crop", "Stretch")

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("store", Context.MODE_PRIVATE)

    // Lists are saved as JSON text, because preferences cannot keep an ordered list.
    fun list(c: Context, key: String): MutableList<String> = try {
        val a = JSONArray(prefs(c).getString(key, "[]"))
        MutableList(a.length()) { a.getString(it) }
    } catch (e: JSONException) {
        mutableListOf()   // damaged data is treated as an empty list
    }

    private fun save(c: Context, key: String, v: Collection<String>) {
        prefs(c).edit().putString(key, JSONArray(v).toString()).apply()
    }

    // A source is "F|uri" (a single picked file) or "D|uri" (a picked folder).
    @Synchronized
    fun addSource(c: Context, source: String) {
        val s = list(c, "sources")
        if (source !in s) save(c, "sources", s + source)
    }

    // Changed: removes all ticked sources in one save (was one at a time).
    @Synchronized
    fun removeSources(c: Context, sources: List<String>) = save(c, "sources", list(c, "sources") - sources.toSet())

    /** Rebuilds the image list. Folders: only files directly inside. Slow: call off the main thread. */
    fun scan(c: Context) {
        val found = LinkedHashSet<String>()
        val cols = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        val names = prefs(c).edit()
        for (source in list(c, "sources")) {
            val dir = source.startsWith("D|")
            val uri = Uri.parse(source.substring(2))
            try {
                val query = if (dir) DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) else uri
                c.contentResolver.query(query, cols, null, null, null)?.use { cur ->
                    while (cur.moveToNext()) {
                        val name: String? = cur.getString(1)
                        val mime: String? = cur.getString(2)
                        if (mime == Document.MIME_TYPE_DIR || !supported(name, mime)) continue
                        val item = if (dir) DocumentsContract.buildDocumentUriUsingTree(uri, cur.getString(0)).toString() else uri.toString()
                        found.add(item)
                        names.putString("name:$item", name)
                    }
                }
            } catch (e: Exception) {
                // deleted file or revoked access: leave it out
            }
        }
        names.apply()

        // Lock only for this short save, so a double tap never waits for slow folder reading.
        synchronized(this) {
            // Keep the shuffle round going: drop removed images, put new ones at random places in what is left.
            val old = list(c, "items").toHashSet()
            val queue = list(c, "queue")
            queue.retainAll(found)
            for (item in found) if (item !in old) queue.add(Random.nextInt(queue.size + 1), item)
            save(c, "items", found)
            save(c, "queue", queue)
            prefs(c).edit().putLong("lastScan", System.currentTimeMillis()).apply()
            if (current(c) !in found) prefs(c).edit().remove("current").apply()
        }
    }

    private fun supported(name: String?, mime: String?): Boolean =
        mime?.startsWith("image/") == true ||
            (name ?: "").lowercase(Locale.ROOT).matches(Regex(".*\\.(jpe?g|png|webp|bmp|gif|svg|heic|heif)"))

    fun current(c: Context): String? = prefs(c).getString("current", null)

    /** Takes the next image. Nothing repeats until every image has been shown once. */
    @Synchronized
    fun next(c: Context, restartTimer: Boolean = true) {   // changed: unlock changes keep the timer running
        var queue = list(c, "queue")
        if (queue.isEmpty()) {                       // round finished: shuffle everything again
            queue = list(c, "items")
            queue.shuffle()
            // do not start the new round with the image already on screen
            if (queue.size > 1 && queue[0] == current(c)) Collections.swap(queue, 0, queue.size - 1)
        }
        if (queue.isEmpty()) return
        val item = queue.removeAt(0)
        save(c, "queue", queue)
        // saving the time here restarts the timer, for both double tap and automatic changes
        prefs(c).edit().putString("current", item).apply()
        if (restartTimer) resetTimer(c)
    }

    // Added: screen-on timer.
    // What: only time with the display on counts. How: add up the on periods and save the total.
    // Why: the timer pauses when the display is off and continues afterwards, without using battery.
    private var onSince = -1L   // start of the current counting period; -1 while not counting
    var displayOn = false       // changed: remembered, because counting now also depends on the chosen mode
        private set
    private var homeShown = false

    // Added: what to do when the time is up (the three choices on the main screen).
    const val DELAY = 0       // change after 5 seconds on Home
    const val BACKGROUND = 1  // change while you are away, without animation
    const val HOME_TIME = 2   // count only time spent on Home
    val DUE_NAMES = arrayOf("Change after 5 seconds on Home", "Change in the background (no animation)", "Count only time on Home")
    fun dueMode(c: Context) = prefs(c).getInt("dueMode", DELAY)

    fun screenOn(c: Context) {
        displayOn = true
        recount(c)
    }

    fun screenOff(c: Context) {
        displayOn = false
        recount(c)
    }

    fun home(c: Context, shown: Boolean) {
        homeShown = shown
        recount(c)
    }

    /** Changed: saves what was counted, then starts or stops counting to match the current state. */
    fun recount(c: Context) {
        saveUsed(c)
        val counting = displayOn && (dueMode(c) != HOME_TIME || homeShown)
        onSince = if (counting) SystemClock.elapsedRealtime() else -1L
    }

    /** Adds the running period to the saved total. */
    fun saveUsed(c: Context) {
        if (onSince < 0) return
        val now = SystemClock.elapsedRealtime()
        prefs(c).edit().putLong("used", prefs(c).getLong("used", 0) + now - onSince).apply()
        onSince = now
    }

    /** Screen-on milliseconds since the timer last restarted. */
    fun used(c: Context): Long {
        saveUsed(c)
        return prefs(c).getLong("used", 0)
    }

    fun resetTimer(c: Context) {
        prefs(c).edit().putLong("used", 0).apply()
        if (onSince >= 0) onSince = SystemClock.elapsedRealtime()
    }

    // Added: counts timer changes; true on every 5th one, when the folders should be read again.
    fun fifthAutoChange(c: Context): Boolean {
        val n = prefs(c).getInt("autoCount", 0) + 1
        prefs(c).edit().putInt("autoCount", n % 5).apply()
        return n >= 5
    }

    fun timerOn(c: Context) = prefs(c).getBoolean("timerOn", true)
    // Added: "change at screen unlock" setting, off unless the user turns it on.
    fun onUnlock(c: Context) = prefs(c).getBoolean("onUnlock", false)
    fun minutes(c: Context) = prefs(c).getInt("minutes", 30)

    /** The image's own fit mode if it has one, otherwise the mode for all. */
    fun fit(c: Context, item: String) = prefs(c).getInt("fit:$item", prefs(c).getInt("fit", FILL))

    /** Saved crop: centre x, centre y (0..1 of the image) and zoom (1 or more). */
    fun crop(c: Context, item: String): FloatArray {
        val p = prefs(c)
        return floatArrayOf(p.getFloat("cx:$item", .5f), p.getFloat("cy:$item", .5f), p.getFloat("zoom:$item", 1f))
    }
}
