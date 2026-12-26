package com.mrsogib.anywallpaper;

import android.app.Activity;
import android.widget.*;

/** Small helpers so the screens can be built in code. */
final class Ui {
    /** A scrolling vertical page. */
    static LinearLayout page(Activity a) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * a.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(a);
        scroll.setFitsSystemWindows(true);   // keeps content clear of the status and navigation bars
        scroll.addView(box);
        a.setContentView(scroll);
        return box;
    }
    static Button button(LinearLayout box, String text, Runnable action) {
        Button b = new Button(box.getContext());
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        box.addView(b);
        return b;
    }
    static TextView text(LinearLayout box, String s) {
        TextView t = new TextView(box.getContext());
        t.setText(s);
        t.setTextSize(16);
        t.setPadding(0, 16, 0, 16);
        box.addView(t);
        return t;
    }
}
