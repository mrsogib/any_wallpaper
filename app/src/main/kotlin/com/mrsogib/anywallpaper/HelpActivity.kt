package com.mrsogib.anywallpaper

import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

/** Permissions and settings checklist, always reachable for troubleshooting. */
class HelpActivity : Activity() {
    override fun onResume() {
        super.onResume()
        val box = Ui.page(this)
        Ui.text(box, "STATUS\nWallpaper on: ${if (MainActivity.isActive(this)) "Yes" else "NO"}\nImages found: ${Store.list(this, "items").size}")

        Ui.text(box, "1. Wallpaper must be on\nIf status says NO: open the screen below and tap \"Set wallpaper\".\nBefore the first time, set a separate lock screen image in your phone's wallpaper settings.")
        Ui.button(box, "Open live wallpaper list") { open(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }

        Ui.text(box, "2. Access to photos and folders\nNo storage permission is needed. You give access by picking. If images are missing, remove that source on the main screen and add it again.")

        Ui.text(box, "3. Battery\nIf changes stop after a while:\nSettings > Apps > Any Wallpaper > Battery > Unrestricted (names differ between phones).")
        Ui.button(box, "Open this app's settings") { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        Ui.button(box, "Open battery optimisation list") { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }

        // Changed: explains the launcher requirement, because icon taps are now ignored.
        Ui.text(box, "4. Double tap\nDouble tap an empty spot on the home screen (icons are ignored). Some home screen apps (launchers) do not report taps; with those, double tap cannot work. If nothing happens or the screen turns off, look in your phone or launcher settings for a \"double tap to sleep\" (or similar) gesture and turn it off.")
        Ui.button(box, "Open phone settings") { open(Intent(Settings.ACTION_SETTINGS)) }

        Ui.text(box, "5. Permissions list\nThe only permission is \"set wallpaper\". Android grants it at install, so there is nothing to switch on.")
    }

    private fun open(i: Intent) {
        try {
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Not available on this phone", Toast.LENGTH_LONG).show()
        }
    }
}
