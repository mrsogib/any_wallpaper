package com.mrsogib.anywallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import org.json.JSONArray;
import java.util.*;

/** All saved settings and the image list. The app screens and the wallpaper both use it. */
final class Store {
    static final int FILL = 0, FIT = 1, CROP = 2, STRETCH = 3;
    static final String[] FIT_NAMES = {"Fill", "Fit", "Crop", "Stretch"};

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("store", Context.MODE_PRIVATE); }

    // Lists are saved as JSON text, because preferences cannot keep an ordered list.
    static List<String> list(Context c, String key) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (org.json.JSONException ignored) { }   // damaged data is treated as an empty list
        return out;
    }
    static void save(Context c, String key, List<String> v) {
        prefs(c).edit().putString(key, new JSONArray(v).toString()).apply();
    }

    // A source is "F|uri" (a single picked file) or "D|uri" (a picked folder).
    static synchronized void addSource(Context c, String source) {
        List<String> s = list(c, "sources");
        if (!s.contains(source)) { s.add(source); save(c, "sources", s); }
    }
    static synchronized void removeSource(Context c, String source) {
        List<String> s = list(c, "sources");
        s.remove(source);
        save(c, "sources", s);
    }

    /** Rebuilds the image list from the sources. Folders: only files directly inside, no subfolders. Slow: call off the main thread. */
    static void scan(Context c) {
        LinkedHashSet<String> found = new LinkedHashSet<>();
        String[] cols = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE};
        SharedPreferences.Editor names = prefs(c).edit();
        for (String source : list(c, "sources")) {
            boolean dir = source.startsWith("D|");
            Uri uri = Uri.parse(source.substring(2));
            try {
                Uri query = dir ? DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) : uri;
                try (Cursor cur = c.getContentResolver().query(query, cols, null, null, null)) {
                    while (cur != null && cur.moveToNext()) {
                        String name = cur.getString(1), mime = cur.getString(2);
                        if (Document.MIME_TYPE_DIR.equals(mime) || !supported(name, mime)) continue;
                        String item = dir ? DocumentsContract.buildDocumentUriUsingTree(uri, cur.getString(0)).toString() : uri.toString();
                        found.add(item);
                        names.putString("name:" + item, name);
                    }
                }
            } catch (Exception ignored) { }   // deleted file or revoked access: leave it out
        }
        names.apply();

        // Lock only for this short save, so a double tap never waits for slow folder reading.
        synchronized (Store.class) {
            // Keep the shuffle round going: drop removed images, put new ones at random places in what is left.
            List<String> old = list(c, "items"), queue = list(c, "queue");
            queue.retainAll(found);
            Random r = new Random();
            for (String item : found) if (!old.contains(item)) queue.add(r.nextInt(queue.size() + 1), item);
            save(c, "items", new ArrayList<>(found));
            save(c, "queue", queue);
            prefs(c).edit().putLong("lastScan", System.currentTimeMillis()).apply();
            if (!found.contains(current(c))) prefs(c).edit().remove("current").apply();
        }
    }

    static boolean supported(String name, String mime) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        return (mime != null && mime.startsWith("image/")) || n.matches(".*\\.(jpe?g|png|webp|bmp|gif|svg|heic|heif)");
    }

    static String current(Context c) { return prefs(c).getString("current", null); }

    /** Takes the next image. Nothing repeats until every image has been shown once. */
    static synchronized void next(Context c) {
        List<String> queue = list(c, "queue");
        if (queue.isEmpty()) {                       // round finished: shuffle everything again
            queue = list(c, "items");
            Collections.shuffle(queue);
            // do not start the new round with the image already on screen
            if (queue.size() > 1 && queue.get(0).equals(current(c))) Collections.swap(queue, 0, queue.size() - 1);
        }
        if (queue.isEmpty()) return;
        String item = queue.remove(0);
        save(c, "queue", queue);
        // saving the time here restarts the timer, for both double tap and automatic changes
        prefs(c).edit().putString("current", item).putLong("lastChange", System.currentTimeMillis()).apply();
    }

    static boolean timerOn(Context c) { return prefs(c).getBoolean("timerOn", true); }
    static int minutes(Context c) { return prefs(c).getInt("minutes", 30); }

    /** The image's own fit mode if it has one, otherwise the mode for all. */
    static int fit(Context c, String item) {
        return prefs(c).getInt("fit:" + item, prefs(c).getInt("fit", FILL));
    }
    /** Saved crop: centre x, centre y (0..1 of the image) and zoom (1 or more). */
    static float[] crop(Context c, String item) {
        SharedPreferences p = prefs(c);
        return new float[]{p.getFloat("cx:" + item, .5f), p.getFloat("cy:" + item, .5f), p.getFloat("zoom:" + item, 1f)};
    }
}
