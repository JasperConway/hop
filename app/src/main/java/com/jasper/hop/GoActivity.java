package com.jasper.hop;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** GO: one step at a time, following you on the map, with a buzz before your stop. */
public class GoActivity extends Activity implements LocationListener {
    private static final int WALK = 0, BOARD = 1, RIDE = 2, ARRIVE = 3;
    private static final int WALK_BLUE = 0xFF3D6FA6;

    /** One instruction. A bus/train leg becomes two: get on (BOARD) and ride (RIDE). */
    private static final class Step {
        final int kind;
        final Tfl.Leg leg;
        long end;               // when this step should be finished, worked out each tick
        Step(int kind, Tfl.Leg leg) { this.kind = kind; this.leg = leg; }
    }

    // The trip lives here so GO keeps going if you leave the screen and come back from the notification.
    private static Tfl.Journey journey;
    private static String destination;
    private static final List<Step> steps = new ArrayList<>();
    private static int current;
    private static long stepStarted, boardedAt;
    private static final Map<Tfl.Leg, List<Tfl.Arrival>> live = new HashMap<>();
    private static final Map<Tfl.Leg, Long> liveAt = new HashMap<>();
    private static final Set<Step> alerted = new HashSet<>();
    private static final Map<Step, Long> alarmAt = new HashMap<>();

    private final Handler main = new Handler(Looper.getMainLooper());
    private MapView map;
    private LinearLayout sheet;
    private FrameLayout tileBox;
    private TextView stepLabel, arriveLabel, title, detail, countdown, then, endButton;
    private ImageView prev, next;
    private Location me;
    private long lastFix;
    private boolean fitted, fetching;

    static void start(Activity from, Tfl.Journey j, String to,
                      Map<Tfl.Leg, List<Tfl.Arrival>> liveNow, Map<Tfl.Leg, Long> liveNowAt) {
        if (journey != j) {
            cancelAlarms(from);
            journey = j;
            destination = to;
            steps.clear();
            for (Tfl.Leg l : j.legs) {
                if (JourneyActivity.isWalk(l)) steps.add(new Step(WALK, l));
                else { steps.add(new Step(BOARD, l)); steps.add(new Step(RIDE, l)); }
            }
            steps.add(new Step(ARRIVE, null));
            current = 0;
            stepStarted = System.currentTimeMillis();
            boardedAt = 0;
            live.clear();
            liveAt.clear();
            alerted.clear();
            alarmAt.clear();
            if (liveNow != null) live.putAll(liveNow);
            if (liveNowAt != null) liveAt.putAll(liveNowAt);
        }
        from.startActivity(new Intent(from, GoActivity.class));
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            update();
            main.postDelayed(this, 5000);
        }
    };

    private final Runnable liveTick = new Runnable() {
        @Override public void run() {
            fetchLive();
            main.postDelayed(this, 30000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (journey == null || steps.isEmpty()) { finish(); return; }

        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        map = new MapView(this);
        map.setInteractive(false);
        JourneyActivity.drawOn(map, journey);
        root.addView(map, new FrameLayout.LayoutParams(-1, -1));

        sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(Ui.CARD);
        float r = dp(18);
        sb.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(sb);
        sheet.setPadding(dp(16), dp(12), dp(16), dp(12));
        root.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        LinearLayout hdr = new LinearLayout(this);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        stepLabel = Ui.text(this, "", 12, Ui.SUB, true);
        hdr.addView(stepLabel, new LinearLayout.LayoutParams(0, -2, 1));
        arriveLabel = Ui.text(this, "", 13, Ui.SUB, false);
        hdr.addView(arriveLabel);
        sheet.addView(hdr);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        tileBox = new FrameLayout(this);
        row.addView(tileBox, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, dp(8), 0);
        title = Ui.text(this, "", 19, Ui.TEXT, true);
        col.addView(title);
        detail = Ui.text(this, "", 14, Ui.SUB, false);
        detail.setPadding(0, dp(2), 0, 0);
        col.addView(detail);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        countdown = Ui.text(this, "", 13, Ui.TEXT, false);
        countdown.setGravity(Gravity.RIGHT);
        row.addView(countdown);
        sheet.addView(row);

        View div = new View(this);
        div.setBackgroundColor(Ui.DIVIDER);
        sheet.addView(div, new LinearLayout.LayoutParams(-1, 1));
        then = Ui.text(this, "", 14, Ui.SUB, false);
        then.setPadding(0, dp(8), 0, dp(10));
        then.setSingleLine(true);
        then.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sheet.addView(then);

        LinearLayout btns = new LinearLayout(this);
        btns.setGravity(Gravity.CENTER_VERTICAL);
        prev = roundButton(R.drawable.ic_chev_left, Ui.BG, Ui.TEXT, new View.OnClickListener() {
            @Override public void onClick(View v) { move(-1); }
        });
        btns.addView(prev, new LinearLayout.LayoutParams(dp(46), dp(46)));
        endButton = Ui.text(this, "End trip", 16, Ui.RED, true);
        endButton.setGravity(Gravity.CENTER);
        endButton.setBackground(Ui.pressable(this, Ui.BG, Ui.CARD_PRESSED, 23));
        endButton.setClickable(true);
        endButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { askEnd(); }
        });
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(0, dp(46), 1);
        ep.setMargins(dp(10), 0, dp(10), 0);
        btns.addView(endButton, ep);
        next = roundButton(R.drawable.ic_chev_right, Ui.ACCENT, 0xFFFFFFFF, new View.OnClickListener() {
            @Override public void onClick(View v) { move(1); }
        });
        btns.addView(next, new LinearLayout.LayoutParams(dp(46), dp(46)));
        sheet.addView(btns);

        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.LEFT);
        bl.setMargins(dp(8), dp(8), 0, 0);
        ImageView back = roundButton(R.drawable.ic_back, 0xF2FFFFFF, Ui.TEXT, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        root.addView(back, bl);
        setContentView(root);

        // keep the map's middle above the sheet, whatever height the sheet is
        root.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            int last = -1;
            @Override public void onGlobalLayout() {
                int h = sheet.getHeight() - dp(16);
                if (h == last || root.getHeight() == 0) return;
                last = h;
                map.setBottomCover(h);
                if (!fitted && me == null) map.fitRoute(dp(48));
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (journey == null) { finish(); return; }
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try { if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 3000, 5, this, Looper.getMainLooper()); }
            catch (Exception ignored) {}
        }
        main.post(tick);
        main.post(liveTick);
    }

    @Override protected void onPause() {
        super.onPause();
        try { ((LocationManager) getSystemService(Context.LOCATION_SERVICE)).removeUpdates(this); } catch (Exception ignored) {}
        main.removeCallbacks(tick);
        main.removeCallbacks(liveTick);
    }

    @Override public void onBackPressed() { finish(); }   // GO keeps running from the notification

    // ---------- location ----------

    @Override public void onLocationChanged(Location l) {
        if (me != null && "network".equals(l.getProvider()) && System.currentTimeMillis() - lastFix < 20000
                && "gps".equals(me.getProvider())) return;   // a fresh GPS fix beats a rough network one
        me = l;
        lastFix = System.currentTimeMillis();
        map.setMe(l.getLatitude(), l.getLongitude());
        Step s = steps.get(current);
        if (s.kind != RIDE || !fitted) {
            map.setZoom(16);
            map.animateTo(l.getLatitude(), l.getLongitude());
            fitted = true;
        }
        update();
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) {}
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) {}

    /** Metres from me to a point, or -1 if there's no recent fix. */
    private float metresTo(double lat, double lon) {
        if (me == null || lat == 0 || System.currentTimeMillis() - lastFix > 120000) return -1;
        float[] out = new float[1];
        Location.distanceBetween(me.getLatitude(), me.getLongitude(), lat, lon, out);
        return out[0];
    }

    // ---------- the steps ----------

    private void move(int by) {
        int to = Math.max(0, Math.min(steps.size() - 1, current + by));
        if (to == current) return;
        if (steps.get(current).kind == BOARD && to > current) boardedAt = System.currentTimeMillis();
        current = to;
        stepStarted = System.currentTimeMillis();
        update();
    }

    /** Works out timings from now, moves on when a step is clearly done, and redraws. */
    private void update() {
        if (journey == null || title == null) return;
        long now = System.currentTimeMillis();
        timings(now);
        Step s = steps.get(current);

        boolean done = false;
        if (s.kind == WALK) {
            float m = metresTo(s.leg.toLat, s.leg.toLon);
            boolean noGps = me == null || now - lastFix > 120000;
            done = (m >= 0 && m < 35) || (noGps && now > s.end + 60000);
        } else if (s.kind == BOARD) {
            done = now > s.end + 20000;
            if (done) boardedAt = s.end;
        } else if (s.kind == RIDE) {
            float m = metresTo(s.leg.toLat, s.leg.toLon);
            done = (m >= 0 && m < 90 && now > s.end - 4 * 60000) || now > s.end + 45000;
        }
        if (done && current < steps.size() - 1) {
            current++;
            stepStarted = now;
            timings(now);
            s = steps.get(current);
        }

        // buses run above ground: buzz by GPS as you get close, whatever the clock says
        if (s.kind == RIDE && !alerted.contains(s) && buzzOn(this)) {
            float m = metresTo(s.leg.toLat, s.leg.toLon);
            if (m >= 0 && m < 450) {
                alerted.add(s);
                cancelAlarm(this, steps.indexOf(s));
                GoAlarm.fire(this, JourneyActivity.nice(s.leg.to));
            }
        }
        scheduleAlarms(now);
        draw(s, now);
        ongoing(s, now);
    }

    /** Fills in each remaining step's end time, using live departures where we have them. */
    private void timings(long now) {
        long t = now;
        for (int i = current; i < steps.size(); i++) {
            Step s = steps.get(i);
            Tfl.Leg l = s.leg;
            switch (s.kind) {
                case WALK: {
                    if (i == current) {
                        float m = metresTo(l.toLat, l.toLon);
                        s.end = m >= 0 ? now + (long) (m / 1.3f * 1000) : Math.max(now, stepStarted + l.minutes * 60000L);
                    } else {
                        s.end = t + l.minutes * 60000L;
                    }
                    break;
                }
                case BOARD: {
                    long dep = JourneyActivity.millis(l.depIso);
                    long board = Math.max(t, dep);
                    List<Tfl.Arrival> a = live.get(l);
                    Long at = liveAt.get(l);
                    if (a != null && at != null) {
                        for (Tfl.Arrival x : a) {
                            long w = at + x.seconds * 1000L;
                            if (w >= t - 30000) { board = w; break; }
                        }
                    }
                    s.end = board;
                    break;
                }
                case RIDE: {
                    long ride = ride(l);
                    long from = i == current && boardedAt > 0 ? boardedAt : t;
                    s.end = Math.max(from + ride, i == current ? now : 0);
                    break;
                }
                default:
                    s.end = t;
            }
            t = s.end;
        }
    }

    static boolean buzzOn(Context c) {
        return c.getSharedPreferences("hop", Context.MODE_PRIVATE).getBoolean("goBuzz", true);
    }

    private static long ride(Tfl.Leg l) {
        long dep = JourneyActivity.millis(l.depIso), arr = JourneyActivity.millis(l.arrIso);
        return dep > 0 && arr > dep ? arr - dep : l.minutes * 60000L;
    }

    private void draw(Step s, long now) {
        Step last = steps.get(steps.size() - 1);
        stepLabel.setText(s.kind == ARRIVE ? "GO" : "STEP " + (current + 1) + " OF " + (steps.size() - 1));
        arriveLabel.setText(s.kind == ARRIVE ? "" : "Arrive " + JourneyActivity.clock(last.end));
        tileBox.removeAllViews();
        int color;
        int icon;
        if (s.kind == WALK) { color = WALK_BLUE; icon = R.drawable.ic_walk; }
        else if (s.kind == ARRIVE) { color = Ui.ACCENT; icon = R.drawable.ic_place; }
        else { color = Ui.lineColor(s.leg.lineId, s.leg.mode); icon = "bus".equals(s.leg.mode) ? R.drawable.ic_bus : R.drawable.ic_train; }
        tileBox.setBackground(Ui.round(this, color, 10));
        if (s.kind != ARRIVE && "bus".equals(s.leg.mode)) {
            TextView n = Ui.text(this, s.leg.lineName, 15, 0xFFFFFFFF, true);
            n.setGravity(Gravity.CENTER);
            tileBox.addView(n, new FrameLayout.LayoutParams(-1, -1));
        } else {
            tileBox.addView(Ui.icon(this, icon, Ui.onColor(color), 26), new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        }

        Tfl.Leg l = s.leg;
        long mins = Math.max(0, (s.end - now + 30000) / 60000);
        switch (s.kind) {
            case WALK: {
                Tfl.Leg nl = current + 1 < steps.size() ? steps.get(current + 1).leg : null;
                boolean lastWalk = steps.get(current + 1).kind == ARRIVE;
                String where = lastWalk ? destName() : JourneyActivity.nice(l.to);
                if (nl != null && "bus".equals(nl.mode) && nl.letter.length() > 0) where += " (stop " + nl.letter + ")";
                title.setText("Walk to " + where);
                float m = metresTo(l.toLat, l.toLon);
                String d = m >= 0 ? distance(m) + " to go" : l.minutes + " min walk";
                if (!lastWalk && nl != null) d += " · then get the " + lineName(nl);
                detail.setText(d);
                setCount(mins, "min");
                break;
            }
            case BOARD: {
                Tfl.Arrival pick = pick(l, s.end);
                title.setText("Get the " + lineName(l));
                StringBuilder d = new StringBuilder();
                String to = pick != null ? JourneyActivity.nice(pick.destination) : JourneyActivity.nice(l.direction);
                if (to.length() > 0) d.append("To ").append(to);
                String plat = pick == null ? "" : "bus".equals(l.mode) ? "" : JourneyActivity.platformOnly(pick.platform);
                if (plat.length() > 0) d.append(" · ").append(plat);
                if ("bus".equals(l.mode) && l.letter.length() > 0) d.append(" · stop ").append(l.letter);
                d.append(d.length() > 0 ? " · " : "").append(pick != null ? "leaves " : "due ").append(JourneyActivity.clock(s.end));
                detail.setText(d.toString());
                if (s.end - now < 60000) setCount(-1, "Due");
                else setCount(mins, "min");
                break;
            }
            case RIDE: {
                int n = Math.max(1, l.stopNames.size());
                title.setText("Get off at " + JourneyActivity.nice(l.to));
                detail.setText(n + (n == 1 ? " stop" : " stops") + " · about " + JourneyActivity.clock(s.end)
                        + (alerted.contains(s) || !buzzOn(this) ? "" : " · we'll buzz you before"));
                setCount(mins, "min");
                break;
            }
            default: {
                title.setText("You've arrived");
                detail.setText(destName().equals("your destination") ? "Trip done" : destName());
                countdown.setText("");
            }
        }
        if (current + 1 < steps.size()) {
            Step n = steps.get(current + 1);
            then.setText("Then: " + summary(n));
            then.setVisibility(View.VISIBLE);
        } else {
            then.setVisibility(View.GONE);
        }
        prev.setVisibility(current > 0 ? View.VISIBLE : View.INVISIBLE);
        next.setVisibility(current < steps.size() - 1 ? View.VISIBLE : View.INVISIBLE);
        endButton.setText(s.kind == ARRIVE ? "Done" : "End trip");
        endButton.setTextColor(s.kind == ARRIVE ? Ui.ACCENT_DARK : Ui.RED);
    }

    private void setCount(long mins, String unit) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        if (mins >= 0) {
            b.append(String.valueOf(mins));
            b.setSpan(new AbsoluteSizeSpan(30, true), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.append("\n").append(unit);
        } else {
            b.append(unit);
            b.setSpan(new AbsoluteSizeSpan(22, true), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        countdown.setText(b);
    }

    private String summary(Step s) {
        switch (s.kind) {
            case WALK: return "walk " + s.leg.minutes + " min to " + (steps.get(steps.indexOf(s) + 1).kind == ARRIVE ? destName() : JourneyActivity.nice(s.leg.to));
            case BOARD: return "get the " + lineName(s.leg) + " at " + JourneyActivity.clock(s.end);
            case RIDE: return "get off at " + JourneyActivity.nice(s.leg.to);
            default: return "arrive at " + JourneyActivity.clock(s.end);
        }
    }

    private static String lineName(Tfl.Leg l) {
        if ("bus".equals(l.mode)) return l.lineName + " bus";
        String n = l.lineName.length() > 0 ? l.lineName : "train";
        return "tube".equals(l.mode) || "elizabeth-line".equals(l.mode) || "overground".equals(l.mode) ? n + " line" : n;
    }

    private Tfl.Arrival pick(Tfl.Leg l, long board) {
        List<Tfl.Arrival> a = live.get(l);
        Long at = liveAt.get(l);
        if (a == null || at == null) return null;
        for (Tfl.Arrival x : a) if (at + x.seconds * 1000L == board) return x;
        return null;
    }

    private String destName() {
        String d = destination == null ? "" : destination.trim();
        if (d.length() == 0 || d.matches("^-?\\d+\\.\\d+,\\s*-?\\d+\\.\\d+$")) return "your destination";
        return JourneyActivity.nice(d);
    }

    private static String distance(float m) {
        if (m < 1000) return (Math.round(m / 10) * 10) + " m";
        return String.format(java.util.Locale.UK, "%.1f km", m / 1000);
    }

    // ---------- live times for the next train or bus ----------

    private void fetchLive() {
        if (fetching) return;
        Tfl.Leg target = null;
        for (int i = current; i < steps.size() && i <= current + 1; i++) {
            if (steps.get(i).kind == BOARD) { target = steps.get(i).leg; break; }
        }
        if (target == null || target.fromId.length() == 0) return;
        final Tfl.Leg l = target;
        fetching = true;
        new Thread(new Runnable() {
            @Override public void run() {
                List<Tfl.Arrival> a = null;
                try { a = Tfl.legDepartures(GoActivity.this, l); } catch (Throwable ignored) {}
                final List<Tfl.Arrival> got = a;
                final long at = System.currentTimeMillis();
                main.post(new Runnable() {
                    @Override public void run() {
                        fetching = false;
                        if (got != null && !got.isEmpty()) { live.put(l, got); liveAt.put(l, at); }
                        if (!isFinishing()) update();
                    }
                });
            }
        }).start();
    }

    // ---------- alarms and the notification ----------

    /** One alarm per ride, a minute or so before you get there, so it still works with the screen off. */
    private void scheduleAlarms(long now) {
        AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (!buzzOn(this)) {
            for (int i = 0; i < steps.size(); i++) cancelAlarm(this, i);
            alarmAt.clear();
            return;
        }
        for (int i = current; i < steps.size(); i++) {
            Step s = steps.get(i);
            if (s.kind != RIDE || alerted.contains(s)) continue;
            long when = s.end - ("bus".equals(s.leg.mode) ? 60000 : 75000);
            Long had = alarmAt.get(s);
            if (had != null && Math.abs(had - when) < 20000) continue;
            if (when <= now) when = now + 1000;
            Intent in = new Intent(this, GoAlarm.class).putExtra("stop", JourneyActivity.nice(s.leg.to));
            PendingIntent pi = PendingIntent.getBroadcast(this, 100 + i, in, PendingIntent.FLAG_UPDATE_CURRENT);
            am.set(AlarmManager.RTC_WAKEUP, when, pi);
            alarmAt.put(s, when);
            if (when <= now + 1000) alerted.add(s);
        }
    }

    private static void cancelAlarm(Context c, int i) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(PendingIntent.getBroadcast(c, 100 + i, new Intent(c, GoAlarm.class), PendingIntent.FLAG_UPDATE_CURRENT));
    }

    private static void cancelAlarms(Context c) {
        for (int i = 0; i < steps.size(); i++) cancelAlarm(c, i);
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(GoAlarm.ONGOING_ID);
    }

    private void ongoing(Step s, long now) {
        Intent open = new Intent(this, GoActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 2, open, PendingIntent.FLAG_UPDATE_CURRENT);
        String text = s.kind == ARRIVE ? "You've arrived" : title.getText() + " · " + Math.max(0, (s.end - now + 30000) / 60000) + " min";
        Notification n = new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_go)
                .setContentTitle("Hop GO")
                .setContentText(text)
                .setOngoing(s.kind != ARRIVE)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .build();
        ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(GoAlarm.ONGOING_ID, n);
    }

    private void askEnd() {
        if (steps.get(current).kind == ARRIVE) { end(); return; }
        new AlertDialog.Builder(this)
                .setTitle("End this trip?")
                .setMessage("Stops directions and the get-off buzz.")
                .setPositiveButton("End trip", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { end(); }
                })
                .setNegativeButton("Keep going", null)
                .show();
    }

    private void end() {
        cancelAlarms(this);
        journey = null;
        steps.clear();
        finish();
    }

    private ImageView roundButton(int res, int bg, int fg, View.OnClickListener l) {
        ImageView b = Ui.icon(this, res, fg, 46);
        int p = dp(10);
        b.setPadding(p, p, p, p);
        GradientDrawable n = new GradientDrawable();
        n.setShape(GradientDrawable.OVAL);
        n.setColor(bg);
        if (bg == 0xF2FFFFFF) n.setStroke(1, 0x33000000);
        b.setBackground(n);
        b.setClickable(true);
        b.setOnClickListener(l);
        return b;
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
