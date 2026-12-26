package com.mrsogib.anywallpaper;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.widget.*;
import java.io.InputStream;
import java.util.List;

/** Main screen: sources, fit mode, timer, apply, lock screen toggle and help. */
public class MainActivity extends Activity {
    private static final int PHOTOS = 1, FOLDER = 2, LOCK_IMAGE = 3;

    @Override protected void onResume() {
        super.onResume();
        show();   // rebuilt on every return, so it shows the real current state
    }

    private void show() {
        LinearLayout box = Ui.page(this);
        Ui.button(box, "Add photos / graphics", () -> pick(PHOTOS));
        Ui.button(box, "Add folder", () -> pick(FOLDER));
        Ui.button(box, "Remove a photo or folder source", this::removeSource);
        Ui.button(box, "Images (" + Store.list(this, "items").size() + ")", () -> startActivity(new Intent(this, ItemsActivity.class)));
        Ui.button(box, "View for all: " + Store.FIT_NAMES[Store.prefs(this).getInt("fit", Store.FILL)], this::chooseFit);

        Switch timer = new Switch(this);
        timer.setText("Change automatically");
        timer.setChecked(Store.timerOn(this));
        timer.setOnCheckedChangeListener((v, on) -> {
            Store.prefs(this).edit().putBoolean("timerOn", on).putLong("lastChange", System.currentTimeMillis()).apply();
        });
        box.addView(timer);
        Ui.button(box, "Change every " + Store.minutes(this) + " minutes", this::chooseMinutes);

        Ui.button(box, "Set as wallpaper", this::openChooser);

        Switch lock = new Switch(this);
        lock.setText("Use on lock screen too");
        if (Build.VERSION.SDK_INT < 24) {
            lock.setEnabled(false);
            Ui.text(box, "Android 6 has only one wallpaper, so the lock screen cannot be separate.");
        } else {
            lock.setChecked(onLockScreen());
            lock.setOnClickListener(v -> { if (lock.isChecked()) lockOn(); else lockOff(); });
        }
        box.addView(lock);

        Ui.button(box, "Permissions & help", () -> startActivity(new Intent(this, HelpActivity.class)));
    }

    static boolean isActive(Context c) {
        WallpaperInfo info = WallpaperManager.getInstance(c).getWallpaperInfo();
        return info != null && info.getPackageName().equals(c.getPackageName());
    }

    // An id below 0 for the lock screen means it has no image of its own and shows the home wallpaper.
    private boolean onLockScreen() {
        return isActive(this) && WallpaperManager.getInstance(this).getWallpaperId(WallpaperManager.FLAG_LOCK) < 0;
    }

    private void openChooser() {
        Intent i = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, new ComponentName(this, WallService.class));
        try { startActivity(i); }
        catch (android.content.ActivityNotFoundException e) {   // some phones only have the general list
            startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER));
        }
    }

    // Only the system screen may put a live wallpaper on the lock screen, so send the user there.
    private void lockOn() {
        new AlertDialog.Builder(this)
                .setMessage("On the next screen tap \"Set wallpaper\", then choose \"Home screen and lock screen\".")
                .setPositiveButton("Continue", (d, w) -> openChooser())
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> show())
                .show();
    }

    // Separating the lock screen again means giving it an image of its own.
    private void lockOff() {
        new AlertDialog.Builder(this)
                .setMessage("Pick an image for the lock screen. It stays there while home keeps changing.")
                .setPositiveButton("Pick", (d, w) -> pick(LOCK_IMAGE))
                .setNegativeButton("Cancel", null)
                .setOnDismissListener(d -> show())
                .show();
    }

    // The system file picker: no storage permission is needed.
    private void pick(int request) {
        Intent i;
        if (request == FOLDER) i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        else {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
            if (request == PHOTOS) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            else i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/jpeg", "image/png", "image/webp"});
        }
        startActivityForResult(i, request);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        if (request == LOCK_IMAGE) { setLockImage(data.getData()); return; }
        if (request == FOLDER) keep("D|", data.getData());
        else if (data.getClipData() != null)
            for (int i = 0; i < data.getClipData().getItemCount(); i++) keep("F|", data.getClipData().getItemAt(i).getUri());
        else keep("F|", data.getData());
        rescan();
    }

    // "Persistable" access survives a phone restart; without it the images would be lost.
    private void keep(String type, Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Store.addSource(this, type + uri);
        } catch (SecurityException e) {
            Toast.makeText(this, "Could not keep access to that item", Toast.LENGTH_LONG).show();
        }
    }

    private void rescan() {
        Context app = getApplicationContext();
        new Thread(() -> {
            Store.scan(app);
            runOnUiThread(() -> { if (!isFinishing()) show(); });
        }).start();
    }

    private void setLockImage(Uri uri) {
        Context app = getApplicationContext();
        new Thread(() -> {
            String message = "Lock screen image set";
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                WallpaperManager.getInstance(app).setStream(in, null, true, WallpaperManager.FLAG_LOCK);
            } catch (Exception e) { message = "Could not set the lock screen image"; }
            String m = message;
            runOnUiThread(() -> { Toast.makeText(app, m, Toast.LENGTH_LONG).show(); if (!isFinishing()) show(); });
        }).start();
    }

    private void removeSource() {
        List<String> sources = Store.list(this, "sources");
        String[] labels = new String[sources.size()];
        for (int i = 0; i < labels.length; i++) {
            String s = sources.get(i), uri = s.substring(2);
            String file = Store.prefs(this).getString("name:" + uri, null);
            labels[i] = (s.startsWith("D|") ? "Folder: " : "File: ") + (file != null ? file : Uri.decode(Uri.parse(uri).getLastPathSegment()));
        }
        new AlertDialog.Builder(this).setTitle(labels.length == 0 ? "No sources yet" : "Tap to remove")
                .setItems(labels, (d, which) -> { Store.removeSource(this, sources.get(which)); rescan(); })
                .show();
    }

    private void chooseFit() {
        new AlertDialog.Builder(this).setTitle("View for all images")
                .setItems(Store.FIT_NAMES, (d, which) -> { Store.prefs(this).edit().putInt("fit", which).apply(); show(); })
                .show();
    }

    private void chooseMinutes() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(Store.minutes(this)));
        new AlertDialog.Builder(this).setTitle("Minutes (5 to 1440 = 24 hours)").setView(input)
                .setPositiveButton("OK", (d, w) -> {
                    int m;
                    try { m = Integer.parseInt(input.getText().toString()); }
                    catch (NumberFormatException e) { return; }   // empty or far too big: keep the old value
                    Store.prefs(this).edit().putInt("minutes", Math.max(5, Math.min(1440, m))).apply();
                    show();
                }).show();
    }
}
