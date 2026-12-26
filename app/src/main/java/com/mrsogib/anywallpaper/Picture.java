package com.mrsogib.anywallpaper;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import androidx.exifinterface.media.ExifInterface;
import com.caverock.androidsvg.SVG;
import java.io.*;

/** One loaded image (still or GIF), and how to draw it in each fit mode. */
@SuppressWarnings("deprecation")   // Movie is old, but plays GIFs on every version from Android 6
final class Picture {
    Bitmap bitmap;   // still images and SVG
    Movie movie;     // animated GIF
    int w, h;

    /** Loads an image; returns null if it cannot be read. maxSide limits memory use. */
    static Picture load(Context c, String item, int maxSide) {
        try {
            Uri uri = Uri.parse(item);
            String mime = String.valueOf(c.getContentResolver().getType(uri));
            String name = Store.prefs(c).getString("name:" + item, "").toLowerCase(java.util.Locale.ROOT);
            Picture p = new Picture();
            if (mime.equals("image/gif") || name.endsWith(".gif")) {
                byte[] data = read(c, uri);
                Movie m = Movie.decodeByteArray(data, 0, data.length);
                if (m != null && m.duration() > 0 && m.width() > 0) {
                    p.movie = m; p.w = m.width(); p.h = m.height();
                    return p;
                }                                   // a one-frame GIF is loaded as a normal image below
            }
            if (mime.startsWith("image/svg") || name.endsWith(".svg")) p.bitmap = svg(c, uri, maxSide);
            else p.bitmap = bitmap(c, uri, maxSide, mime);
            if (p.bitmap == null) return null;
            p.w = p.bitmap.getWidth(); p.h = p.bitmap.getHeight();
            return p;
        } catch (Exception | OutOfMemoryError e) {   // one bad file must not crash the wallpaper
            return null;
        }
    }

    private static byte[] read(Context c, Uri uri) throws IOException {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > 40_000_000) throw new IOException("GIF too large");
            }
            return out.toByteArray();
        }
    }

    private static Bitmap bitmap(Context c, Uri uri, int maxSide, String mime) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;                 // first pass reads only the size
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
        o.inSampleSize = 1;
        while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > maxSide) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        Bitmap b;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) { b = BitmapFactory.decodeStream(in, null, o); }
        // Camera JPEGs store rotation separately; apply it (HEIC is already rotated by Android).
        if (b == null || !mime.equals("image/jpeg")) return b;
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            ExifInterface exif = new ExifInterface(in);
            Matrix m = new Matrix();
            m.postRotate(exif.getRotationDegrees());
            if (exif.isFlipped()) m.preScale(-1, 1);
            return m.isIdentity() ? b : Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        }
    }

    private static Bitmap svg(Context c, Uri uri, int maxSide) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            SVG svg = SVG.getFromInputStream(in);
            RectF box = svg.getDocumentViewBox();
            float w = box != null ? box.width() : svg.getDocumentWidth();
            float h = box != null ? box.height() : svg.getDocumentHeight();
            if (w <= 0 || h <= 0) w = h = 1000;
            if (box == null) svg.setDocumentViewBox(0, 0, w, h);   // lets the drawing scale up sharply
            float s = maxSide / Math.max(w, h);
            Bitmap b = Bitmap.createBitmap(Math.max(1, (int) (w * s)), Math.max(1, (int) (h * s)), Bitmap.Config.ARGB_8888);
            svg.setDocumentWidth("100%");
            svg.setDocumentHeight("100%");
            svg.renderToCanvas(new Canvas(b));
            return b;
        }
    }

    /** Where the image goes on a screen of vw x vh. */
    RectF place(int mode, float vw, float vh, float[] crop) {
        if (mode == Store.STRETCH) return new RectF(0, 0, vw, vh);
        float s = mode == Store.FIT ? Math.min(vw / w, vh / h) : Math.max(vw / w, vh / h);
        float left = (vw - w * s) / 2, top = (vh - h * s) / 2;
        if (mode == Store.CROP) {
            s *= crop[2];
            // keep the chosen centre, but never leave an empty edge
            left = Math.max(vw - w * s, Math.min(0, vw / 2 - crop[0] * w * s));
            top = Math.max(vh - h * s, Math.min(0, vh / 2 - crop[1] * h * s));
        }
        return new RectF(left, top, left + w * s, top + h * s);
    }

    void draw(Canvas canvas, int mode, float[] crop, long time) {
        canvas.drawColor(Color.BLACK);               // bars around "Fit", and behind transparency
        RectF r = place(mode, canvas.getWidth(), canvas.getHeight(), crop);
        if (movie == null) {
            canvas.drawBitmap(bitmap, null, r, new Paint(Paint.FILTER_BITMAP_FLAG));
        } else {
            movie.setTime((int) (time % movie.duration()));
            canvas.save();
            canvas.translate(r.left, r.top);
            canvas.scale(r.width() / w, r.height() / h);
            movie.draw(canvas, 0, 0);
            canvas.restore();
        }
    }
}
