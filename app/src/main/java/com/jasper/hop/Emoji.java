package com.jasper.hop;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import java.io.InputStream;

/**
 * Your own icon on the map. Bundled colour pictures (Twemoji, CC-BY 4.0), because Android 4.1
 * only has a few black-and-white emoji built in.
 */
final class Emoji {
    static final String[] CODES = {
            "1f3b1", "1f600", "1f60e", "1f913", "1f973", "1f60d", "1f914", "1f634",
            "1f47d", "1f916", "1f47b", "1f480", "1f921", "1f436", "1f431", "1f98a",
            "1f43c", "1f981", "1f438", "1f427", "1f984", "1f996", "1f419", "1f41d",
            "1f525", "26a1", "2b50", "1f308", "1f680", "1f6f8", "1f697", "1f6b2",
            "26bd", "1f3c0", "1f3ae", "1f3a7", "1f355", "1f354", "1f369", "1f34e",
            "1f951", "1f366", "1f48e", "1f451", "1f9e2", "2764", "1f30d", "1f340"};

    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(64);
    private static String mine;

    /** The chosen code, or "" for the plain blue dot. */
    static String code(Context c) {
        if (mine == null) mine = c.getSharedPreferences("hop", Context.MODE_PRIVATE).getString("meEmoji", "");
        return mine;
    }

    static void set(Context c, String code) {
        mine = code == null ? "" : code;
        c.getSharedPreferences("hop", Context.MODE_PRIVATE).edit().putString("meEmoji", mine).apply();
    }

    /** Your emoji's picture, or null for the blue dot. */
    static Bitmap me(Context c) {
        String code = code(c);
        return code.length() == 0 ? null : bitmap(c, code);
    }

    static Bitmap bitmap(Context c, String code) {
        Bitmap b = CACHE.get(code);
        if (b != null) return b;
        try {
            InputStream in = c.getAssets().open("emoji/" + code + ".png");
            b = BitmapFactory.decodeStream(in);
            in.close();
        } catch (Exception e) {
            return null;
        }
        if (b != null) CACHE.put(code, b);
        return b;
    }

    private Emoji() {}
}
