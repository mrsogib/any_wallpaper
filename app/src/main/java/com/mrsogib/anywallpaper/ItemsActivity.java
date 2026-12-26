package com.mrsogib.anywallpaper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** All images with thumbnails; tap one to give it its own view mode. */
public class ItemsActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final LruCache<String, Picture> thumbs = new LruCache<>(60);
    private List<String> items;
    private BaseAdapter adapter;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        items = Store.list(this, "items");
        adapter = new BaseAdapter() {
            public int getCount() { return items.size(); }
            public Object getItem(int i) { return items.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) { return row(items.get(i), old); }
        };
        ListView list = new ListView(this);
        list.setFitsSystemWindows(true);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, i, id) -> choose(items.get(i)));
        setContentView(list);
    }

    @Override protected void onResume() { super.onResume(); adapter.notifyDataSetChanged(); }
    @Override protected void onDestroy() { worker.shutdownNow(); super.onDestroy(); }

    private View row(String item, View old) {
        LinearLayout row = (LinearLayout) old;
        if (row == null) {
            row = new LinearLayout(this);
            row.setPadding(16, 16, 16, 16);
            row.addView(new ImageView(this), new LinearLayout.LayoutParams(160, 160));
            TextView t = new TextView(this);
            t.setPadding(24, 0, 0, 0);
            row.addView(t);
        }
        ImageView image = (ImageView) row.getChildAt(0);
        int own = Store.prefs(this).getInt("fit:" + item, -1);
        ((TextView) row.getChildAt(1)).setText(Store.prefs(this).getString("name:" + item, "image")
                + "\n" + (own < 0 ? "Same as all" : Store.FIT_NAMES[own]));
        image.setTag(item);   // rows are reused, so remember which image this one is waiting for
        Picture p = thumbs.get(item);
        image.setImageBitmap(p == null ? null : p.bitmap);
        if (p == null) worker.execute(() -> {
            if (!item.equals(image.getTag())) return;   // row already scrolled away
            Picture loaded = Picture.load(getApplicationContext(), item, 240);
            if (loaded == null) return;
            if (loaded.bitmap == null) {                // GIF: draw its first frame as the thumbnail
                loaded.bitmap = android.graphics.Bitmap.createBitmap(160, 160, android.graphics.Bitmap.Config.ARGB_8888);
                loaded.draw(new android.graphics.Canvas(loaded.bitmap), Store.FIT, null, 0);
            }
            runOnUiThread(() -> { thumbs.put(item, loaded); if (item.equals(image.getTag())) image.setImageBitmap(loaded.bitmap); });
        });
        return row;
    }

    private void choose(String item) {
        String[] options = {"Same as all", "Fill", "Fit", "Crop (drag and zoom)", "Stretch"};
        new AlertDialog.Builder(this).setTitle("View for this image").setItems(options, (d, which) -> {
            SharedPreferences.Editor e = Store.prefs(this).edit();
            if (which == 0) e.remove("fit:" + item); else e.putInt("fit:" + item, which - 1);
            e.apply();
            adapter.notifyDataSetChanged();
            if (which - 1 == Store.CROP) startActivity(new Intent(this, CropActivity.class).putExtra("item", item));
        }).show();
    }
}
