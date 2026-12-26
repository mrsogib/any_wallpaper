package com.mrsogib.anywallpaper;

import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The live wallpaper: draws the current image, handles double tap, timer and the 2 AM refresh. */
public class WallService extends WallpaperService {
    @Override public Engine onCreateEngine() { return new WallEngine(); }

    private class WallEngine extends Engine {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final ExecutorService worker = Executors.newSingleThreadExecutor(); // loading must not freeze the screen
        private GestureDetector taps;
        private Picture picture;
        private String shown, loading;
        private boolean visible, scanning, destroyed;
        private int failures;

        private final Runnable frame = this::draw;
        private final Runnable check = this::update;

        @Override public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            // Raw touches work on more launchers than the launcher's own "tap" message.
            setTouchEventsEnabled(true);
            taps = new GestureDetector(WallService.this, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDoubleTap(MotionEvent e) {
                    if (!isPreview()) { Store.next(WallService.this); update(); }
                    return true;
                }
            });
        }

        @Override public void onTouchEvent(MotionEvent event) { taps.onTouchEvent(event); }

        @Override public void onVisibilityChanged(boolean v) {
            visible = v;
            if (v) { failures = 0; update(); }
            else main.removeCallbacksAndMessages(null);   // no work while hidden, to save battery
        }

        @Override public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            update();
        }

        @Override public void onSurfaceDestroyed(SurfaceHolder holder) {
            visible = false;
            main.removeCallbacksAndMessages(null);
            super.onSurfaceDestroyed(holder);
        }

        @Override public void onDestroy() {
            destroyed = true;
            main.removeCallbacksAndMessages(null);
            worker.shutdown();
            super.onDestroy();
        }

        /** Brings the screen up to date: refresh list, change if due, load, draw, schedule. */
        private void update() {
            if (!visible || destroyed) return;
            main.removeCallbacks(check);
            refreshIfDue();
            long now = System.currentTimeMillis(), wait = nextTwoAm() - now;
            if (Store.current(WallService.this) == null) Store.next(WallService.this);
            else if (Store.timerOn(WallService.this) && !isPreview()) {
                long due = Store.prefs(WallService.this).getLong("lastChange", 0) + Store.minutes(WallService.this) * 60_000L;
                if (now >= due) { Store.next(WallService.this); due = now + Store.minutes(WallService.this) * 60_000L; }
                wait = Math.min(wait, due - now);
            }
            main.postDelayed(check, Math.max(1000, wait));
            load();
            draw();
        }

        // Android may sleep through 2 AM, so compare times: if the last scan is older than the latest 2 AM, scan now.
        private void refreshIfDue() {
            long lastTwoAm = nextTwoAm() - 24 * 3_600_000L;
            if (scanning || Store.prefs(WallService.this).getLong("lastScan", 0) >= lastTwoAm) return;
            scanning = true;
            worker.execute(() -> {
                Store.scan(getApplicationContext());
                main.post(() -> { scanning = false; update(); });
            });
        }

        private long nextTwoAm() {
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, 2); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
            if (c.getTimeInMillis() <= System.currentTimeMillis()) c.add(Calendar.DAY_OF_MONTH, 1);
            return c.getTimeInMillis();
        }

        private void load() {
            String want = Store.current(WallService.this);
            if (want == null || want.equals(shown) || want.equals(loading)) return;
            loading = want;
            int max = (int) (Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels) * 1.5f);
            worker.execute(() -> {
                Picture p = Picture.load(getApplicationContext(), want, max);
                main.post(() -> {
                    loading = null;
                    if (destroyed) return;
                    if (p != null) { picture = p; shown = want; failures = 0; }
                    else if (++failures < 5) Store.next(WallService.this);   // skip an unreadable file
                    else return;
                    update();
                });
            });
        }

        private void draw() {
            main.removeCallbacks(frame);
            if (!visible) return;
            SurfaceHolder holder = getSurfaceHolder();
            Canvas canvas = null;
            try {
                canvas = holder.lockCanvas();
                if (canvas == null) return;
                if (picture == null || Store.current(WallService.this) == null) canvas.drawColor(0xFF000000);
                else picture.draw(canvas, Store.fit(WallService.this, shown), Store.crop(WallService.this, shown), SystemClock.uptimeMillis());
            } finally {
                if (canvas != null) holder.unlockCanvasAndPost(canvas);
            }
            if (picture != null && picture.movie != null) main.postDelayed(frame, 40);   // next GIF frame
        }
    }
}
