package com.jasper.hop;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/** One journey: route map on top, then a sheet of steps with live departures. */
public class JourneyActivity extends Activity {
    static List<Tfl.Journey> journeys;
    static String toName, toValue;
    static Tfl.Journey mapJourney;            // for the full-screen map

    private static final TimeZone LONDON = TimeZone.getTimeZone("Europe/London");
    private static final int BOX = 0xFFF1F3F5, OUTLINE = 0xFFDDE1E6, WALK = 0xFF3D6FA6;

    private Tfl.Journey j;
    private final Handler main = new Handler();
    private MapView map;
    private ScrollView scroll;
    private LinearLayout sheet;
    private TextView leaveText, arriveText, totalMins, finalTime;
    private final Map<Tfl.Leg, Board> boards = new HashMap<>();
    private final Map<Tfl.Leg, List<Tfl.Arrival>> live = new HashMap<>();
    private final Map<Tfl.Leg, Long> liveAt = new HashMap<>();
    private boolean visible;
    private int mapH;

    /** The views that change when live times come in, for one bus/train leg. */
    private static final class Board {
        TextView title, sub, at, atSub, rideFrom, rideTo;
        ImageView liveIcon;
        LinearLayout deps;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            fetchLive();
            main.postDelayed(this, 30000);
        }
    };

    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            recompute();
            main.postDelayed(this, 15000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int index = getIntent().getIntExtra("index", 0);
        if (journeys == null || index >= journeys.size()) {
            finish();
            return;
        }
        j = journeys.get(index);

        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        map = new MapView(this);
        map.setInteractive(false);
        root.addView(map, new FrameLayout.LayoutParams(-1, -1));
        drawOn(map, j);

        int screen = getResources().getDisplayMetrics().heightPixels;
        mapH = Math.max(dp(150), (int) (screen * 0.40f));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        View spacer = new View(this);
        spacer.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                mapJourney = j;
                startActivity(new Intent(JourneyActivity.this, RouteMapActivity.class));
            }
        });
        col.addView(spacer, new LinearLayout.LayoutParams(-1, mapH));
        sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(Ui.BG);
        float r = dp(18);
        sb.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(sb);
        sheet.setPadding(dp(10), dp(12), dp(10), dp(24));
        col.addView(sheet, new LinearLayout.LayoutParams(-1, 0, 1));
        scroll.addView(col);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.LEFT);
        bl.setMargins(dp(8), dp(8), 0, 0);
        root.addView(floatButton(R.drawable.ic_back, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }), bl);
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(-2, dp(42), Gravity.TOP | Gravity.RIGHT);
        gl.setMargins(0, dp(7), dp(8), 0);
        root.addView(goButton(), gl);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.RIGHT);
        sl.setMargins(0, dp(8), dp(94), 0);
        root.addView(floatButton(R.drawable.ic_star, new View.OnClickListener() {
            @Override public void onClick(View v) { saveDestination(); }
        }), sl);
        setContentView(root);

        // once sized: only the part above the sheet is "map", so fit the route there
        root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() {
                if (root.getHeight() == 0) return;
                root.getViewTreeObserver().removeGlobalOnLayoutListener(this);
                map.setBottomCover(root.getHeight() - mapH + dp(14));
                map.fitRoute(dp(42));
            }
        });
        scroll.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            @Override public void onScrollChanged() {
                map.setTranslationY(-Math.min(scroll.getScrollY(), mapH) / 2f);
            }
        });

        build();
        Loc.get(this, new Loc.Callback() {
            @Override public void done(Location loc) {
                if (loc != null && !isFinishing()) map.setMe(loc.getLatitude(), loc.getLongitude());
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (j == null) return;
        visible = true;
        main.post(tick);
        main.post(clockTick);
    }

    @Override protected void onPause() {
        super.onPause();
        visible = false;
        main.removeCallbacks(tick);
        main.removeCallbacks(clockTick);
    }

    // ---------- map ----------

    /** Puts the journey's lines and flags on a map (also used by the full-screen map). */
    static void drawOn(MapView m, Tfl.Journey j) {
        List<MapView.RouteLine> lines = new ArrayList<>();
        List<double[]> dots = new ArrayList<>();
        for (Tfl.Leg l : j.legs) {
            double[] pts = l.path != null && l.path.length >= 4 ? l.path
                    : l.fromLat != 0 && l.toLat != 0 ? new double[]{l.fromLat, l.fromLon, l.toLat, l.toLon} : null;
            if (pts == null) continue;
            boolean walk = isWalk(l);
            int color = walk ? WALK : Ui.lineColor(l.lineId, l.mode);
            lines.add(new MapView.RouteLine(pts, color, walk));
            if (!walk) {
                dots.add(new double[]{pts[0], pts[1], color});
                dots.add(new double[]{pts[pts.length - 2], pts[pts.length - 1], color});
            }
        }
        double[] start = null, end = null;
        if (!lines.isEmpty()) {
            double[] f = lines.get(0).pts, e = lines.get(lines.size() - 1).pts;
            start = new double[]{f[0], f[1]};
            end = new double[]{e[e.length - 2], e[e.length - 1]};
            m.setCentre(f[0], f[1], false);
        }
        m.setRoute(lines, dots, start, end);
    }

    // ---------- the sheet ----------

    private void build() {
        sheet.removeAllViews();
        boards.clear();

        // summary: walk minutes, line badges, fare, total time
        LinearLayout sum = new LinearLayout(this);
        sum.setGravity(Gravity.CENTER_VERTICAL);
        sum.setPadding(dp(4), dp(2), dp(4), dp(10));
        int walkMins = 0;
        for (Tfl.Leg l : j.legs) if (isWalk(l)) walkMins += l.minutes;
        if (walkMins > 0) {
            sum.addView(Ui.icon(this, R.drawable.ic_walk, Ui.SUB, 18));
            TextView w = Ui.text(this, String.valueOf(walkMins), 15, Ui.SUB, true);
            w.setPadding(0, 0, dp(6), 0);
            sum.addView(w);
        }
        for (Tfl.Leg l : j.legs) {
            if (isWalk(l)) continue;
            View badge = badge(l, 22);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(22));
            lp.rightMargin = dp(4);
            sum.addView(badge, lp);
        }
        sum.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (j.farePence > 0) {
            TextView fare = Ui.text(this, Ui.money(j.farePence), 15, Ui.BLUE, true);
            fare.setPadding(dp(4), 0, dp(10), 0);
            sum.addView(fare);
        }
        sum.addView(Ui.icon(this, R.drawable.ic_signal, Ui.AMBER_ICON, 13));
        totalMins = Ui.text(this, "", 14, Ui.TEXT, false);
        totalMins.setPadding(dp(3), 0, 0, 0);
        sum.addView(totalMins);
        sheet.addView(sum);

        // leave / arrive
        LinearLayout when = card(false);
        leaveText = Ui.text(this, "", 16, Ui.TEXT, false);
        when.addView(leaveText, new LinearLayout.LayoutParams(0, -2, 1));
        when.addView(Ui.text(this, "Arrive ", 15, Ui.SUB, false));
        arriveText = Ui.text(this, j.end, 18, Ui.TEXT, true);
        when.addView(arriveText);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-1, -2);
        wl.bottomMargin = dp(12);
        sheet.addView(when, wl);

        // steps
        boolean first = true;
        for (int i = 0; i < j.legs.size(); i++) {
            Tfl.Leg l = j.legs.get(i);
            Tfl.Leg next = i + 1 < j.legs.size() ? j.legs.get(i + 1) : null;
            if (isWalk(l)) {
                if (!first) connector();
                sheet.addView(walkCard(l, next, i == j.legs.size() - 1));
            } else {
                if (!first) connector();
                sheet.addView(boardCard(l));
                connector();
                sheet.addView(rideCard(l));
            }
            first = false;
        }
        connector();
        sheet.addView(endCard());
        recompute();
    }

    private View walkCard(Tfl.Leg l, Tfl.Leg next, boolean last) {
        LinearLayout c = card(true);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(tile(WALK, R.drawable.ic_walk, null));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(12), 0, dp(6), 0);
        String where = last ? destName(l) : nice(l.to);
        mid.addView(Ui.text(this, "Walk to " + where, 16, Ui.TEXT, true));
        if (next != null && "bus".equals(next.mode) && next.letter.length() > 0) {
            mid.addView(Ui.text(this, "Stop " + next.letter, 13, Ui.SUB, false));
        }
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(bigMins(l.minutes));
        c.addView(row);

        if (l.steps.size() > 1 && l.minutes >= 2) {
            final LinearLayout steps = new LinearLayout(this);
            steps.setOrientation(LinearLayout.VERTICAL);
            steps.setVisibility(View.GONE);
            steps.setPadding(dp(40), 0, 0, dp(2));
            for (String s : l.steps) {
                TextView t = Ui.text(this, s, 13, Ui.SUB, false);
                t.setPadding(0, dp(4), 0, 0);
                steps.addView(t);
            }
            View dv = divider();
            ((LinearLayout.LayoutParams) dv.getLayoutParams()).topMargin = dp(12);
            c.addView(dv);
            final TextView toggle = Ui.text(this, "Directions", 14, Ui.SUB, false);
            final ImageView chev = Ui.icon(this, R.drawable.ic_chev_down, Ui.SUB, 20);
            LinearLayout tr = new LinearLayout(this);
            tr.setGravity(Gravity.CENTER_VERTICAL);
            tr.setPadding(dp(40), dp(10), 0, dp(2));
            tr.addView(toggle, new LinearLayout.LayoutParams(0, -2, 1));
            tr.addView(chev);
            tr.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean open = steps.getVisibility() != View.VISIBLE;
                    steps.setVisibility(open ? View.VISIBLE : View.GONE);
                    chev.setImageResource(open ? R.drawable.ic_chev_up : R.drawable.ic_chev_down);
                }
            });
            c.addView(tr);
            c.addView(steps);
        }
        return c;
    }

    private View boardCard(final Tfl.Leg l) {
        Board b = new Board();
        boards.put(l, b);
        boolean bus = "bus".equals(l.mode);
        int color = Ui.lineColor(l.lineId, l.mode);

        LinearLayout c = card(true);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(badge(l, 30));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(12), 0, dp(6), 0);
        b.title = Ui.text(this, lineTitle(l, null), 17, Ui.TEXT, true);
        mid.addView(b.title);
        b.sub = Ui.text(this, "", 13, Ui.SUB, false);
        mid.addView(b.sub);
        row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.RIGHT);
        LinearLayout atRow = new LinearLayout(this);
        atRow.setGravity(Gravity.BOTTOM);
        TextView atWord = Ui.text(this, "at ", 14, Ui.SUB, false);
        atRow.addView(atWord);
        b.at = Ui.text(this, l.depTime, 21, Ui.TEXT, true);
        atRow.addView(b.at);
        right.addView(atRow);
        LinearLayout subRow = new LinearLayout(this);
        subRow.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        b.liveIcon = Ui.icon(this, R.drawable.ic_signal, Ui.AMBER_ICON, 11);
        b.liveIcon.setVisibility(View.GONE);
        subRow.addView(b.liveIcon);
        b.atSub = Ui.text(this, "Scheduled", 12, Ui.SUB, false);
        b.atSub.setPadding(dp(3), 0, 0, 0);
        subRow.addView(b.atSub);
        right.addView(subRow);
        row.addView(right);
        c.addView(row);

        if (l.disruption != null && l.disruption.length() > 0) {
            TextView d = Ui.text(this, l.disruption, 13, Ui.AMBER, false);
            d.setPadding(0, dp(8), 0, 0);
            d.setMaxLines(4);
            d.setEllipsize(android.text.TextUtils.TruncateAt.END);
            c.addView(d);
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(this, BOX, 12));
        box.setPadding(dp(6), dp(6), dp(6), dp(6));
        b.deps = new LinearLayout(this);
        b.deps.setOrientation(LinearLayout.VERTICAL);
        TextView wait = Ui.text(this, "Checking live times…", 13, Ui.SUB, false);
        wait.setPadding(dp(8), dp(8), dp(8), dp(8));
        b.deps.addView(wait);
        box.addView(b.deps);
        if (l.fromId.length() > 0) {
            LinearLayout all = new LinearLayout(this);
            all.setGravity(Gravity.CENTER_VERTICAL);
            all.setPadding(dp(10), dp(10), dp(4), dp(8));
            all.setBackground(Ui.pressable(this, BOX, Ui.CARD_PRESSED, 10));
            all.addView(Ui.text(this, "All departures", 14, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            all.addView(Ui.icon(this, R.drawable.ic_chev_right, Ui.TEXT, 20));
            all.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Tfl.Stop s = new Tfl.Stop();
                    s.id = l.fromId;
                    s.name = nice(l.from);
                    s.sub = l.letter.length() > 0 ? "Stop " + l.letter : "";
                    s.lines = l.lineName;
                    ArrivalsActivity.open(JourneyActivity.this, s);
                }
            });
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2);
            al.topMargin = dp(4);
            box.addView(all, al);
        }
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(12);
        c.addView(box, bp);
        return c;
    }

    private View rideCard(final Tfl.Leg l) {
        Board b = boards.get(l);
        int color = Ui.lineColor(l.lineId, l.mode);
        LinearLayout c = card(true);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, dp(10));
        ImageView mi = new ImageView(this);
        mi.setImageResource(Ui.modeTile(l.mode));
        head.addView(mi, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView t = Ui.text(this, "Get off at " + nice(l.to), 16, Ui.TEXT, true);
        t.setPadding(dp(12), 0, 0, 0);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(head);
        c.addView(divider());

        LinearLayout tl = new LinearLayout(this);
        tl.setOrientation(LinearLayout.VERTICAL);
        tl.setPadding(0, dp(6), 0, 0);
        b.rideFrom = Ui.text(this, l.depTime, 15, Ui.SUB, true);
        tl.addView(railRow(Rail.TOP, color, Ui.text(this, nice(l.from), 16, Ui.TEXT, false), b.rideFrom));

        int n = Math.max(1, l.stopNames.size());
        final LinearLayout between = new LinearLayout(this);
        between.setOrientation(LinearLayout.VERTICAL);
        between.setVisibility(View.GONE);
        for (int i = 0; i + 1 < l.stopNames.size(); i++) {
            between.addView(railRow(Rail.SMALL, color, Ui.text(this, l.stopNames.get(i), 14, Ui.TEXT, false), null));
        }
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(12), dp(6), dp(8), dp(6));
        pill.setBackground(Ui.pressable(this, BOX, Ui.CARD_PRESSED, 10));
        pill.addView(Ui.text(this, n + (n == 1 ? " stop" : " stops"), 14, Ui.TEXT, false));
        final ImageView chev = Ui.icon(this, R.drawable.ic_chev_down, Ui.TEXT, 20);
        if (n > 1) {
            pill.addView(chev);
            pill.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean open = between.getVisibility() != View.VISIBLE;
                    between.setVisibility(open ? View.VISIBLE : View.GONE);
                    chev.setImageResource(open ? R.drawable.ic_chev_up : R.drawable.ic_chev_down);
                }
            });
        } else {
            pill.setPadding(dp(12), dp(6), dp(12), dp(6));
        }
        LinearLayout pillWrap = new LinearLayout(this);
        pillWrap.setGravity(Gravity.CENTER_VERTICAL);
        pillWrap.setPadding(0, dp(2), 0, dp(2));
        pillWrap.addView(pill);
        pillWrap.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        pillWrap.addView(bigMins(l.minutes));
        tl.addView(railRow(Rail.MID, color, pillWrap, null));
        tl.addView(between);
        b.rideTo = Ui.text(this, l.arrTime, 15, Ui.SUB, true);
        tl.addView(railRow(Rail.END, color, Ui.text(this, nice(l.to), 16, Ui.TEXT, false), b.rideTo));
        c.addView(tl);
        return c;
    }

    private View endCard() {
        LinearLayout c = card(false);
        c.addView(new Rail(this, Rail.GOAL, Ui.ACCENT), new LinearLayout.LayoutParams(dp(30), dp(30)));
        Tfl.Leg last = j.legs.isEmpty() ? null : j.legs.get(j.legs.size() - 1);
        TextView name = Ui.text(this, last == null ? "Destination" : destName(last), 17, Ui.TEXT, true);
        name.setPadding(dp(12), 0, dp(6), 0);
        c.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(Ui.icon(this, R.drawable.ic_signal, Ui.AMBER_ICON, 13));
        finalTime = Ui.text(this, j.end, 21, Ui.TEXT, true);
        finalTime.setPadding(dp(3), 0, 0, 0);
        c.addView(finalTime);
        return c;
    }

    // ---------- live times ----------

    private void fetchLive() {
        final List<Tfl.Leg> legs = new ArrayList<>();
        for (Tfl.Leg l : j.legs) if (!isWalk(l) && l.fromId.length() > 0) legs.add(l);
        if (legs.isEmpty()) { recompute(); return; }
        new Thread(new Runnable() {
            @Override public void run() {
                for (final Tfl.Leg l : legs) {
                    List<Tfl.Arrival> a;
                    try { a = Tfl.legDepartures(JourneyActivity.this, l); } catch (Throwable t) { a = null; }
                    final List<Tfl.Arrival> got = a;
                    final long at = System.currentTimeMillis();
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (isFinishing()) return;
                            if (got != null) { live.put(l, got); liveAt.put(l, at); }
                            else if (!live.containsKey(l)) live.put(l, new ArrayList<Tfl.Arrival>());
                            recompute();
                        }
                    });
                }
            }
        }).start();
    }

    /** Walks the journey from now: picks the first train you can make on each leg and works out arrival. */
    private void recompute() {
        if (j == null || leaveText == null) return;
        long now = System.currentTimeMillis();
        long start = millis(j.startIso);
        long t = Math.max(now, start);
        long t0 = t;
        boolean anyLive = false;
        for (Tfl.Leg l : j.legs) {
            Board b = boards.get(l);
            if (isWalk(l) || b == null) { t += l.minutes * 60000L; continue; }
            long dep = millis(l.depIso), arr = millis(l.arrIso);
            long ride = dep > 0 && arr > dep ? arr - dep : l.minutes * 60000L;
            List<Tfl.Arrival> a = live.get(l);
            Long fetched = liveAt.get(l);
            long board = Math.max(t, dep);
            b.deps.removeAllViews();
            if (a != null && !a.isEmpty() && fetched != null) {
                int chosen = -1;
                for (int i = 0; i < a.size(); i++) {
                    if (fetched + a.get(i).seconds * 1000L >= t - 30000) { chosen = i; break; }
                }
                if (chosen >= 0) {
                    board = fetched + a.get(chosen).seconds * 1000L;
                    anyLive = true;
                }
                int from = chosen < 0 ? 0 : Math.max(0, chosen - 1);
                int to = Math.min(a.size(), from + 4);
                for (int i = from; i < to; i++) {
                    Tfl.Arrival x = a.get(i);
                    b.deps.addView(depRow(x, fetched + x.seconds * 1000L, i == chosen, chosen < 0 || i < chosen));
                }
                Tfl.Arrival pick = a.get(chosen < 0 ? 0 : chosen);
                b.title.setText(lineTitle(l, pick));
                b.sub.setText(subLine(l, pick));
            } else {
                b.title.setText(lineTitle(l, null));
                b.sub.setText(subLine(l, null));
                if (a != null) {
                    TextView none = Ui.text(this, "No live times right now", 13, Ui.SUB, false);
                    none.setPadding(dp(8), dp(8), dp(8), dp(8));
                    b.deps.addView(none);
                } else {
                    TextView wait = Ui.text(this, "Checking live times…", 13, Ui.SUB, false);
                    wait.setPadding(dp(8), dp(8), dp(8), dp(8));
                    b.deps.addView(wait);
                }
            }
            boolean isLive = a != null && !a.isEmpty() && board != Math.max(t, dep);
            b.at.setText(clock(board));
            b.atSub.setText(isLive ? "Live" : "Scheduled");
            b.liveIcon.setVisibility(isLive ? View.VISIBLE : View.GONE);
            b.rideFrom.setText(clock(board));
            b.rideTo.setText(clock(board + ride));
            t = board + ride;
        }
        long diff = start - now;
        leaveText.setText(diff <= 60000 ? "Leave now" : diff < 3600000 ? "Leave in " + (diff / 60000) + " min" : "Leave at " + clock(start));
        String arrive = clock(t);
        arriveText.setText(arrive);
        finalTime.setText(arrive);
        int mins = (int) Math.round((t - t0) / 60000.0);
        SpannableStringBuilder s = new SpannableStringBuilder();
        s.append(String.valueOf(mins));
        s.setSpan(new AbsoluteSizeSpan(26, true), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.append(" min");
        totalMins.setText(s);
    }

    private View depRow(Tfl.Arrival x, long when, boolean mine, boolean missed) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(10), dp(9), dp(10), dp(9));
        if (mine) {
            GradientDrawable g = Ui.round(this, Ui.CARD, 10);
            g.setStroke(dp(1), OUTLINE);
            r.setBackground(g);
        }
        TextView d = Ui.text(this, nice(x.destination), 14, missed ? Ui.SUB : Ui.TEXT, mine);
        d.setSingleLine(true);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(d, new LinearLayout.LayoutParams(0, -2, 1));
        if (missed) {
            ImageView i = Ui.icon(this, R.drawable.ic_live, Ui.AMBER_ICON, 15);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(15), dp(15));
            ip.rightMargin = dp(4);
            r.addView(i, ip);
        }
        r.addView(Ui.text(this, clock(when), 15, missed ? Ui.SUB : Ui.TEXT, true));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(3);
        r.setLayoutParams(lp);
        return r;
    }

    private static String lineTitle(Tfl.Leg l, Tfl.Arrival a) {
        if ("bus".equals(l.mode)) return "Bus " + l.lineName;
        String name = l.lineName.length() > 0 ? l.lineName : "Train";
        String bound = a == null ? "" : bound(a.platform);
        return bound.length() > 0 ? name + " - " + bound : name;
    }

    private String subLine(Tfl.Leg l, Tfl.Arrival a) {
        StringBuilder s = new StringBuilder();
        if ("bus".equals(l.mode)) {
            s.append(l.letter.length() > 0 ? "Stop " + l.letter : nice(l.from));
            String to = a != null ? nice(a.destination) : nice(l.direction);
            if (to.length() > 0) s.append(" · to ").append(to);
            return s.toString();
        }
        s.append("From ").append(nice(l.from));
        String plat = a == null ? "" : platformOnly(a.platform);
        if (plat.length() > 0) s.append(" · ").append(plat);
        else if (a == null && l.direction != null && l.direction.length() > 0) s.append(" · to ").append(nice(l.direction));
        return s.toString();
    }

    /** "Southbound - Platform 6" -> "Southbound". */
    static String bound(String p) {
        if (p == null) return "";
        int i = p.indexOf(" - ");
        String b = i > 0 ? p.substring(0, i).trim() : "";
        return b.endsWith("bound") ? b : "";
    }

    /** "Southbound - Platform 6" -> "Platform 6"; "2" -> "Platform 2". */
    static String platformOnly(String p) {
        if (p == null || p.length() == 0) return "";
        int i = p.indexOf(" - ");
        String s = i > 0 ? p.substring(i + 3).trim() : p.trim();
        if (s.matches("\\d+[A-Za-z]?")) return "Platform " + s;
        return s.toLowerCase(Locale.UK).startsWith("platform") ? s : "";
    }

    // ---------- small pieces ----------

    private LinearLayout card(boolean vertical) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (!vertical) l.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = Ui.round(this, Ui.CARD, 14);
        l.setBackground(g);
        l.setPadding(dp(14), dp(14), dp(14), dp(14));
        return l;
    }

    private void connector() {
        View v = new View(this);
        v.setBackgroundColor(0xFFD3D7DC);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(7), dp(14));
        lp.leftMargin = dp(28);
        sheet.addView(v, lp);
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.DIVIDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, 1));
        return v;
    }

    private View tile(int color, int icon, String text) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.round(this, color, 6));
        if (text != null) {
            TextView t = Ui.text(this, text, 12, Ui.onColor(color), true);
            t.setGravity(Gravity.CENTER);
            f.addView(t, new FrameLayout.LayoutParams(-1, -1));
        } else {
            ImageView i = Ui.icon(this, icon, Ui.onColor(color), 20);
            f.addView(i, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        }
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
        return f;
    }

    /** Coloured square with a train icon, or a red bus pill with the route number. */
    private View badge(Tfl.Leg l, int sizeDp) {
        int color = Ui.lineColor(l.lineId, l.mode);
        if ("bus".equals(l.mode)) {
            TextView t = Ui.text(this, l.lineName, sizeDp > 24 ? 13 : 12, 0xFFFFFFFF, true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.round(this, color, 5));
            t.setPadding(dp(5), 0, dp(5), 0);
            t.setMinWidth(dp(sizeDp));
            t.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(sizeDp)));
            return t;
        }
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.round(this, color, sizeDp > 24 ? 6 : 4));
        int ic = (int) (sizeDp * 0.66f);
        f.addView(Ui.icon(this, R.drawable.ic_train, Ui.onColor(color), ic), new FrameLayout.LayoutParams(dp(ic), dp(ic), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return f;
    }

    private TextView bigMins(int m) {
        SpannableStringBuilder s = new SpannableStringBuilder(String.valueOf(m));
        s.setSpan(new AbsoluteSizeSpan(19, true), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.append(" min");
        TextView t = Ui.text(this, "", 12, Ui.TEXT, false);
        t.setText(s);
        return t;
    }

    private LinearLayout railRow(int kind, int color, View main, TextView right) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(kind == Rail.SMALL ? 30 : 40));
        r.addView(new Rail(this, kind, color), new LinearLayout.LayoutParams(dp(24), -1));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, -2, 1);
        mp.leftMargin = dp(12);
        r.addView(main, mp);
        if (right != null) r.addView(right);
        return r;
    }

    /** Big green GO pill: starts step-by-step mode for this journey. */
    private View goButton() {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(16), 0, dp(5), 0);
        GradientDrawable n = Ui.round(this, Ui.ACCENT, 21);
        n.setStroke(dp(2), Ui.ACCENT_DARK);
        GradientDrawable pr = Ui.round(this, Ui.ACCENT_DARK, 21);
        android.graphics.drawable.StateListDrawable st = new android.graphics.drawable.StateListDrawable();
        st.addState(new int[]{android.R.attr.state_pressed}, pr);
        st.addState(new int[]{}, n);
        b.setBackground(st);
        TextView t = Ui.text(this, "GO", 18, 0xFFFFFFFF, true);
        t.setPadding(0, 0, dp(8), 0);
        b.addView(t);
        ImageView a = Ui.icon(this, R.drawable.ic_go, Ui.ACCENT, 32);
        int p = dp(6);
        a.setPadding(p, p, p, p);
        GradientDrawable c = new GradientDrawable();
        c.setShape(GradientDrawable.OVAL);
        c.setColor(0xFFFFFFFF);
        a.setBackground(c);
        b.addView(a);
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                GoActivity.start(JourneyActivity.this, j, toName, live, liveAt);
            }
        });
        return b;
    }

    private ImageView floatButton(int res, View.OnClickListener l) {
        ImageView b = Ui.icon(this, res, Ui.TEXT, 40);
        int p = dp(9);
        b.setPadding(p, p, p, p);
        GradientDrawable n = new GradientDrawable();
        n.setShape(GradientDrawable.OVAL);
        n.setColor(0xF2FFFFFF);
        n.setStroke(1, 0x33000000);
        b.setBackground(n);
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    /** The vertical line beside a ride: open circle at the start, small dots for stops, filled circle at the end. */
    static final class Rail extends View {
        static final int TOP = 0, MID = 1, SMALL = 2, END = 3, GOAL = 4;
        private final int kind, color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;

        Rail(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            this.color = color;
            d = c.getResources().getDisplayMetrics().density;
        }

        @Override protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f, h = getHeight();
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            if (kind == GOAL) {
                p.setAlpha(70);
                c.drawCircle(x, y, Math.min(x, y), p);
                p.setAlpha(255);
                c.drawCircle(x, y, Math.min(x, y) * 0.52f, p);
                return;
            }
            float w = 2.5f * d;
            float top = kind == TOP ? y : 0, bottom = kind == END ? y : h;
            c.drawRect(x - w, top, x + w, bottom, p);
            if (kind == TOP) {
                c.drawCircle(x, y, 9 * d, p);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(x, y, 5 * d, p);
            } else if (kind == END) {
                c.drawCircle(x, y, 9.5f * d, p);
            } else if (kind == SMALL) {
                c.drawCircle(x, y, 6 * d, p);
            }
        }
    }

    // ---------- names and times ----------

    static boolean isWalk(Tfl.Leg l) { return "walking".equals(l.mode) || "cycle".equals(l.mode); }

    private String destName(Tfl.Leg last) {
        String d = toName == null ? "" : toName.trim();
        if (d.length() == 0 || d.matches("^-?\\d+\\.\\d+,\\s*-?\\d+\\.\\d+$")) return "destination";
        String n = nice(d);
        return n.equalsIgnoreCase(nice(last.from)) ? "destination" : n;
    }

    /** Tidies TfL place names: drops ", LONDON" and "Station", and un-shouts ALL CAPS addresses. */
    static String nice(String s) {
        if (s == null) return "";
        s = Tfl.cleanStation(s).replaceAll("(?i),\\s*london$", "").replaceAll(" Station$", "").trim();
        if (s.length() > 3 && s.equals(s.toUpperCase(Locale.UK)) && s.matches(".*[A-Z].*")) {
            StringBuilder b = new StringBuilder();
            boolean up = true;
            for (char ch : s.toLowerCase(Locale.UK).toCharArray()) {
                b.append(up ? Character.toUpperCase(ch) : ch);
                up = !Character.isLetter(ch) && ch != '\'';
            }
            s = b.toString();
        }
        return s;
    }

    static long millis(String iso) {
        if (iso == null || iso.length() < 19) return 0;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.UK);
            f.setTimeZone(LONDON);
            return f.parse(iso.substring(0, 19)).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    static String clock(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("HH:mm", Locale.UK);
        f.setTimeZone(LONDON);
        return f.format(new Date(ms));
    }

    private int dp(float v) { return Ui.dp(this, v); }

    private void saveDestination() {
        final EditText e = new EditText(this);
        e.setText(toName);
        e.setSelectAllOnFocus(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new AlertDialog.Builder(this)
                .setTitle("Save destination as")
                .setView(e)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String name = e.getText().toString().trim();
                        if (name.length() == 0 || toValue == null) return;
                        Store.addPlace(JourneyActivity.this, name, toValue);
                        Toast.makeText(JourneyActivity.this, "Saved \"" + name + "\"", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
