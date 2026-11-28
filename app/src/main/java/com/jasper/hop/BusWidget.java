package com.jasper.hop;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationManager;
import android.os.PowerManager;
import android.view.View;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Home-screen countdown: next buses, tubes and trains at your starred stops and stations (or the nearest ones if none are starred). */
public class BusWidget extends AppWidgetProvider {
    private static final String TICK = "com.jasper.hop.widget.TICK";
    private static final String REFRESH = "com.jasper.hop.widget.REFRESH";
    private static final String PREV = "com.jasper.hop.widget.PREV";
    private static final String NEXT = "com.jasper.hop.widget.NEXT";
    private static final long EVERY_MS = 60 * 1000;
    private static final int BUS_RED = 0xFFE1251B;

    private static final int[] ROW = {R.id.row1, R.id.row2, R.id.row3};
    private static final int[] BADGE = {R.id.badge1, R.id.badge2, R.id.badge3};
    private static final int[] BADGE_BG = {R.id.badgebg1, R.id.badgebg2, R.id.badgebg3};
    private static final int[] DEST = {R.id.dest1, R.id.dest2, R.id.dest3};
    private static final int[] NEXT_T = {R.id.next1, R.id.next2, R.id.next3};
    private static final int[] LATER = {R.id.later1, R.id.later2, R.id.later3};

    /** Call after the starred stops change so widgets pick it up straight away. */
    static void refreshAll(Context c) {
        Intent i = new Intent(c, BusWidget.class);
        i.setAction(TICK);
        c.sendBroadcast(i);
    }

    @Override public void onEnabled(Context c) { schedule(c); }

    @Override public void onDisabled(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.cancel(tickIntent(c));
    }

    @Override public void onDeleted(Context c, int[] ids) {
        SharedPreferences.Editor e = prefs(c).edit();
        for (int id : ids) e.remove("idx_" + id);
        e.apply();
    }

    @Override public void onUpdate(Context c, AppWidgetManager mgr, int[] ids) {
        schedule(c);
        work(c, ids, null);
    }

    @Override public void onReceive(Context c, Intent in) {
        String a = in.getAction();
        int id = in.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (Intent.ACTION_USER_PRESENT.equals(a) || Intent.ACTION_TIME_CHANGED.equals(a) || Intent.ACTION_TIMEZONE_CHANGED.equals(a)) {
            if (allIds(c).length == 0) return;
            schedule(c);
            work(c, allIds(c), null);
        } else if (TICK.equals(a)) {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isScreenOn()) return;   // nobody is looking; save data and battery
            work(c, allIds(c), null);
        } else if (REFRESH.equals(a) && id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            work(c, new int[]{id}, "Updating…");
        } else if ((PREV.equals(a) || NEXT.equals(a)) && id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            int idx = prefs(c).getInt("idx_" + id, 0) + (NEXT.equals(a) ? 1 : -1);
            prefs(c).edit().putInt("idx_" + id, idx).apply();
            work(c, new int[]{id}, "Loading…");
        } else {
            super.onReceive(c, in);
        }
    }

    // ---------- work ----------

    private void work(Context c, final int[] ids, String status) {
        if (ids.length == 0) return;
        final Context app = c.getApplicationContext();
        final AppWidgetManager mgr = AppWidgetManager.getInstance(app);
        RemoteViews quick = new RemoteViews(app.getPackageName(), R.layout.widget_bus);
        quick.setTextViewText(R.id.clock, clock(app));
        if (status != null) quick.setTextViewText(R.id.updated, status);
        for (int id : ids) mgr.partiallyUpdateAppWidget(id, quick);
        final PendingResult pr = goAsync();
        new Thread() {
            @Override public void run() {
                try {
                    List<Tfl.Stop> stops = stops(app);
                    for (int id : ids) {
                        try { mgr.updateAppWidget(id, build(app, id, stops)); } catch (Exception ignored) {}
                    }
                } finally {
                    pr.finish();
                }
            }
        }.start();
    }

    private static RemoteViews build(Context c, int id, List<Tfl.Stop> stops) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_bus);
        v.setTextViewText(R.id.clock, clock(c));
        v.setOnClickPendingIntent(R.id.refresh, action(c, REFRESH, id, 1));
        v.setOnClickPendingIntent(R.id.prev, action(c, PREV, id, 2));
        v.setOnClickPendingIntent(R.id.next, action(c, NEXT, id, 3));
        Intent home = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.head, PendingIntent.getActivity(c, id * 10 + 4, home, PendingIntent.FLAG_UPDATE_CURRENT));

        if (stops.isEmpty()) {
            v.setTextViewText(R.id.stop, "Live times");
            v.setTextViewText(R.id.sub, "Hop");
            v.setViewVisibility(R.id.prev, View.GONE);
            v.setViewVisibility(R.id.next, View.GONE);
            message(v, "Star a stop or station in Hop, or turn on location, to see live times here.");
            v.setOnClickPendingIntent(R.id.body, PendingIntent.getActivity(c, id * 10 + 5, home, PendingIntent.FLAG_UPDATE_CURRENT));
            return v;
        }

        int n = stops.size();
        int idx = ((prefs(c).getInt("idx_" + id, 0) % n) + n) % n;
        Tfl.Stop s = stops.get(idx);
        v.setTextViewText(R.id.stop, s.name);
        String sub = s.sub == null ? "" : s.sub;
        if (n > 1) sub = (sub.length() > 0 ? sub + "  ·  " : "") + (idx + 1) + " of " + n;
        v.setTextViewText(R.id.sub, sub);
        v.setViewVisibility(R.id.prev, n > 1 ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.next, n > 1 ? View.VISIBLE : View.GONE);
        v.setImageViewResource(R.id.icon, isRail(s.mode) ? R.drawable.ic_train : R.drawable.ic_bus);

        Intent open = new Intent(c, ArrivalsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        open.putExtra("id", s.id).putExtra("name", s.name).putExtra("sub", s.sub).putExtra("lines", s.lines);
        v.setOnClickPendingIntent(R.id.body, PendingIntent.getActivity(c, id * 10 + 6, open, PendingIntent.FLAG_UPDATE_CURRENT));

        List<Tfl.Arrival> arr;
        try {
            arr = Tfl.arrivals(c, s.id);
        } catch (Exception e) {
            message(v, "Can't reach TfL right now.\nTap refresh to try again.");
            return v;
        }
        if (arr.isEmpty()) {
            message(v, "Nothing due in the next 30 minutes.");
            v.setTextViewText(R.id.updated, updated(c));
            return v;
        }

        // buses: one row per route + destination; trains: one row per line + direction (or platform)
        boolean anyRail = false;
        Map<String, List<Tfl.Arrival>> groups = new LinkedHashMap<>();
        for (Tfl.Arrival a : arr) {
            boolean rail = !"bus".equals(a.mode);
            anyRail |= rail;
            String k = rail ? a.lineName + "|" + direction(a) : a.lineName + "|" + a.destination;
            List<Tfl.Arrival> g = groups.get(k);
            if (g == null) groups.put(k, g = new ArrayList<>());
            g.add(a);
        }
        if (s.mode == null) v.setImageViewResource(R.id.icon, anyRail ? R.drawable.ic_train : R.drawable.ic_bus);
        v.setViewVisibility(R.id.msg, View.GONE);
        int row = 0;
        for (List<Tfl.Arrival> g : groups.values()) {
            if (row >= ROW.length) break;
            Tfl.Arrival first = g.get(0);
            int bg = "bus".equals(first.mode) ? BUS_RED : Ui.lineColor(first.lineId, first.mode);
            v.setViewVisibility(ROW[row], View.VISIBLE);
            v.setTextViewText(BADGE[row], shortLine(first.lineName));
            v.setTextColor(BADGE[row], Ui.onColor(bg));
            v.setInt(BADGE_BG[row], "setColorFilter", bg);
            String dir = "bus".equals(first.mode) ? "" : direction(first);
            String dest = first.destination;
            v.setTextViewText(DEST[row], dir.length() > 0 && !dir.equals(dest) ? dir + "  \u00B7  " + dest : dest);
            v.setTextViewText(NEXT_T[row], mins(first.seconds));
            StringBuilder later = new StringBuilder();
            for (int i = 1; i < g.size() && i < 3; i++) {
                if (later.length() > 0) later.append(", ");
                later.append(Math.max(1, g.get(i).seconds / 60));
            }
            v.setTextViewText(LATER[row], later);
            row++;
        }
        for (; row < ROW.length; row++) v.setViewVisibility(ROW[row], View.GONE);
        v.setTextViewText(R.id.updated, updated(c));
        return v;
    }

    private static void message(RemoteViews v, String text) {
        v.setViewVisibility(R.id.msg, View.VISIBLE);
        v.setTextViewText(R.id.msg, text);
        for (int r : ROW) v.setViewVisibility(r, View.GONE);
        v.setTextViewText(R.id.updated, "");
    }

    private static boolean isRail(String mode) {
        return mode != null && !mode.equals("bus");
    }

    /** "Northbound - Platform 3" gives "Northbound"; "Platform 1" stays as "Platform 1". */
    private static String direction(Tfl.Arrival a) {
        String p = a.platform == null ? "" : a.platform.trim();
        if (p.toLowerCase(Locale.UK).contains("unknown") || p.equals("null")) return "";
        int dash = p.indexOf(" - ");
        if (dash > 0 && p.substring(0, dash).toLowerCase(Locale.UK).contains("bound")) return p.substring(0, dash);
        return p.startsWith("Platform ") ? "Plat " + p.substring(9) : p;
    }

    private static String shortLine(String name) {
        if (name == null) return "";
        if (name.equals("Hammersmith & City")) return "H&C";
        if (name.equals("Waterloo & City")) return "W&C";
        if (name.endsWith(" line")) return name.substring(0, name.length() - 5);
        return name;
    }

    private static String clock(Context c) {
        boolean h24 = android.text.format.DateFormat.is24HourFormat(c);
        return new SimpleDateFormat(h24 ? "HH:mm" : "h:mm", Locale.UK).format(new Date());
    }

    private static String mins(int seconds) {
        return seconds < 60 ? "Due" : (seconds / 60) + " min";
    }

    private static String updated(Context c) {
        return "Updated " + clock(c);
    }

    /** Starred stops; with none, the three closest bus stops to the last known location. */
    private static List<Tfl.Stop> stops(Context c) {
        List<Tfl.Stop> saved = Store.stops(c);
        if (!saved.isEmpty()) return saved;
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String p : lm.getAllProviders()) {
                Location l;
                try { l = lm.getLastKnownLocation(p); } catch (Exception e) { l = null; }
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
            if (best == null) return saved;
            double lat = best.getLatitude(), lon = best.getLongitude();
            List<Tfl.Stop> stations = new ArrayList<>();
            for (Tfl.Stop st : StopDb.nearby(c, lat, lon, "tube,overground,elizabeth-line,dlr,tram,national-rail", 1500, 12)) {
                if (st.station && stations.size() < 2) stations.add(st);
            }
            List<Tfl.Stop> buses = StopDb.nearby(c, lat, lon, "bus", 600, 2);
            List<Tfl.Stop> out = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                if (i < stations.size()) {
                    Tfl.Stop st = stations.get(i);
                    st.sub = "Nearby  \u00B7  " + StopDb.modeName(st.mode);
                    out.add(st);
                }
                if (i < buses.size()) {
                    Tfl.Stop st = buses.get(i);
                    st.sub = "Nearby" + (st.letter != null && st.letter.length() > 0 ? "  \u00B7  Stop " + st.letter : "  \u00B7  Bus");
                    out.add(st);
                }
            }
            return out;
        } catch (Exception e) {
            return saved;
        }
    }

    // ---------- plumbing ----------

    private static int[] allIds(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, BusWidget.class));
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("widget", Context.MODE_PRIVATE);
    }

    private static PendingIntent action(Context c, String action, int id, int k) {
        Intent i = new Intent(c, BusWidget.class);
        i.setAction(action);
        i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        return PendingIntent.getBroadcast(c, id * 10 + k, i, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, BusWidget.class);
        i.setAction(TICK);
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /**
     * On every minute boundary while the phone is awake, so the clock flips on time.
     * Non-wakeup alarm: it never wakes the phone on its own, and a missed tick fires as soon as the screen comes on.
     */
    private static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        long next = (System.currentTimeMillis() / EVERY_MS + 1) * EVERY_MS + 300;
        am.setRepeating(AlarmManager.RTC, next, EVERY_MS, tickIntent(c));
    }
}
