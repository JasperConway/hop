package com.jasper.hop;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Route results: where from / to at the top, a Walk + Cycle card, then the
 * suggested routes grouped by line with the next few departures.
 */
public class PlanActivity extends Activity {
    static final String MY_LOCATION = "My location";
    private static final int PANEL = 0xFF41709A;
    private static final int PANEL_DARK = 0xFF365F84;
    private static final int PANEL_LIGHT = 0xFF5A86AE;
    private static final int FARE_BLUE = 0xFF2F7FD8;
    private static final String[] FILTERS = {"Fastest", "Step-free", "Bus only", "Rail only"};
    private static final int[] FILTER_ICONS = {R.drawable.ic_clock, R.drawable.ic_stepfree, R.drawable.ic_bus, R.drawable.ic_train};

    private String fromName = MY_LOCATION, fromValue, toName, toValue;
    private String resolvedFrom;          // what we actually sent TfL as "from"
    private String placeKey;              // "Home"/"Work" when planning to one of those
    private String onlyMode;              // "walking" / "cycle" from the home tiles
    private int whenMode, whenHour, whenMinute;   // 0 now, 1 leave at, 2 arrive by
    private int filter;

    private TextView startText, endText, whenPill;
    private ImageView startFace;
    private LinearLayout body;
    private final List<TextView> filterViews = new ArrayList<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private int generation;
    private Tfl.Journey walk, cycle;
    private boolean walkDone, cycleDone;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        placeKey = i.getStringExtra("placeKey");
        onlyMode = i.getStringExtra("onlyMode");
        if (i.getBooleanExtra("walk", false)) onlyMode = "walking";
        toName = i.getStringExtra("toName");
        toValue = i.getStringExtra("toValue");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PANEL);
        root.addView(header());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 12));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        if (onlyMode == null) root.addView(filterBar());
        setContentView(root);

        showPlaces();
        if (toName == null) {
            SearchActivity.open(this, false, "");
        } else {
            go();
        }
    }

    // ---------- header ----------

    private View header() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(circle(R.drawable.ic_back, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        View gap = new View(this);
        top.addView(gap, new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(circle(R.drawable.ic_refresh, new View.OnClickListener() {
            @Override public void onClick(View v) { go(); }
        }));
        whenPill = Ui.text(this, "Leave: Now", 14, 0xFFFFFFFF, true);
        whenPill.setGravity(Gravity.CENTER);
        whenPill.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        whenPill.setBackground(Ui.pressable(this, PANEL_DARK, 0xFF2C4F6F, 18));
        whenPill.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickWhen(); }
        });
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, Ui.dp(this, 36));
        wl.leftMargin = Ui.dp(this, 8);
        top.addView(whenPill, wl);
        h.addView(top);

        // Start / End
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(Ui.round(this, PANEL_DARK, 10));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2);
        bl.topMargin = Ui.dp(this, 8);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        startText = placeRow(rows, "Start", true);
        View div = new View(this);
        div.setBackgroundColor(PANEL_LIGHT);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)));
        dl.leftMargin = Ui.dp(this, 12);
        rows.addView(div, dl);
        endText = placeRow(rows, "End", false);
        box.addView(rows, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView swap = Ui.icon(this, R.drawable.ic_swap, 0xFFFFFFFF, 44);
        int p = Ui.dp(this, 11);
        swap.setPadding(p, p, p, p);
        swap.setBackground(Ui.pressable(this, 0x00000000, 0xFF2C4F6F, 22));
        swap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (toName == null) return;
                placeKey = null;
                String n = fromName, val = fromValue;
                fromName = toName;
                fromValue = toValue;
                toName = n;
                toValue = val;
                showPlaces();
                go();
            }
        });
        box.addView(swap);
        h.addView(box, bl);
        return h;
    }

    private TextView placeRow(LinearLayout parent, String label, final boolean isFrom) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 6), 0);
        r.setMinimumHeight(Ui.dp(this, 42));
        r.setBackground(Ui.pressable(this, 0x00000000, 0xFF2C4F6F, 10));
        TextView l = Ui.text(this, label, 13, 0xFFB9CDE0, true);
        r.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 46), -2));
        if (isFrom) {
            startFace = new ImageView(this);
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22));
            fl.rightMargin = Ui.dp(this, 8);
            r.addView(startFace, fl);
        }
        TextView v = Ui.text(this, "", 16, 0xFFFFFFFF, true);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) {
                SearchActivity.open(PlanActivity.this, isFrom, isFrom ? (MY_LOCATION.equals(fromName) ? "" : fromName) : (toName == null ? "" : toName));
            }
        });
        parent.addView(r);
        return v;
    }

    private View circle(int icon, View.OnClickListener click) {
        ImageView v = Ui.icon(this, icon, 0xFFFFFFFF, 36);
        int p = Ui.dp(this, 8);
        v.setPadding(p, p, p, p);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(PANEL_DARK);
        v.setBackground(g);
        v.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36));
        lp.leftMargin = Ui.dp(this, 6);
        v.setLayoutParams(lp);
        return v;
    }

    private void showPlaces() {
        startText.setText(Store.display(this, fromName));
        android.graphics.Bitmap face = MY_LOCATION.equals(fromName) && fromValue == null ? Emoji.me(this) : null;
        startFace.setImageBitmap(face);
        startFace.setVisibility(face != null ? View.VISIBLE : View.GONE);
        endText.setText(toName == null ? "Where to?" : Store.display(this, toName));
        endText.setTextColor(toName == null ? 0xFFB9CDE0 : 0xFFFFFFFF);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) {
            if (request == SearchActivity.REQUEST_TO && toName == null) finish();   // backed out of the first search
            return;
        }
        String name = data.getStringExtra("name"), value = data.getStringExtra("value");
        boolean asFrom = data.getBooleanExtra("isFrom", request == SearchActivity.REQUEST_FROM);
        if (asFrom) {
            fromName = name;
            fromValue = MY_LOCATION.equals(name) ? null : value;
            if (toName == null) {               // picked a start first: now ask where to
                showPlaces();
                SearchActivity.open(this, false, "");
                return;
            }
        } else {
            toName = name;
            toValue = value;
            placeKey = null;
            for (Store.Place p : Store.places(this)) {
                if (p.name.equals(name) && (p.name.equals("Home") || p.name.equals("Work"))) placeKey = p.name;
            }
        }
        showPlaces();
        go();
    }

    // ---------- filter bar ----------

    private View filterBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(0xFFFFFFFF);
        bar.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        for (int i = 0; i < FILTERS.length; i++) {
            final int which = i;
            TextView t = Ui.text(this, FILTERS[i], 11, Ui.SUB, true);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setCompoundDrawablePadding(Ui.dp(this, 2));
            t.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 8));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (filter == which) return;
                    filter = which;
                    paintFilters();
                    go();
                }
            });
            filterViews.add(t);
            bar.addView(t, new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1));
        }
        paintFilters();
        return bar;
    }

    private void paintFilters() {
        for (int i = 0; i < filterViews.size(); i++) {
            int color = i == filter ? PANEL : 0xFF9AA0A8;
            TextView t = filterViews.get(i);
            t.setTextColor(color);
            android.graphics.drawable.Drawable d = getResources().getDrawable(FILTER_ICONS[i]).mutate();
            d.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN));
            int s = Ui.dp(this, 20);
            d.setBounds(0, 0, s, s);
            t.setCompoundDrawables(null, d, null, null);
        }
    }

    // ---------- when ----------

    private void pickWhen() {
        new AlertDialog.Builder(this)
                .setItems(new String[]{"Leave now", "Leave at…", "Arrive by…"}, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, final int which) {
                        if (which == 0) {
                            whenMode = 0;
                            whenPill.setText("Leave: Now");
                            go();
                            return;
                        }
                        Calendar now = Calendar.getInstance();
                        new TimePickerDialog(PlanActivity.this, new TimePickerDialog.OnTimeSetListener() {
                            @Override public void onTimeSet(TimePicker v, int h, int m) {
                                whenMode = which;
                                whenHour = h;
                                whenMinute = m;
                                whenPill.setText(String.format(Locale.UK, "%s: %02d:%02d", which == 1 ? "Leave" : "Arrive", h, m));
                                go();
                            }
                        }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show();
                    }
                })
                .show();
    }

    // ---------- planning ----------

    private void go() {
        if (toName == null) return;
        final int my = ++generation;
        if (MY_LOCATION.equals(fromName) && fromValue == null) {
            if (!Loc.enabled(this)) {
                message("Location is off. Turn on GPS in Settings, or tap Start to choose where you're starting.");
                return;
            }
            loading("Finding where you are…");
            Loc.get(this, new Loc.Callback() {
                @Override public void done(Location l) {
                    if (isFinishing() || my != generation) return;
                    if (l == null) {
                        message("Couldn't get your location. Go near a window, or tap Start to type where you are.");
                        return;
                    }
                    plan(my, String.format(Locale.US, "%.6f,%.6f", l.getLatitude(), l.getLongitude()));
                }
            });
            return;
        }
        plan(my, fromValue != null ? fromValue : fromName);
    }

    private void plan(final int my, final String from) {
        resolvedFrom = from;
        final String to = toValue != null ? toValue : toName;
        String date = null, time = null;
        if (whenMode != 0) {
            Calendar c = Calendar.getInstance();
            Calendar target = (Calendar) c.clone();
            target.set(Calendar.HOUR_OF_DAY, whenHour);
            target.set(Calendar.MINUTE, whenMinute);
            if (target.before(c) && c.getTimeInMillis() - target.getTimeInMillis() > 30 * 60 * 1000) {
                target.add(Calendar.DAY_OF_MONTH, 1);  // a time earlier today means tomorrow
            }
            date = String.format(Locale.UK, "%04d%02d%02d", target.get(Calendar.YEAR),
                    target.get(Calendar.MONTH) + 1, target.get(Calendar.DAY_OF_MONTH));
            time = String.format(Locale.UK, "%02d%02d", whenHour, whenMinute);
        }
        final String fDate = date, fTime = time;
        final boolean arriveBy = whenMode == 2;
        final String modes = onlyMode != null ? onlyMode
                : filter == 2 ? "bus,walking"
                : filter == 3 ? "tube,dlr,overground,elizabeth-line,national-rail,tram,walking" : null;
        final String access = filter == 1 ? "StepFreeToPlatform" : null;
        loading("Finding routes…");
        walk = cycle = null;
        walkDone = cycleDone = onlyMode != null;
        new Thread(new Runnable() {
            @Override public void run() {
                Tfl.JourneyResult r = null;
                Exception err = null;
                try {
                    r = Tfl.journey(PlanActivity.this, from, to, fDate, fTime, arriveBy, modes, access);
                } catch (Exception e) {
                    err = e;
                }
                final Tfl.JourneyResult fr = r;
                final Exception fe = err;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (my != generation || isFinishing()) return;
                        if (fe != null) { error(fe); return; }
                        if (fr.fromOptions != null) choose("Starting from?", fr.fromOptions, true);
                        else if (fr.toOptions != null) choose("Going to?", fr.toOptions, false);
                        else if (fr.error != null) message(fr.error);
                        else {
                            show(fr.journeys);
                            if (onlyMode == null) loadActive(my, from, to, fDate, fTime, arriveBy);
                        }
                    }
                });
            }
        }).start();
    }

    /** Walk and cycle alternatives, fetched alongside once the places are pinned down. */
    private void loadActive(final int my, final String from, final String to, final String date, final String time, final boolean arriveBy) {
        for (final String mode : new String[]{"walking", "cycle"}) {
            new Thread(new Runnable() {
                @Override public void run() {
                    Tfl.Journey j = null;
                    try {
                        Tfl.JourneyResult r = Tfl.journey(PlanActivity.this, from, to, date, time, arriveBy, mode, null);
                        if (r.journeys.size() > 0) j = r.journeys.get(0);
                    } catch (Exception ignored) {
                    }
                    final Tfl.Journey fj = j;
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (my != generation || isFinishing()) return;
                            if (mode.equals("walking")) { walk = fj; walkDone = true; }
                            else { cycle = fj; cycleDone = true; }
                            fillActive();
                        }
                    });
                }
            }).start();
        }
    }

    private void choose(String title, List<Tfl.Option> unsorted, final boolean isFrom) {
        final List<Tfl.Option> opts = rank(unsorted, isFrom ? fromName : toName);
        if (opts.size() == 1) {
            pick(opts.get(0), isFrom);
            return;
        }
        String[] names = new String[opts.size()];
        for (int i = 0; i < names.length; i++) {
            Tfl.Option o = opts.get(i);
            String type = o.type.equals("StopPoint") ? "Stop / station" : o.type.equals("PointOfInterest") ? "Place"
                    : o.type.equals("Address") ? "Address" : o.type.equals("PostCode") ? "Postcode" : o.type;
            names[i] = titleCase(Tfl.cleanStation(o.name)) + (type.length() > 0 ? "  ·  " + type : "");
        }
        message("Pick a match to continue.");
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { pick(opts.get(which), isFrom); }
                })
                .show();
    }

    private void pick(Tfl.Option o, boolean isFrom) {
        String nice = shortName(o.name);
        if (isFrom) {
            fromName = nice;
            fromValue = o.value;
        } else if (placeKey != null) {
            Store.addPlace(this, placeKey, o.value);   // remember the exact match for next time
            toName = placeKey;
            toValue = o.value;
        } else {
            toName = nice;
            toValue = o.value;
        }
        showPlaces();
        go();
    }

    /** "Highgate (London), Highgate Station" -> "Highgate Station" */
    private static String shortName(String s) {
        String c = titleCase(Tfl.cleanStation(s));
        int comma = c.indexOf(", ");
        return comma > 0 && comma < c.length() - 2 ? c.substring(comma + 2) : c;
    }

    /** "CAMDEN ROAD" -> "Camden Road"; leaves mixed-case text alone. */
    private static String titleCase(String s) {
        StringBuilder out = new StringBuilder();
        for (String w : s.split(" ")) {
            if (out.length() > 0) out.append(' ');
            boolean shouty = w.length() > 2 && w.equals(w.toUpperCase(Locale.UK)) && !w.equals(w.toLowerCase(Locale.UK));
            out.append(shouty ? w.charAt(0) + w.substring(1).toLowerCase(Locale.UK) : w);
        }
        return out.toString();
    }

    /** Rank TfL's matches by what was typed: exact name, then prefix, all words, stations. */
    private static List<Tfl.Option> rank(List<Tfl.Option> opts, String typed) {
        final String q = typed == null ? "" : typed.trim().toLowerCase(Locale.UK);
        final String[] words = q.split("\\s+");
        final Map<Tfl.Option, Integer> score = new java.util.HashMap<>();
        for (int i = 0; i < opts.size(); i++) {
            Tfl.Option o = opts.get(i);
            String sn = shortName(o.name).toLowerCase(Locale.UK);
            int sc = 0;
            if (sn.equals(q) || sn.equals(q + " station")) sc += 100;
            if (sn.startsWith(q)) sc += 40;
            boolean all = true;
            for (String w : words) if (w.length() > 0 && !sn.contains(w)) all = false;
            if (all) sc += 30;
            if (sn.contains("station")) sc += 15;
            if ("StopPoint".equals(o.type)) sc += 5;
            score.put(o, sc * 100 - i);
        }
        List<Tfl.Option> sorted = new ArrayList<>(opts);
        java.util.Collections.sort(sorted, new java.util.Comparator<Tfl.Option>() {
            @Override public int compare(Tfl.Option a, Tfl.Option b) { return score.get(b) - score.get(a); }
        });
        return sorted;
    }

    // ---------- states ----------

    private void loading(String text) {
        body.removeAllViews();
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, Ui.dp(this, 40), 0, 0);
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleSmall);
        l.addView(pb);
        TextView t = Ui.text(this, text, 15, 0xFFFFFFFF, true);
        t.setPadding(Ui.dp(this, 10), 0, 0, 0);
        l.addView(t);
        body.addView(l);
    }

    private void message(String text) {
        body.removeAllViews();
        TextView t = Ui.text(this, text, 15, 0xFFFFFFFF, false);
        t.setPadding(Ui.dp(this, 6), Ui.dp(this, 24), Ui.dp(this, 6), 0);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        body.addView(t);
    }

    private void error(Exception e) {
        String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        message("Couldn't reach TfL. Check you have signal and tap refresh.\n\n" + m);
    }

    // ---------- results ----------

    private LinearLayout activeCard;
    private List<Tfl.Journey> shown = new ArrayList<>();

    private void show(List<Tfl.Journey> journeys) {
        if (!journeys.isEmpty() && journeys.get(0).minutes <= 1) {
            message("You're already at " + toName + ".");
            return;
        }
        shown = journeys;
        body.removeAllViews();
        if (onlyMode == null) {
            activeCard = new LinearLayout(this);
            activeCard.setBackground(Ui.round(this, 0xFFFFFFFF, 12));
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, Ui.dp(this, 62));
            al.bottomMargin = Ui.dp(this, 10);
            body.addView(activeCard, al);
            fillActive();
        }

        // group journeys that use the same lines, so "the 24" shows once with its next times
        Map<String, List<Tfl.Journey>> groups = new LinkedHashMap<>();
        for (Tfl.Journey j : journeys) {
            String key = signature(j);
            List<Tfl.Journey> g = groups.get(key);
            if (g == null) { g = new ArrayList<>(); groups.put(key, g); }
            g.add(j);
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(this, 0xFFFFFFFF, 12));
        TextView title = Ui.text(this, onlyMode == null ? "Suggested" : "walking".equals(onlyMode) ? "Walk" : "Cycle", 15, PANEL, true);
        title.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), 0, Ui.dp(this, 4));
        card.addView(title);
        boolean first = true;
        for (List<Tfl.Journey> g : groups.values()) {
            if (!first) {
                View d = new View(this);
                d.setBackgroundColor(Ui.DIVIDER);
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 1)));
                dl.leftMargin = Ui.dp(this, 14);
                card.addView(d, dl);
            }
            first = false;
            card.addView(routeRow(g));
        }
        body.addView(card);

        TextView note = Ui.text(this, "Times from TfL. Tap a route for each step.", 12, 0xFFB9CDE0, false);
        note.setGravity(Gravity.CENTER_HORIZONTAL);
        note.setPadding(0, Ui.dp(this, 10), 0, 0);
        body.addView(note);
    }

    private static String signature(Tfl.Journey j) {
        StringBuilder b = new StringBuilder();
        for (Tfl.Leg l : j.legs) {
            if ("walking".equals(l.mode)) continue;
            b.append(l.mode).append(':').append(l.lineName).append('>');
        }
        return b.length() == 0 ? "walk" : b.toString();
    }

    private View routeRow(final List<Tfl.Journey> group) {
        final Tfl.Journey j = group.get(0);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        row.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 12));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(legChain(j), new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout time = new LinearLayout(this);
        time.setGravity(Gravity.BOTTOM);
        TextView big = Ui.text(this, String.valueOf(j.minutes), 26, Ui.TEXT, true);
        time.addView(big);
        TextView unit = Ui.text(this, "min", 12, Ui.TEXT, true);
        unit.setPadding(Ui.dp(this, 2), 0, 0, Ui.dp(this, 4));
        time.addView(unit);
        top.addView(time);
        row.addView(top);

        // fare + next departures
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(0, Ui.dp(this, 4), 0, 0);
        if (j.farePence > 0) {
            TextView fare = Ui.text(this, Ui.money(j.farePence), 13, FARE_BLUE, true);
            fare.setPadding(0, 0, Ui.dp(this, 8), 0);
            bottom.addView(fare);
        }
        String when = departures(group);
        if (when.length() > 0) {
            bottom.addView(Ui.icon(this, R.drawable.ic_signal, 0xFF3FA34D, 13));
            TextView w = Ui.text(this, when, 13, Ui.SUB, false);
            w.setPadding(Ui.dp(this, 4), 0, 0, 0);
            w.setSingleLine(true);
            w.setEllipsize(TextUtils.TruncateAt.END);
            bottom.addView(w, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            TextView w = Ui.text(this, j.start + " – " + j.end, 13, Ui.SUB, false);
            bottom.addView(w);
        }
        row.addView(bottom);
        if (j.disrupted) {
            TextView d = Ui.text(this, "Disruption on this route", 12, Ui.AMBER, true);
            d.setPadding(0, Ui.dp(this, 3), 0, 0);
            row.addView(d);
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDetail(shown, shown.indexOf(j)); }
        });
        return row;
    }

    /** "in 7, 26, 47 min from Northwood Road" (or "at 14:05, 14:20 from …" when planning ahead). */
    private String departures(List<Tfl.Journey> group) {
        Tfl.Leg firstRide = null;
        for (Tfl.Leg l : group.get(0).legs) if (!"walking".equals(l.mode)) { firstRide = l; break; }
        if (firstRide == null) return "";
        List<String> times = new ArrayList<>();
        Calendar now = Calendar.getInstance();
        int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        for (Tfl.Journey j : group) {
            if (times.size() == 3) break;
            for (Tfl.Leg l : j.legs) {
                if ("walking".equals(l.mode)) continue;
                if (whenMode != 0) times.add(l.depTime);
                else {
                    int m = minutesOf(l.depTime);
                    if (m < 0) break;
                    int diff = m - nowMin;
                    if (diff < -720) diff += 1440;
                    times.add(String.valueOf(Math.max(0, diff)));
                }
                break;
            }
        }
        if (times.isEmpty()) return "";
        String list = TextUtils.join(", ", times);
        String from = firstRide.from == null ? "" : " from " + firstRide.from;
        return (whenMode != 0 ? "at " + list : "in " + list + " min") + from;
    }

    private static int minutesOf(String hhmm) {
        try {
            String[] p = hhmm.split(":");
            return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
        } catch (Exception e) {
            return -1;
        }
    }

    /** walk icon · bus chip · line chip … */
    private View legChain(Tfl.Journey j) {
        Flow f = new Flow(this);
        boolean first = true;
        for (Tfl.Leg l : j.legs) {
            boolean isWalk = "walking".equals(l.mode);
            if (isWalk && l.minutes <= 2 && j.legs.size() > 1) continue;   // skip tiny transfers
            if (!first) {
                TextView dot = Ui.text(this, "•", 12, 0xFFB0B5BC, true);
                dot.setPadding(Ui.dp(this, 1), Ui.dp(this, 3), Ui.dp(this, 1), 0);
                f.addView(dot);
            }
            first = false;
            if (isWalk) {
                ImageView w = Ui.icon(this, R.drawable.ic_walk, 0xFF6B7078, 22);
                f.addView(w);
            } else if ("cycle".equals(l.mode)) {
                ImageView c = new ImageView(this);
                c.setImageResource(R.drawable.ic_m_cycle);
                c.setBackground(oval(PANEL));
                int p = Ui.dp(this, 2);
                c.setPadding(p, p, p, p);
                c.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
                f.addView(c);
            } else if ("bus".equals(l.mode) || "coach".equals(l.mode)) {
                f.addView(busChip(l.lineName));
            } else {
                String name = l.lineName.length() > 0 ? l.lineName : l.mode;
                f.addView(Ui.chip(this, shortLine(name), Ui.lineColor(l.lineId, l.mode), Ui.modeIcon(l.mode)));
            }
        }
        return f;
    }

    /** Outlined red chip with a bus and the route number, like a bus blind. */
    private View busChip(String number) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = Ui.round(this, 0xFFFFFFFF, 5);
        g.setStroke(Ui.dp(this, 2), 0xFFE1251B);
        l.setBackground(g);
        l.setPadding(Ui.dp(this, 4), Ui.dp(this, 1), Ui.dp(this, 6), Ui.dp(this, 1));
        l.addView(Ui.icon(this, R.drawable.ic_bus, 0xFFE1251B, 14));
        TextView t = Ui.text(this, number, 13, Ui.TEXT, true);
        t.setPadding(Ui.dp(this, 3), 0, 0, 0);
        l.addView(t);
        return l;
    }

    private static String shortLine(String name) {
        return name.replace(" line", "").replace("London Overground", "Overground").replace("Hammersmith & City", "H&C")
                .replace("Waterloo & City", "W&C");
    }

    private GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    /** The Walk | Cycle card at the top. */
    private void fillActive() {
        if (activeCard == null) return;
        activeCard.removeAllViews();
        activeCard.addView(activeHalf(R.drawable.ic_m_walk, "Walk", walk, walkDone, 4.3), new LinearLayout.LayoutParams(0, -1, 1));
        View d = new View(this);
        d.setBackgroundColor(Ui.DIVIDER);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(Math.max(1, Ui.dp(this, 1)), -1);
        dl.topMargin = dl.bottomMargin = Ui.dp(this, 10);
        activeCard.addView(d, dl);
        activeCard.addView(activeHalf(R.drawable.ic_m_cycle, "Cycle", cycle, cycleDone, 6.0), new LinearLayout.LayoutParams(0, -1, 1));
    }

    private View activeHalf(int icon, String label, final Tfl.Journey j, boolean done, double calPerMin) {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        h.setBackground(Ui.pressable(this, 0x00000000, Ui.CARD_PRESSED, 12));
        ImageView i = new ImageView(this);
        i.setImageResource(icon);
        i.setBackground(oval(PANEL));
        int p = Ui.dp(this, 5);
        i.setPadding(p, p, p, p);
        h.addView(i, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(Ui.dp(this, 8), 0, 0, 0);
        String main1, sub;
        if (!done) { main1 = label; sub = "…"; }
        else if (j == null && "Walk".equals(label) && cycle != null && cycle.minutes * 3.2 <= 150) {
            // TfL won't plan walks much over 40 min; estimate from the cycle route instead
            int est = (int) Math.round(cycle.minutes * 3.2);
            main1 = "~" + est + " min";
            sub = label + " \u00B7 " + Math.round(est * calPerMin) + " cal";
        }
        else if (j == null) { main1 = label; sub = done && cycleDone ? "Too far" : "\u2026"; }
        else {
            main1 = j.minutes + " min";
            sub = label + " · " + Math.round(j.minutes * calPerMin) + " cal";
        }
        text.addView(Ui.text(this, main1, 16, Ui.TEXT, true));
        TextView s = Ui.text(this, sub, 12, Ui.SUB, false);
        s.setSingleLine(true);
        text.addView(s);
        h.addView(text);
        if (j != null) {
            h.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    List<Tfl.Journey> one = new ArrayList<>();
                    one.add(j);
                    openDetail(one, 0);
                }
            });
        }
        return h;
    }

    private void openDetail(List<Tfl.Journey> list, int index) {
        if (index < 0) return;
        JourneyActivity.journeys = list;
        JourneyActivity.toName = toName;
        JourneyActivity.toValue = toValue != null ? toValue : toName;
        Intent i = new Intent(this, JourneyActivity.class);
        i.putExtra("index", index);
        startActivity(i);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        generation++;
        main.removeCallbacksAndMessages(null);
    }
}
