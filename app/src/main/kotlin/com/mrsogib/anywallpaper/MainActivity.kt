@file:Suppress("DEPRECATION", "UseSwitchCompatOrMaterialCode")

package com.mrsogib.anywallpaper

import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.widget.EditText
import android.widget.Switch
import android.widget.Toast
import kotlin.concurrent.thread

/** Main screen: sources, fit mode, timer, apply, lock screen toggle and help. */
class MainActivity : Activity() {
    override fun onResume() {
        super.onResume()
        show()   // rebuilt on every return, so it shows the real current state
    }

    private fun show() {
        val box = Ui.page(this)
        Ui.button(box, "Add photos / graphics") { pick(PHOTOS) }
        Ui.button(box, "Add folder") { pick(FOLDER) }
        Ui.button(box, "Remove a photo or folder source") { removeSource() }
        Ui.button(box, "Images (${Store.list(this, "items").size})") { startActivity(Intent(this, ItemsActivity::class.java)) }
        Ui.button(box, "View for all: ${Store.FIT_NAMES[Store.prefs(this).getInt("fit", Store.FILL)]}") { chooseFit() }

        val timer = Switch(this)
        timer.text = "Change automatically"
        timer.isChecked = Store.timerOn(this)
        timer.setOnCheckedChangeListener { _, on ->
            Store.prefs(this).edit().putBoolean("timerOn", on).putLong("lastChange", System.currentTimeMillis()).apply()
        }
        box.addView(timer)
        // Changed: opens a list of ready-made times.
        Ui.button(box, "Change every ${duration(Store.minutes(this))}") { chooseDuration() }

        // Added: switch for changing at screen unlock (off by default).
        val unlockSwitch = Switch(this)
        unlockSwitch.text = "Change at screen unlock"
        unlockSwitch.isChecked = Store.onUnlock(this)
        unlockSwitch.setOnCheckedChangeListener { _, on -> Store.prefs(this).edit().putBoolean("onUnlock", on).apply() }
        box.addView(unlockSwitch)

        // Added: choice of change animation.
        // Changed: the name is looked up by number, because two animations were removed.
        Ui.button(box, "Change animation: ${Transition.NAMES[Transition.IDS.indexOf(Transition.saved(this))]}") { chooseAnimation() }

        Ui.button(box, "Set as wallpaper") { openChooser() }

        val lock = Switch(this)
        lock.text = "Use on lock screen too"
        if (Build.VERSION.SDK_INT < 24) {
            lock.isEnabled = false
            Ui.text(box, "Android 6 has only one wallpaper, so the lock screen cannot be separate.")
        } else {
            // An id below 0 for the lock screen means it has no image of its own and shows the home wallpaper.
            lock.isChecked = isActive(this) && WallpaperManager.getInstance(this).getWallpaperId(WallpaperManager.FLAG_LOCK) < 0
            lock.setOnClickListener { if (lock.isChecked) lockOn() else lockOff() }
        }
        box.addView(lock)

        Ui.button(box, "Permissions & help") { startActivity(Intent(this, HelpActivity::class.java)) }
    }

    private fun openChooser() {
        val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, WallService::class.java))
        // Changed: was catching only "screen not found". What: any failure now falls back to the list,
        // then to a message. Why: the app crashed once here; some phones refuse the direct screen.
        try {
            startActivity(i)
        } catch (e: Exception) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
            } catch (e2: Exception) {
                Toast.makeText(this, "Set it from your phone's wallpaper settings", Toast.LENGTH_LONG).show()
            }
        }
    }

    // Only the system screen may put a live wallpaper on the lock screen, so send the user there.
    private fun lockOn() {
        AlertDialog.Builder(this)
            .setMessage("On the next screen tap \"Set wallpaper\", then choose \"Home screen and lock screen\".")
            .setPositiveButton("Continue") { _, _ -> openChooser() }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { show() }
            .show()
    }

    // Separating the lock screen again means giving it an image of its own.
    private fun lockOff() {
        AlertDialog.Builder(this)
            .setMessage("Pick an image for the lock screen. It stays there while home keeps changing.")
            .setPositiveButton("Pick") { _, _ -> pick(LOCK_IMAGE) }
            .setNegativeButton("Cancel", null)
            .setOnDismissListener { show() }
            .show()
    }

    // The system file picker: no storage permission is needed.
    private fun pick(request: Int) {
        val i = if (request == FOLDER) {
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        }
        if (request == PHOTOS) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        if (request == LOCK_IMAGE) i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/jpeg", "image/png", "image/webp"))
        startActivityForResult(i, request)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK || data == null) return
        val clip = data.clipData
        val single = data.data
        if (requestCode == LOCK_IMAGE) {
            if (single != null) setLockImage(single)
            return
        }
        if (requestCode == FOLDER) {
            if (single != null) keep("D|", single)
        } else if (clip != null) {
            for (n in 0 until clip.itemCount) keep("F|", clip.getItemAt(n).uri)
        } else if (single != null) {
            keep("F|", single)
        }
        rescan()
    }

    // "Persistable" access survives a phone restart; without it the images would be lost.
    private fun keep(type: String, uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            Store.addSource(this, type + uri)
        } catch (e: SecurityException) {
            Toast.makeText(this, "Could not keep access to that item", Toast.LENGTH_LONG).show()
        }
    }

    private fun rescan() {
        val app = applicationContext
        thread {
            Store.scan(app)
            runOnUiThread { if (!isFinishing) show() }
        }
    }

    private fun setLockImage(uri: Uri) {
        if (Build.VERSION.SDK_INT < 24) return
        val app = applicationContext
        thread {
            val message = try {
                contentResolver.openInputStream(uri)!!.use {
                    WallpaperManager.getInstance(app).setStream(it, null, true, WallpaperManager.FLAG_LOCK)
                }
                "Lock screen image set"
            } catch (e: Exception) {
                "Could not set the lock screen image"
            }
            runOnUiThread {
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                if (!isFinishing) show()
            }
        }
    }

    private fun removeSource() {
        val sources = Store.list(this, "sources")
        val labels = Array(sources.size) { n ->
            val s = sources[n]
            val uri = s.substring(2)
            val file = Store.prefs(this).getString("name:$uri", null)
            (if (s.startsWith("D|")) "Folder: " else "File: ") + (file ?: Uri.parse(uri).lastPathSegment)
        }
        // Changed: tick boxes, so several sources can be removed together.
        val ticked = BooleanArray(labels.size)   // remembers which rows are ticked
        AlertDialog.Builder(this).setTitle(if (labels.isEmpty()) "No sources yet" else "Select to remove")
            .setMultiChoiceItems(labels, ticked) { _, which, on -> ticked[which] = on }
            .setPositiveButton("Remove") { _, _ ->
                val chosen = sources.filterIndexed { n, _ -> ticked[n] }
                if (chosen.isNotEmpty()) {
                    Store.removeSources(this, chosen)
                    rescan()   // one rescan for the whole batch
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseFit() {
        AlertDialog.Builder(this).setTitle("View for all images")
            .setItems(Store.FIT_NAMES) { _, which -> Store.prefs(this).edit().putInt("fit", which).apply(); show() }
            .show()
    }

    // Added: saves the picked animation; the wallpaper reads it at the next change.
    private fun chooseAnimation() {
        AlertDialog.Builder(this).setTitle("Change animation")
            .setItems(Transition.NAMES) { _, which -> Store.prefs(this).edit().putInt("anim", Transition.IDS[which]).apply(); show() }   // changed: saves the number, not the row
            .show()
    }

    // Added: shows 90 as "90 minutes" and 180 as "3 hours".
    private fun duration(m: Int) = when {
        m == 60 -> "1 hour"
        m % 60 == 0 -> "${m / 60} hours"
        else -> "$m minutes"
    }

    // Added: ready-made times; "Custom" keeps the old type-your-own box.
    private fun chooseDuration() {
        val times = intArrayOf(5, 10, 15, 30, 60, 180, 360, 720, 1440)
        val labels = Array(times.size + 1) { if (it < times.size) duration(times[it]) else "Custom..." }
        AlertDialog.Builder(this).setTitle("Change every")
            .setItems(labels) { _, which ->
                if (which == times.size) chooseMinutes()
                else {
                    Store.prefs(this).edit().putInt("minutes", times[which]).apply()
                    show()
                }
            }.show()
    }

    private fun chooseMinutes() {
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_NUMBER
        input.setText(Store.minutes(this).toString())
        AlertDialog.Builder(this).setTitle("Minutes (5 to 1440 = 24 hours)").setView(input)
            .setPositiveButton("OK") { _, _ ->
                val m = input.text.toString().toIntOrNull()   // empty or far too big: keep the old value
                if (m != null) {
                    Store.prefs(this).edit().putInt("minutes", m.coerceIn(5, 1440)).apply()
                    show()
                }
            }.show()
    }

    companion object {
        private const val PHOTOS = 1
        private const val FOLDER = 2
        private const val LOCK_IMAGE = 3

        /** True when this app's live wallpaper is the one in use. */
        fun isActive(c: Context): Boolean {
            val info: WallpaperInfo? = WallpaperManager.getInstance(c).wallpaperInfo
            return info?.packageName == c.packageName
        }
    }
}
