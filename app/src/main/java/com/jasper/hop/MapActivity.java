package com.jasper.hop;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Full-screen map: drag, pinch, tap a stop for live times. */
public class MapActivity extends Activity {
    private MapView map;
    private LinearLayout card, controls;
    private TextView pill;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Tfl.Stop> known = new LinkedHashMap<>();
    private int generation;
    private Tfl.Stop shown;

    static void open(Activity from, MapView preview) {
        Intent i = new Intent(from, MapActivity.class);
        i.putExtra("lat", preview.lat());
        i.putExtra("lon", preview.lon());
        i.putExtra("me", preview.haveMe());
        from.startActivity(i);
    }

    private final Runnable reload = new Runnable() {
        @Override public void run() { loadStops(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFFF1F0EC);

        map = new MapView(this);
        map.setInteractive(true);
        map.setZoom(16);
        double lat = getIntent().getDoubleExtra("lat", 51.5074), lon = getIntent().getDoubleExtra("lon", -0.1278);
        map.setCentre(lat, lon, getIntent().getBooleanExtra("me", false));
        map.setListener(new MapView.OnStopTap() {
            @Override public void tapped(Tfl.Stop s) { showCard(s); }
        });
        map.setMoveListener(new MapView.OnMoved() {
            @Override public void moved(double la, double lo, double z) {
                main.removeCallbacks(reload);
                main.postDelayed(reload, 450);
            }
        });
        root.addView(map, new FrameLayout.LayoutParams(-1, -1));

        View back = circle(R.drawable.ic_back, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44));
        bl.leftMargin = bl.topMargin = Ui.dp(this, 10);
        root.addView(back, bl);

        pill = Ui.text(this, "Finding stops…", 12, 0xFF4A4F57, true);
        pill.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        GradientDrawable pb = Ui.round(this, 0xF2FFFFFF, 16);
        pb.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFD5D8DD);
        pill.setBackground(pb);
        pill.setVisibility(View.GONE);
        FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        pl.topMargin = Ui.dp(this, 18);
        root.addView(pill, pl);

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.addView(circle(R.drawable.ic_plus, new View.OnClickListener() {
            @Override public void onClick(View v) { map.zoomBy(1); }
        }), sized());
        controls.addView(circle(R.drawable.ic_minus, new View.OnClickListener() {
            @Override public void onClick(View v) { map.zoomBy(-1); }
        }), sized());
        LinearLayout.LayoutParams gap = sized();
        gap.topMargin = Ui.dp(this, 10);
        controls.addView(circle(R.drawable.ic_location, new View.OnClickListener() {
            @Override public void onClick(View v) { locate(true); }
        }), gap);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        cl.rightMargin = Ui.dp(this, 10);
        cl.bottomMargin = Ui.dp(this, 22);
        root.addView(controls, cl);

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 12));
        float r = Ui.dp(this, 14);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0xFFFFFFFF);
        cb.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        card.setBackground(cb);
        card.setVisibility(View.GONE);
        card.setClickable(true);
        root.addView(card, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        setContentView(root);
        locate(false);
        main.postDelayed(reload, 150);
    }

    private LinearLayout.LayoutParams sized() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44));
        lp.topMargin = Ui.dp(this, 6);
        return lp;
    }

    private View circle(int icon, View.OnClickListener click) {
        ImageView v = Ui.icon(this, icon, 0xFF4A4F57, 44);
        int p = Ui.dp(this, 11);
        v.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xF7FFFFFF);
        g.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFFD0D3D8);
        v.setBackground(g);
        v.setOnClickListener(click);
        return v;
    }

    // ---------- stops ----------

    private void loadStops() {
        final int my = ++generation;
        final double lat = map.lat(), lon = map.lon();
        final boolean withBus = map.zoom() >= 15;
        final int radius = Math.max(300, Math.min(withBus ? 1000 : 3500, map.visibleRadius()));
        new Thread(new Runnable() {
            @Override public void run() {
                List<Tfl.Stop> got = null;
                try {
                    got = StopDb.mapStops(MapActivity.this, lat, lon, radius, withBus);
                } catch (Exception ignored) {
                }
                final List<Tfl.Stop> result = got;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (my != generation || isFinishing()) return;
                        if (result == null) {
                            pill.setText("Couldn\u2019t load stops");
                            pill.setVisibility(View.VISIBLE);
                            main.postDelayed(new Runnable() {
                                @Override public void run() { if (my == generation) pill.setVisibility(View.GONE); }
                            }, 2500);
                            return;
                        }
                        pill.setVisibility(View.GONE);
                        merge(result, lat, lon);
                    }
                });
            }
        }).start();
    }

    /** Keeps stops already seen so panning back doesn't blink; drops the farthest past 260. */
    private void merge(List<Tfl.Stop> fresh, final double lat, final double lon) {
        for (Tfl.Stop s : fresh) known.put(s.id + (s.station ? "#s" : ""), s);
        List<Tfl.Stop> all = new ArrayList<>(known.values());
        if (all.size() > 600) {
            java.util.Collections.sort(all, new java.util.Comparator<Tfl.Stop>() {
                @Override public int compare(Tfl.Stop a, Tfl.Stop b) {
                    double da = Math.hypot(a.lat - lat, a.lon - lon), db = Math.hypot(b.lat - lat, b.lon - lon);
                    return da < db ? -1 : da > db ? 1 : 0;
                }
            });
            all = new ArrayList<>(all.subList(0, 600));
            known.clear();
            for (Tfl.Stop s : all) known.put(s.id + (s.station ? "#s" : ""), s);
        }
        map.setStops(all);
    }

    // ---------- bottom card ----------

    private void showCard(final Tfl.Stop s) {
        shown = s;
        map.setSelected(s);
        FrameLayout.LayoutParams cl = (FrameLayout.LayoutParams) controls.getLayoutParams();
        if (s == null) {
            card.setVisibility(View.GONE);
            cl.bottomMargin = Ui.dp(this, 22);
            controls.setLayoutParams(cl);
            return;
        }
        card.removeAllViews();

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(badge(s));
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(Ui.dp(this, 12), 0, 0, 0);
        TextView n = Ui.text(this, s.name, 17, Ui.TEXT, true);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(n);
        if (s.sub != null && s.sub.length() > 0) {
            TextView sub = Ui.text(this, s.sub, 13, Ui.SUB, false);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            names.addView(sub);
        }
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView close = Ui.icon(this, R.drawable.ic_close, Ui.SUB, 32);
        int p = Ui.dp(this, 6);
        close.setPadding(p, p, p, p);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showCard(null); }
        });
        top.addView(close);
        card.addView(top);

        if (s.lines != null && s.lines.length() > 0) {
            Flow chips = new Flow(this);
            chips.setPadding(0, Ui.dp(this, 10), 0, 0);
            String[] ls = s.lines.split("  ");
            String[] ids = s.lineIds != null ? s.lineIds.split(",") : null;
            for (int i = 0; i < ls.length && i < 8; i++) {
                String lid = ids != null && i < ids.length ? ids[i] : ls[i].toLowerCase(java.util.Locale.UK).replace(" ", "-").replace("&", "and");
                int bg = s.station ? Ui.lineColor(lid, s.mode) : 0xFFE1251B;
                chips.addView(Ui.chip(this, ls[i], bg, 0));
            }
            card.addView(chips);
        }

        TextView live = Ui.button(this, "Live times", true);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, Ui.dp(this, 44));
        ll.topMargin = Ui.dp(this, 12);
        live.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ArrivalsActivity.open(MapActivity.this, s); }
        });
        card.addView(live, ll);
        card.setVisibility(View.VISIBLE);

        card.post(new Runnable() {
            @Override public void run() {
                FrameLayout.LayoutParams c2 = (FrameLayout.LayoutParams) controls.getLayoutParams();
                c2.bottomMargin = card.getHeight() + Ui.dp(this_(), 10);
                controls.setLayoutParams(c2);
            }
        });
    }

    private MapActivity this_() { return this; }

    private View badge(Tfl.Stop s) {
        int size = Ui.dp(this, 38);
        if (!s.station) {
            TextView t = Ui.text(this, s.letter.length() > 0 ? s.letter : "", 16, 0xFFFFFFFF, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.round(this, 0xFFE1251B, 9));
            if (s.letter.length() == 0) {
                FrameLayout f = new FrameLayout(this);
                f.setBackground(Ui.round(this, 0xFFE1251B, 9));
                ImageView i = Ui.icon(this, R.drawable.ic_bus, 0xFFFFFFFF, 22);
                f.addView(i, new FrameLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22), Gravity.CENTER));
                f.setLayoutParams(new LinearLayout.LayoutParams(size, size));
                return f;
            }
            t.setLayoutParams(new LinearLayout.LayoutParams(size, size));
            return t;
        }
        ImageView i = new ImageView(this);
        i.setImageResource(Ui.modeTile(s.mode));
        int p = Ui.dp(this, 5);
        i.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xFFFFFFFF);
        g.setStroke(Ui.dp(this, 2), Ui.lineColor(null, s.mode));
        i.setBackground(g);
        i.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return i;
    }

    // ---------- location ----------

    private void locate(final boolean move) {
        if (!Loc.enabled(this)) return;
        Loc.get(this, new Loc.Callback() {
            @Override public void done(Location l) {
                if (l == null || isFinishing()) return;
                map.setMe(l.getLatitude(), l.getLongitude());
                if (move) map.animateTo(l.getLatitude(), l.getLongitude());
            }
        });
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        generation++;
    }

    @Override public void onBackPressed() {
        if (shown != null) showCard(null);
        else super.onBackPressed();
    }
}
