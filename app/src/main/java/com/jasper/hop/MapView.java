package com.jasper.hop;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Street map from OpenStreetMap tiles, restyled pale so the stops stand out.
 * Static preview on the home screen; drag and pinch when interactive.
 * Tiles are cached on disk so revisiting an area costs no data.
 */
final class MapView extends View {
    interface OnStopTap { void tapped(Tfl.Stop stop); }
    interface OnMoved { void moved(double lat, double lon, double zoom); }

    static final double MIN_ZOOM = 12.5, MAX_ZOOM = 17.4;
    /** Esri's light grey canvas: clean (no shop/church icons), small JPEGs, detail up to zoom 16. */
    private static final String TILE_URL = "https://services.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Light_Gray_Base/MapServer/tile/%d/%d/%d";
    private static final int TILE_MAX = 16;
    private static final String CACHE = "map-tiles";
    private static final LruCache<String, Bitmap> MEMORY = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getRowBytes() * b.getHeight(); }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static boolean trimmed;

    private double lat = 51.5074, lon = -0.1278;   // Charing Cross until we know better
    private double zoom = 16;
    private boolean haveMe;
    private double meLat, meLon;
    private List<Tfl.Stop> stops = new ArrayList<>();
    private Tfl.Stop selected;
    private final Set<String> loading = new HashSet<>();
    private final float density;
    private int bottomCover;
    private OnStopTap listener;
    private OnMoved moveListener;
    private Runnable previewTap;
    private boolean interactive;

    /** One drawn piece of a journey: a dotted walk or a solid line in the line's colour. */
    static final class RouteLine {
        final double[] pts;
        final int color;
        final boolean walk;
        RouteLine(double[] pts, int color, boolean walk) { this.pts = pts; this.color = color; this.walk = walk; }
    }

    private List<RouteLine> route;
    private final List<double[]> routeDots = new ArrayList<>();   // lat, lon, colour
    private double[] startPin, endPin;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pinText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path linePath = new android.graphics.Path();

    private final Paint tilePaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint tilePaintPlain = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint credit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint letter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable busIcon, tube, rail, dlr, tram;

    private final ScaleGestureDetector scaler;
    private final int slop;
    private float lastX, lastY, downX, downY;
    private boolean dragged;

    MapView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        credit.setTextSize(9 * density);
        credit.setColor(0xFF6B7078);
        letter.setColor(0xFFFFFFFF);
        letter.setTypeface(Typeface.DEFAULT_BOLD);
        letter.setTextAlign(Paint.Align.CENTER);
        label.setColor(0xFF33373D);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextSize(11 * density);
        label.setTextAlign(Paint.Align.CENTER);
        halo.set(label);
        halo.setColor(0xF2FFFFFF);
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeWidth(3 * density);
        halo.setStrokeJoin(Paint.Join.ROUND);

        // the grey canvas has faint green parks and blue water: boost them and warm the land a touch
        android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
        cm.setSaturation(2.0f);
        android.graphics.ColorMatrix soft = new android.graphics.ColorMatrix(new float[]{
                1, 0, 0, 0, -3,
                0, 1, 0, 0, 0,
                0, 0, 1, 0, 2,
                0, 0, 0, 1, 0});
        cm.postConcat(soft);
        tilePaint.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));

        busIcon = c.getResources().getDrawable(R.drawable.ic_bus).mutate();
        busIcon.setColorFilter(new PorterDuffColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN));
        tube = c.getResources().getDrawable(R.drawable.ic_m_tube);
        rail = c.getResources().getDrawable(R.drawable.ic_m_rail);
        dlr = c.getResources().getDrawable(R.drawable.ic_m_dlr);
        tram = c.getResources().getDrawable(R.drawable.ic_m_tram);

        scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoomAround(zoom + Math.log(d.getScaleFactor()) / Math.log(2), d.getFocusX(), d.getFocusY());
                return true;
            }
            @Override public void onScaleEnd(ScaleGestureDetector d) { moved(); }
        });
    }

    // ---------- setup ----------

    void setInteractive(boolean on) { interactive = on; }
    void setBottomCover(int px) { bottomCover = px; invalidate(); }
    void setListener(OnStopTap l) { listener = l; }
    void setMoveListener(OnMoved l) { moveListener = l; }
    void setPreviewTap(Runnable r) { previewTap = r; }

    double lat() { return lat; }
    double lon() { return lon; }
    double zoom() { return zoom; }
    boolean haveMe() { return haveMe; }

    void setCentre(double lat, double lon, boolean isMe) {
        this.lat = lat;
        this.lon = lon;
        if (isMe) { haveMe = true; meLat = lat; meLon = lon; }
        invalidate();
    }

    /** Updates the blue dot without moving the map. */
    void setMe(double lat, double lon) {
        haveMe = true;
        meLat = lat;
        meLon = lon;
        invalidate();
    }

    void setZoom(double z) { zoom = clampZoom(z); invalidate(); }

    void setStops(List<Tfl.Stop> s) {
        stops = s == null ? new ArrayList<Tfl.Stop>() : s;
        invalidate();
    }

    void setSelected(Tfl.Stop s) { selected = s; invalidate(); }

    /** Shows a journey: lines, boarding/alighting dots, and Start / End flags. */
    void setRoute(List<RouteLine> lines, List<double[]> dots, double[] start, double[] end) {
        route = lines;
        routeDots.clear();
        if (dots != null) routeDots.addAll(dots);
        startPin = start;
        endPin = end;
        invalidate();
    }

    /** Centres and zooms so the whole route fits, leaving topPad px clear at the top. */
    void fitRoute(int topPad) {
        if (route == null || getWidth() == 0) return;
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (RouteLine r : route) {
            for (int i = 0; i + 1 < r.pts.length; i += 2) {
                minLat = Math.min(minLat, r.pts[i]); maxLat = Math.max(maxLat, r.pts[i]);
                minLon = Math.min(minLon, r.pts[i + 1]); maxLon = Math.max(maxLon, r.pts[i + 1]);
            }
        }
        if (minLat > maxLat) return;
        float side = 28 * density, bottom = 12 * density;
        double w = getWidth() - 2 * side, h = getHeight() - bottomCover - topPad - bottom;
        double z = MAX_ZOOM;
        for (; z > 10; z -= 0.1) {
            double dx = worldX(maxLon, z) - worldX(minLon, z), dy = worldY(minLat, z) - worldY(maxLat, z);
            if (dx <= w && dy <= h) break;
        }
        zoom = Math.min(16.5, z);
        // centre of the box, nudged down so the top padding stays clear
        double midX = (worldX(minLon, zoom) + worldX(maxLon, zoom)) / 2;
        double midY = (worldY(minLat, zoom) + worldY(maxLat, zoom)) / 2 - (topPad - bottom) / 2.0;
        lon = lonAt(midX, zoom);
        lat = latAt(midY, zoom);
        invalidate();
    }

    /** Smoothly zoom by whole steps around the centre (the +/- buttons). */
    void zoomBy(double steps) {
        final double from = zoom, to = clampZoom(Math.round(zoom + steps));
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(220);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                zoom = from + (to - from) * (Float) v.getAnimatedValue();
                invalidate();
            }
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) { zoom = to; invalidate(); moved(); }
        });
        a.start();
    }

    /** Smoothly pan to a point (the locate button). */
    void animateTo(final double toLat, final double toLon) {
        final double fLat = lat, fLon = lon;
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(350);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                float t = (Float) v.getAnimatedValue();
                lat = fLat + (toLat - fLat) * t;
                lon = fLon + (toLon - fLon) * t;
                invalidate();
            }
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator x) { moved(); }
        });
        a.start();
    }

    /** Metres from the centre to the corner of the visible map. */
    int visibleRadius() {
        double mPerPx = 156543.03 * Math.cos(Math.toRadians(lat)) / (Math.pow(2, zoom) * density);
        return (int) (Math.hypot(getWidth(), getHeight() - bottomCover) / 2 * mPerPx);
    }

    private double clampZoom(double z) { return Math.max(route != null ? 10.5 : MIN_ZOOM, Math.min(MAX_ZOOM, z)); }

    // ---------- projection (Web Mercator, 256 px tiles drawn at 256 dp) ----------

    private double world(double z) { return 256 * Math.pow(2, z) * density; }

    private double worldX(double lon, double z) { return (lon + 180) / 360 * world(z); }

    private double worldY(double lat, double z) {
        double r = Math.toRadians(lat);
        return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * world(z);
    }

    private double lonAt(double x, double z) { return x / world(z) * 360 - 180; }

    private double latAt(double y, double z) {
        double n = Math.PI - 2 * Math.PI * y / world(z);
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    private float cx() { return getWidth() / 2f; }
    private float cy() { return (getHeight() - bottomCover) / 2f; }
    private float screenX(double lon) { return (float) (worldX(lon, zoom) - worldX(this.lon, zoom) + cx()); }
    private float screenY(double lat) { return (float) (worldY(lat, zoom) - worldY(this.lat, zoom) + cy()); }

    private void panBy(float dx, float dy) {
        lon = lonAt(worldX(lon, zoom) - dx, zoom);
        lat = latAt(worldY(lat, zoom) - dy, zoom);
        lat = Math.max(51.0, Math.min(52.0, lat));
        lon = Math.max(-1.0, Math.min(0.8, lon));
        invalidate();
    }

    private void zoomAround(double newZoom, float fx, float fy) {
        newZoom = clampZoom(newZoom);
        float ox = fx - cx(), oy = fy - cy();
        double fLon = lonAt(worldX(lon, zoom) + ox, zoom), fLat = latAt(worldY(lat, zoom) + oy, zoom);
        zoom = newZoom;
        lon = lonAt(worldX(fLon, zoom) - ox, zoom);
        lat = latAt(worldY(fLat, zoom) - oy, zoom);
        invalidate();
    }

    private void moved() {
        if (moveListener != null) moveListener.moved(lat, lon, zoom);
    }

    // ---------- drawing ----------

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xFFF1F0EC);
        drawTiles(canvas);

        boolean showBus = zoom >= 15;
        boolean showLetters = zoom >= 15.9;
        // bus stops underneath, stations on top, selected last
        for (Tfl.Stop s : stops) if (!s.station && s != selected && showBus) drawBus(canvas, s, showLetters, false);
        for (Tfl.Stop s : stops) if (s.station && s != selected) drawStation(canvas, s, false);
        if (interactive && zoom >= 14.6) for (Tfl.Stop s : stops) if (s.station && s != selected) drawStationLabel(canvas, s);
        if (selected != null) {
            if (selected.station) { drawStation(canvas, selected, true); drawStationLabel(canvas, selected); }
            else drawBus(canvas, selected, true, true);
        }

        if (route != null) drawRoute(canvas);

        Bitmap face = haveMe ? Emoji.me(getContext()) : null;
        if (face != null) {
            float x = screenX(meLon), y = screenY(meLat);
            fill.setColor(0x2E2F80ED);
            canvas.drawCircle(x, y, 22 * density, fill);
            fill.setColor(0x40000000);
            canvas.drawCircle(x, y + 1.2f * density, 15 * density, fill);
            fill.setColor(0xFFFFFFFF);
            canvas.drawCircle(x, y, 15 * density, fill);
            float h = 11 * density;
            canvas.drawBitmap(face, null, new RectF(x - h, y - h, x + h, y + h), tilePaintPlain);
        } else if (haveMe) {
            float x = screenX(meLon), y = screenY(meLat);
            fill.setColor(0x2E2F80ED);
            canvas.drawCircle(x, y, 20 * density, fill);
            fill.setColor(0x33000000);
            canvas.drawCircle(x, y + 0.8f * density, 9 * density, fill);
            fill.setColor(0xFFFFFFFF);
            canvas.drawCircle(x, y, 9 * density, fill);
            fill.setColor(0xFF2F80ED);
            canvas.drawCircle(x, y, 6.3f * density, fill);
        }

        if (startPin != null) drawPin(canvas, startPin[0], startPin[1], "Start");
        if (endPin != null) drawPin(canvas, endPin[0], endPin[1], "End");

        String c = "Powered by Esri · Esri, HERE, Garmin, © OpenStreetMap";
        float tw = credit.measureText(c);
        float top = interactive ? getHeight() - 13 * density : 0;
        fill.setColor(0xB3FFFFFF);
        canvas.drawRect(getWidth() - tw - 8 * density, top, getWidth(), top + 13 * density, fill);
        canvas.drawText(c, getWidth() - tw - 4 * density, top + 10 * density, credit);
    }

    private void drawRoute(Canvas canvas) {
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        // solid lines: white casing first, then colour
        for (int pass = 0; pass < 2; pass++) {
            for (RouteLine r : route) {
                if (r.walk) continue;
                linePath.reset();
                for (int i = 0; i + 1 < r.pts.length; i += 2) {
                    float x = screenX(r.pts[i + 1]), y = screenY(r.pts[i]);
                    if (i == 0) linePath.moveTo(x, y); else linePath.lineTo(x, y);
                }
                stroke.setColor(pass == 0 ? 0xFFFFFFFF : r.color);
                stroke.setStrokeWidth((pass == 0 ? 8.5f : 5f) * density);
                canvas.drawPath(linePath, stroke);
            }
        }
        // walks: evenly spaced dots
        float gap = 7 * density;
        for (RouteLine r : route) {
            if (!r.walk) continue;
            float carry = 0;
            for (int i = 0; i + 3 < r.pts.length; i += 2) {
                float x0 = screenX(r.pts[i + 1]), y0 = screenY(r.pts[i]);
                float x1 = screenX(r.pts[i + 3]), y1 = screenY(r.pts[i + 2]);
                float len = (float) Math.hypot(x1 - x0, y1 - y0);
                float t = carry;
                while (t <= len) {
                    float f = len == 0 ? 0 : t / len;
                    float x = x0 + (x1 - x0) * f, y = y0 + (y1 - y0) * f;
                    fill.setColor(0xFFFFFFFF);
                    canvas.drawCircle(x, y, 3.8f * density, fill);
                    fill.setColor(r.color);
                    canvas.drawCircle(x, y, 2.7f * density, fill);
                    t += gap;
                }
                carry = t - len;
            }
        }
        for (double[] d : routeDots) {
            float x = screenX(d[1]), y = screenY(d[0]);
            fill.setColor(0xFFFFFFFF);
            canvas.drawCircle(x, y, 6 * density, fill);
            stroke.setColor((int) d[2]);
            stroke.setStrokeWidth(3 * density);
            canvas.drawCircle(x, y, 4.5f * density, stroke);
        }
    }

    /** Green flag with a point, like a map pin with a word on it. */
    private void drawPin(Canvas canvas, double plat, double plon, String word) {
        float x = screenX(plon), y = screenY(plat);
        pinText.setColor(0xFFFFFFFF);
        pinText.setTypeface(Typeface.DEFAULT_BOLD);
        pinText.setTextSize(12 * density);
        pinText.setTextAlign(Paint.Align.CENTER);
        float tw = pinText.measureText(word);
        float h = 22 * density, tip = 7 * density, padX = 8 * density;
        RectF box = new RectF(x - tw / 2 - padX, y - tip - h, x + tw / 2 + padX, y - tip);
        fill.setColor(0x40000000);
        canvas.drawRoundRect(new RectF(box.left, box.top + density, box.right, box.bottom + density), 4 * density, 4 * density, fill);
        fill.setColor(Ui.ACCENT);
        canvas.drawRoundRect(box, 4 * density, 4 * density, fill);
        linePath.reset();
        linePath.moveTo(x - 5 * density, box.bottom - 0.5f);
        linePath.lineTo(x + 5 * density, box.bottom - 0.5f);
        linePath.lineTo(x, y);
        linePath.close();
        canvas.drawPath(linePath, fill);
        canvas.drawText(word, x, box.centerY() - (pinText.descent() + pinText.ascent()) / 2, pinText);
    }

    private void drawTiles(Canvas canvas) {
        int tz = (int) Math.max(10, Math.min(TILE_MAX, Math.round(zoom)));
        double tile = 256 * density * Math.pow(2, zoom - tz);
        double left = worldX(lon, zoom) - cx(), top = worldY(lat, zoom) - cy();
        int tx0 = (int) Math.floor(left / tile), ty0 = (int) Math.floor(top / tile);
        int tx1 = (int) Math.floor((left + getWidth()) / tile), ty1 = (int) Math.floor((top + getHeight()) / tile);
        Rect dst = new Rect(), src = new Rect();
        for (int tx = tx0; tx <= tx1; tx++) {
            for (int ty = ty0; ty <= ty1; ty++) {
                int x = (int) Math.floor(tx * tile - left), y = (int) Math.floor(ty * tile - top);
                dst.set(x, y, (int) Math.ceil(x + tile) + 1, (int) Math.ceil(y + tile) + 1);
                Bitmap b = tile(tz, tx, ty);
                if (b != null) {
                    canvas.drawBitmap(b, null, dst, tilePaint);
                    continue;
                }
                // not loaded yet: stretch the parent tile so there's no blank square
                Bitmap parent = MEMORY.get((tz - 1) + "_" + (tx >> 1) + "_" + (ty >> 1));
                if (parent != null) {
                    int h = parent.getWidth() / 2;
                    src.set((tx & 1) * h, (ty & 1) * h, (tx & 1) * h + h, (ty & 1) * h + h);
                    canvas.drawBitmap(parent, src, dst, tilePaint);
                }
            }
        }
    }

    private void drawBus(Canvas canvas, Tfl.Stop s, boolean letters, boolean big) {
        if (s.lat == 0) return;
        float x = screenX(s.lon), y = screenY(s.lat);
        float half = (big ? 13 : letters ? 9.5f : 6.5f) * density;
        if (x < -half || y < -half || x > getWidth() + half || y > getHeight() + half) return;
        float rad = half * 0.42f;
        fill.setColor(0x40000000);
        canvas.drawRoundRect(new RectF(x - half - density, y - half, x + half + density, y + half + 2 * density), rad, rad, fill);
        fill.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(new RectF(x - half - density, y - half - density, x + half + density, y + half + density), rad + density, rad + density, fill);
        fill.setColor(0xFFE1251B);
        canvas.drawRoundRect(new RectF(x - half + 0.5f * density, y - half + 0.5f * density, x + half - 0.5f * density, y + half - 0.5f * density), rad, rad, fill);
        if ((letters || big) && s.letter.length() > 0) {
            letter.setTextSize((s.letter.length() > 1 ? 8.5f : 11f) * density * (big ? 1.25f : 1f));
            canvas.drawText(s.letter, x, y - (letter.descent() + letter.ascent()) / 2, letter);
        } else if (letters || big) {
            int ih = (int) (half * 0.62f);
            busIcon.setBounds((int) x - ih, (int) y - ih, (int) x + ih, (int) y + ih);
            busIcon.draw(canvas);
        }
    }

    private Drawable stationIcon(Tfl.Stop s) {
        if ("tube".equals(s.mode)) return tube;
        if ("dlr".equals(s.mode)) return dlr;
        if ("tram".equals(s.mode)) return tram;
        return rail;
    }

    private void drawStation(Canvas canvas, Tfl.Stop s, boolean big) {
        if (s.lat == 0) return;
        float x = screenX(s.lon), y = screenY(s.lat);
        float r = (big ? 15 : zoom < 14.5 ? 9 : 11.5f) * density;
        if (x < -r || y < -r || x > getWidth() + r || y > getHeight() + r) return;
        fill.setColor(0x45000000);
        canvas.drawCircle(x, y + 1.2f * density, r + density, fill);
        fill.setColor(big ? Ui.lineColor(null, s.mode) : 0xFFFFFFFF);
        canvas.drawCircle(x, y, r + density, fill);
        fill.setColor(0xFFFFFFFF);
        canvas.drawCircle(x, y, r - (big ? 1.5f : 0) * density, fill);
        Drawable d = stationIcon(s);
        int ih = (int) (r * 0.74f);
        d.setBounds((int) x - ih, (int) y - ih, (int) x + ih, (int) y + ih);
        d.draw(canvas);
    }

    private void drawStationLabel(Canvas canvas, Tfl.Stop s) {
        if (s.lat == 0) return;
        float x = screenX(s.lon), y = screenY(s.lat);
        if (x < -80 * density || x > getWidth() + 80 * density || y < -20 * density || y > getHeight() + 30 * density) return;
        String name = s.name.replace(" Underground Station", "").replace(" Rail Station", "").replace(" Station", "");
        float ty = y + 25 * density;
        canvas.drawText(name, x, ty, halo);
        canvas.drawText(name, x, ty, label);
    }

    // ---------- tiles ----------

    private Bitmap tile(final int z, final int x, final int y) {
        final String key = z + "_" + x + "_" + y;
        Bitmap b = MEMORY.get(key);
        if (b != null) return b;
        if (loading.contains(key)) return null;
        loading.add(key);
        final Context c = getContext().getApplicationContext();
        POOL.execute(new Runnable() {
            @Override public void run() {
                Bitmap got = null;
                try {
                    File dir = new File(c.getCacheDir(), CACHE);
                    trim(dir);
                    File f = new File(dir, key + ".jpg");
                    if (f.exists()) got = BitmapFactory.decodeFile(f.getPath());
                    if (got == null) {
                        byte[] bytes = Net.getBytes(c, String.format(java.util.Locale.US, TILE_URL, z, y, x));
                        got = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                        if (got != null) {
                            dir.mkdirs();
                            FileOutputStream out = new FileOutputStream(f);
                            try { out.write(bytes); } finally { out.close(); }
                        }
                    }
                } catch (Exception ignored) {
                }
                final Bitmap result = got;
                post(new Runnable() {
                    @Override public void run() {
                        loading.remove(key);
                        if (result != null) {
                            MEMORY.put(key, result);
                            invalidate();
                        }
                    }
                });
            }
        });
        return null;
    }

    /** Keeps the disk cache from growing forever: drop the oldest tiles past 1500. */
    private static synchronized void trim(File dir) {
        if (trimmed) return;
        trimmed = true;
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= 1500) return;
        Arrays.sort(fs, new Comparator<File>() {
            @Override public int compare(File a, File b) { long d = a.lastModified() - b.lastModified(); return d < 0 ? -1 : d > 0 ? 1 : 0; }
        });
        for (int i = 0; i < fs.length - 1000; i++) fs[i].delete();
    }

    // ---------- touch ----------

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!interactive) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
            if (e.getAction() == MotionEvent.ACTION_UP && previewTap != null) previewTap.run();
            return true;
        }
        scaler.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = downX = e.getX();
                lastY = downY = e.getY();
                dragged = false;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                dragged = true;
                break;
            case MotionEvent.ACTION_POINTER_UP: {
                int up = e.getActionIndex();
                int keep = up == 0 ? 1 : 0;
                lastX = e.getX(keep);
                lastY = e.getY(keep);
                break;
            }
            case MotionEvent.ACTION_MOVE:
                if (scaler.isInProgress() || e.getPointerCount() > 1) break;
                if (!dragged && Math.hypot(e.getX() - downX, e.getY() - downY) < slop) break;
                dragged = true;
                panBy(e.getX() - lastX, e.getY() - lastY);
                lastX = e.getX();
                lastY = e.getY();
                break;
            case MotionEvent.ACTION_UP:
                if (dragged) moved();
                else tap(e.getX(), e.getY());
                break;
        }
        return true;
    }

    private void tap(float tx, float ty) {
        if (listener == null) return;
        Tfl.Stop best = null;
        float bestD = 22 * density;
        for (Tfl.Stop s : stops) {
            if (s.lat == 0 || (!s.station && zoom < 15)) continue;
            float d = (float) Math.hypot(screenX(s.lon) - tx, screenY(s.lat) - ty);
            if (s.station) d -= 4 * density;    // stations win close calls
            if (d < bestD) { bestD = d; best = s; }
        }
        listener.tapped(best);   // null = tapped empty map
    }
}
