package com.jasper.hop;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;

/** Live departures at one stop, refreshed every 30 seconds while open. */
public class ArrivalsActivity extends BaseActivity {
    private Tfl.Stop stop;
    private ImageView star;
    private boolean firstLoad = true;
    private boolean retried;            // TfL's feed sometimes returns an empty list for a moment
    private boolean showingTimes;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
        }
    };

    static void open(Activity from, Tfl.Stop s) {
        Intent i = new Intent(from, ArrivalsActivity.class);
        i.putExtra("id", s.id);
        i.putExtra("name", s.name);
        i.putExtra("sub", s.sub);
        i.putExtra("lines", s.lines);
        from.startActivity(i);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        stop = new Tfl.Stop();
        stop.id = getIntent().getStringExtra("id");
        stop.name = getIntent().getStringExtra("name");
        stop.sub = getIntent().getStringExtra("sub");
        stop.lines = getIntent().getStringExtra("lines");
        setUp(stop.name, true);
        star = addAction(Store.hasStop(this, stop.id) ? R.drawable.ic_star_on : R.drawable.ic_star, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Store.toggleStop(ArrivalsActivity.this, stop);
                updateStar();
            }
        });
        updateStar();
        addAction(R.drawable.ic_refresh, new View.OnClickListener() {
            @Override public void onClick(View v) { refresh(); }
        });
    }

    private void updateStar() {
        boolean on = Store.hasStop(this, stop.id);
        star.setImageResource(on ? R.drawable.ic_star_on : R.drawable.ic_star);
        star.setColorFilter(on ? 0xFFFFD54F : 0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override protected void onPause() {
        super.onPause();
        main.removeCallbacks(tick);
        cancelLoads();
    }

    private void refresh() {
        main.removeCallbacks(tick);
        load(firstLoad ? "Getting live times…" : null, new Callable<List<Tfl.Arrival>>() {
            @Override public List<Tfl.Arrival> call() throws Exception {
                return Tfl.arrivals(ArrivalsActivity.this, stop.id);
            }
        }, new Done<List<Tfl.Arrival>>() {
            @Override public void ok(List<Tfl.Arrival> r) {
                if (r.isEmpty() && !retried) {
                    retried = true;
                    main.postDelayed(tick, 2500);
                    return;
                }
                firstLoad = false;
                if (r.isEmpty()) {
                    retried = false;
                    if (showingTimes) {
                        main.postDelayed(tick, 30000);   // keep the last good times on screen
                    } else {
                        showChildrenOrEmpty();
                    }
                } else {
                    retried = false;
                    showingTimes = true;
                    render(r);
                    main.postDelayed(tick, 30000);
                }
            }
        });
    }

    /** Stop groups (e.g. both sides of the road) have no arrivals of their own. */
    private void showChildrenOrEmpty() {
        load(null, new Callable<List<Tfl.Stop>>() {
            @Override public List<Tfl.Stop> call() throws Exception {
                return Tfl.children(ArrivalsActivity.this, stop.id);
            }
        }, new Done<List<Tfl.Stop>>() {
            @Override public void ok(List<Tfl.Stop> kids) {
                content.removeAllViews();
                List<Tfl.Stop> other = new ArrayList<>();
                for (Tfl.Stop k : kids) if (!k.id.equals(stop.id)) other.add(k);
                if (other.isEmpty()) {
                    addMessage("Nothing due in the next 30 minutes.");
                    return;
                }
                content.addView(Ui.header(this_(), "Pick a stop"));
                for (final Tfl.Stop k : other) {
                    LinearLayout card = Ui.card(this_(), true);
                    card.addView(Ui.text(this_(), k.name + (k.sub != null && k.sub.length() > 0 ? "  ·  " + k.sub : ""), 16, Ui.TEXT, true));
                    if (k.lines != null && k.lines.length() > 0) card.addView(Ui.text(this_(), k.lines, 13, Ui.SUB, false));
                    card.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { open(ArrivalsActivity.this, k); }
                    });
                    content.addView(card);
                }
            }
        });
    }

    private ArrivalsActivity this_() { return this; }

    private void render(List<Tfl.Arrival> all) {
        content.removeAllViews();
        if (stop.sub != null && stop.sub.length() > 0) {
            TextView h = Ui.text(this, stop.sub, 13, Ui.SUB, false);
            h.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 4));
            content.addView(h);
        }

        // group by platform / direction, keep the 4 soonest per group
        Map<String, List<Tfl.Arrival>> groups = new LinkedHashMap<>();
        for (Tfl.Arrival a : all) {
            String key = a.platform == null ? "" : a.platform;
            List<Tfl.Arrival> g = groups.get(key);
            if (g == null) { g = new ArrayList<>(); groups.put(key, g); }
            g.add(a);
        }
        boolean showHeaders = groups.size() > 1;
        int perGroup = showHeaders ? 4 : 12;   // one bus stop: show more
        for (Map.Entry<String, List<Tfl.Arrival>> e : groups.entrySet()) {
            if (showHeaders && e.getKey().length() > 0) content.addView(Ui.header(this, prettyPlatform(e.getKey())));
            List<Tfl.Arrival> g = e.getValue();
            for (int i = 0; i < g.size() && i < perGroup; i++) content.addView(row(g.get(i)));
        }

        String now = new SimpleDateFormat("HH:mm:ss", Locale.UK).format(new Date());
        TextView upd = Ui.text(this, "Updated " + now + "  ·  refreshes every 30 s", 12, Ui.SUB, false);
        upd.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        upd.setPadding(0, Ui.dp(this, 10), 0, 0);
        content.addView(upd);
    }

    private static String prettyPlatform(String p) {
        // "Northbound - Platform 1" stays; bare letters/numbers get a label
        if (p.matches("[A-Z]{1,2}\\d?")) return "Stop " + p;
        if (p.matches("\\d+")) return "Platform " + p;
        return p;
    }

    private View row(Tfl.Arrival a) {
        LinearLayout card = Ui.card(this, false);
        card.setClickable(false);
        int color = Ui.lineColor(a.lineId, a.mode);
        View chip = Ui.chip(this, a.lineName, color, Ui.modeIcon(a.mode));
        LinearLayout slot = new LinearLayout(this);   // fixed-width slot so destinations line up
        slot.addView(chip);
        slot.setMinimumWidth(Ui.dp(this, "bus".equals(a.mode) ? 62 : 96));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.rightMargin = Ui.dp(this, 8);
        card.addView(slot, cp);
        TextView dest = Ui.text(this, a.destination, 15, Ui.TEXT, false);
        dest.setMaxLines(2);
        card.addView(dest, new LinearLayout.LayoutParams(0, -2, 1));
        TextView t = Ui.text(this, Ui.mins(a.seconds), 18, a.seconds < 60 ? Ui.ACCENT : Ui.TEXT, true);
        t.setPadding(Ui.dp(this, 8), 0, 0, 0);
        card.addView(t);
        return card;
    }
}
