package com.jasper.hop;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Every London bus stop and station, shipped inside the app (assets/stops.db,
 * built by tools/build_db.py from TfL's StopPoint/Mode lists). Lets the map
 * and "near me" lists work instantly and without signal.
 */
final class StopDb {
    /** Bump when assets/stops.db is rebuilt so phones copy the new one. */
    private static final int VERSION = 1;
    private static SQLiteDatabase db;

    private static synchronized SQLiteDatabase db(Context c) throws Exception {
        if (db != null) return db;
        Context app = c.getApplicationContext();
        File f = app.getDatabasePath("stops.db");
        android.content.SharedPreferences p = app.getSharedPreferences("hop", Context.MODE_PRIVATE);
        if (!f.exists() || p.getInt("stopDbVersion", 0) != VERSION) {
            f.getParentFile().mkdirs();
            File tmp = new File(f.getPath() + ".tmp");
            InputStream in = app.getAssets().open("stops.db");
            OutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            } finally {
                in.close();
                out.close();
            }
            if (!tmp.renameTo(f)) throw new IllegalStateException("Couldn't install stop list");
            p.edit().putInt("stopDbVersion", VERSION).apply();
        }
        db = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        return db;
    }

    /** Stations within max(radius, 1500 m), plus bus stops within radius if withBus. */
    static List<Tfl.Stop> mapStops(Context c, double lat, double lon, int radius, boolean withBus) throws Exception {
        List<Tfl.Stop> out = query(c, lat, lon, Math.max(radius, 1500), "station = 1", null, 80);
        if (withBus) out.addAll(query(c, lat, lon, Math.min(radius, 1200), "station = 0", null, 450));
        return out;
    }

    /** Closest stops first. modes: null for all, or a comma list ("bus", "overground,elizabeth-line"). */
    static List<Tfl.Stop> nearby(Context c, double lat, double lon, String modes, int radius, int max) throws Exception {
        return query(c, lat, lon, radius, null, modes, max);
    }

    private static List<Tfl.Stop> query(Context c, double lat, double lon, int radius, String where, String modes, int max) throws Exception {
        double dLat = radius / 111320.0, dLon = radius / (111320.0 * Math.cos(Math.toRadians(lat)));
        StringBuilder sql = new StringBuilder("SELECT id, name, letter, towards, lines, line_ids, mode, station, lat, lon FROM stops"
                + " WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?");
        List<String> args = new ArrayList<>();
        args.add(String.valueOf(lat - dLat));
        args.add(String.valueOf(lat + dLat));
        args.add(String.valueOf(lon - dLon));
        args.add(String.valueOf(lon + dLon));
        if (where != null) sql.append(" AND ").append(where);
        if (modes != null) {
            String[] ms = modes.split(",");
            sql.append(" AND mode IN (");
            for (int i = 0; i < ms.length; i++) {
                sql.append(i == 0 ? "?" : ",?");
                args.add(ms[i].trim());
            }
            sql.append(")");
        }
        Cursor cur = db(c).rawQuery(sql.toString(), args.toArray(new String[0]));
        List<Tfl.Stop> out = new ArrayList<>();
        try {
            while (cur.moveToNext()) {
                Tfl.Stop s = new Tfl.Stop();
                s.id = cur.getString(0);
                s.name = Tfl.cleanStation(cur.getString(1));
                s.letter = cur.getString(2);
                String towards = cur.getString(3);
                s.lines = cur.getString(4);
                s.lineIds = cur.getString(5);
                s.mode = cur.getString(6);
                s.station = cur.getInt(7) == 1;
                s.lat = cur.getDouble(8);
                s.lon = cur.getDouble(9);
                s.distance = (int) Math.round(metres(lat, lon, s.lat, s.lon));
                if (s.distance > radius) continue;
                if (s.station) s.sub = modeName(s.mode);
                else s.sub = s.letter.length() > 0 ? "Stop " + s.letter : "Bus stop";
                if (towards != null && towards.length() > 0) s.sub += ", towards " + towards;
                out.add(s);
            }
        } finally {
            cur.close();
        }
        Collections.sort(out, new Comparator<Tfl.Stop>() {
            @Override public int compare(Tfl.Stop a, Tfl.Stop b) { return a.distance - b.distance; }
        });
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    static String modeName(String m) {
        if (m == null) return "";
        switch (m) {
            case "tube": return "Tube";
            case "overground": return "Overground";
            case "elizabeth-line": return "Elizabeth line";
            case "dlr": return "DLR";
            case "tram": return "Tram";
            case "national-rail": return "Rail";
            case "bus": return "Bus";
            default: return m;
        }
    }

    static double metres(double lat1, double lon1, double lat2, double lon2) {
        double x = Math.toRadians(lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2));
        double y = Math.toRadians(lat2 - lat1);
        return Math.sqrt(x * x + y * y) * 6371000;
    }

    private StopDb() {}
}
