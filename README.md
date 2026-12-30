# Any Wallpaper

Live wallpaper for Android 6 and newer, written in Kotlin.

## Features
- Pick photos/graphics and folders (no subfolders). JPG, PNG, WebP, BMP, GIF (animated), SVG, HEIC (Android 9+).
- View: Fill, Fit, Crop, Stretch. One setting for all, with per-image override.
- Random order; no repeat until every image has been shown.
- Change animation, picked on the main screen: Slow fade, Circle reveal, Soft wipe, Zoom fade, Ripple, None. Each has its own duration (0.5 to 5 s, default 2 s). Circle and ripple start where you double tap.
- Several photo/folder sources can be ticked and removed at once.
- Double tap on an empty spot of the home screen changes the image and restarts the timer. App icons are ignored. Another double tap within 10 seconds is ignored. Needs a launcher that reports wallpaper taps.
- Timer: ready-made times from 5 minutes to 24 hours, or a custom number of minutes; on/off. Counts only while the display is on; it pauses when off and resumes (unlocking does not restart it).
- "When time is up" has three choices: change after 5 seconds on Home (default); change in the background with no animation; or count only time spent on Home.
- Folders are read again after every 5th timer change, and with the "Refresh folders" button.
- "Change at screen unlock" switch, off by default.
- List refreshes daily at 2 AM (or the next time the home screen is seen, if the phone was asleep or the wallpaper was hidden).
- "Use on lock screen too" toggle (Android 7+). Turning it off asks for a still image (JPG/PNG/WebP) for the lock screen.
- "Permissions & help" page.

## Protected requirement: Android versions
- Must work from Android 6.0 (API 23) to the newest. Keep `minSdk = 23`; do not raise it.
- Never call an Android function or constant newer than API 23 without an `if (Build.VERSION.SDK_INT >= n)` guard. Fix findings with a guard, never with a suppress annotation.
- The `any_wallpaper-lint-report` artifact lists unguarded calls. The check never stops the APK build.

## Build
Push to GitHub, open **Actions > Build APK**, download `any_wallpaper-apk`, unzip and install.

## Files (app/src/main/kotlin/com/mrsogib/anywallpaper)
| File | Job |
|---|---|
| WallService | live wallpaper, double tap, timer, 2 AM refresh |
| Store | settings, folder scan, shuffle |
| Picture | loading and drawing images |
| Transition | change animations |
| MainActivity | main screen, lock toggle |
| ItemsActivity / CropActivity | per-image view |
| HelpActivity | help page |

## Limits
- Android limits how many picked files an app can keep (128 up to Android 10, 512 after). Use folders for large sets.
- `app/debug.p12` is a test signing key. Do not use it to publish the app.
