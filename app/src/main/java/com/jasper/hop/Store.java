package com.jasper.hop;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Saved places (for trips) and saved stops (for live times). */
final class Store {
    static final class Place {
        final String name, value;
        String address = "";     // shown under the name, e.g. "Baker Street, London"
        Place(String name, String value) { this.name = name; this.value = value; }
        Place(String name, String value, String address) { this(name, value); this.address = address == null ? "" : address; }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("hop", Context.MODE_PRIVATE);
    }

    static List<Place> places(Context c) {
        List<Place> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("places", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Place(o.getString("name"), o.getString("value"), o.optString("address")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Saves or replaces a place, keeping its spot in the list (and its address if none is given). */
    static void addPlace(Context c, String name, String value) { addPlace(c, name, value, null); }

    static void addPlace(Context c, String name, String value, String address) {
        List<Place> all = places(c);
        int at = -1;
        String keep = "";
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).name.equalsIgnoreCase(name)) { keep = all.get(i).address; all.remove(i); at = i; }
        }
        Place p = new Place(name, value, address != null ? address : keep);
        if (at >= 0) all.add(at, p); else all.add(p);
        savePlaces(c, all);
    }

    static void renamePlace(Context c, String from, String to) {
        List<Place> all = places(c);
        for (int i = 0; i < all.size(); i++) {
            Place p = all.get(i);
            if (p.name.equals(from)) all.set(i, new Place(to, p.value, p.address));
        }
        savePlaces(c, all);
    }

    // ---------- recent searches ----------

    static List<Place> recents(Context c) {
        List<Place> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("recents", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Place(o.getString("name"), o.optString("value", null), o.optString("address")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    static void addRecent(Context c, String name, String value, String address) {
        List<Place> all = recents(c);
        for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).name.equalsIgnoreCase(name)) all.remove(i);
        all.add(0, new Place(name, value, address));
        while (all.size() > 12) all.remove(all.size() - 1);
        JSONArray a = new JSONArray();
        try {
            for (Place p : all) {
                JSONObject o = new JSONObject().put("name", p.name).put("address", p.address);
                if (p.value != null) o.put("value", p.value);
                a.put(o);
            }
        } catch (Exception ignored) {}
        prefs(c).edit().putString("recents", a.toString()).apply();
    }

    static void removePlace(Context c, String name) {
        List<Place> all = places(c);
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).name.equals(name)) all.remove(i);
        }
        savePlaces(c, all);
    }

    private static void savePlaces(Context c, List<Place> all) {
        JSONArray a = new JSONArray();
        try {
            for (Place p : all) a.put(new JSONObject().put("name", p.name).put("value", p.value).put("address", p.address));
        } catch (Exception ignored) {}
        prefs(c).edit().putString("places", a.toString()).apply();
    }

    static List<Tfl.Stop> stops(Context c) {
        List<Tfl.Stop> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("stops", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Tfl.Stop s = new Tfl.Stop();
                s.id = o.getString("id");
                s.name = o.getString("name");
                s.sub = o.optString("sub");
                s.lines = o.optString("lines");
                out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static boolean hasStop(Context c, String id) {
        for (Tfl.Stop s : stops(c)) if (s.id.equals(id)) return true;
        return false;
    }

    static void toggleStop(Context c, Tfl.Stop stop) {
        List<Tfl.Stop> all = stops(c);
        boolean removed = false;
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id.equals(stop.id)) { all.remove(i); removed = true; }
        }
        if (!removed) all.add(stop);
        JSONArray a = new JSONArray();
        try {
            for (Tfl.Stop s : all) {
                a.put(new JSONObject().put("id", s.id).put("name", s.name)
                        .put("sub", s.sub == null ? "" : s.sub).put("lines", s.lines == null ? "" : s.lines));
            }
        } catch (Exception ignored) {}
        prefs(c).edit().putString("stops", a.toString()).apply();
        BusWidget.refreshAll(c);
    }

    // ---------- the second fixed place: Work, School, Uni... ----------

    /** The place is always stored under the key "Work"; this is what it's called on screen. */
    static String secondLabel(Context c) { return prefs(c).getString("secondLabel", MainActivity.WORK); }

    static void setSecondLabel(Context c, String label) { prefs(c).edit().putString("secondLabel", label).apply(); }

    static String display(Context c, String name) {
        return MainActivity.WORK.equals(name) ? secondLabel(c) : name;
    }

    private static boolean schoolish(String l) {
        String s = l.toLowerCase(java.util.Locale.UK);
        return s.contains("school") || s.contains("college") || s.equals("uni") || s.contains("university")
                || s.contains("sixth form") || s.contains("nursery") || s.contains("class");
    }

    static int secondIcon(Context c) {
        String l = secondLabel(c);
        if (l.equalsIgnoreCase("work") || l.equalsIgnoreCase("office")) return R.drawable.ic_work;
        return schoolish(l) ? R.drawable.ic_school : R.drawable.ic_place;
    }

    static int secondPin(Context c) {
        String l = secondLabel(c);
        if (l.equalsIgnoreCase("work") || l.equalsIgnoreCase("office")) return R.drawable.ic_pin_work;
        return schoolish(l) ? R.drawable.ic_pin_school : R.drawable.ic_pin;
    }

    /** "School" reads as "school" mid-sentence; a name like "Grandma's" stays as typed. */
    static String inSentence(Context c) {
        String l = secondLabel(c);
        for (String w : MainActivity.SECOND_OPTIONS) if (w.equals(l)) return l.toLowerCase(java.util.Locale.UK);
        return l;
    }

    private Store() {}
}
