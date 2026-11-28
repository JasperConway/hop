package com.jasper.hop;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Search-as-you-type sources:
 *  - stations: TfL StopPoint search (value = TfL's journey-planner id)
 *  - places:   Photon, OpenStreetMap search built for autocomplete (value = "lat,lon")
 *  - postcodes: postcodes.io (value = the postcode, which TfL understands)
 */
final class Suggest {
    static final class Item {
        String name, sub, value, kind;     // kind: station, place, postcode, mine, home, work, saved
        List<String> modes = new ArrayList<>();
    }

    static List<Item> stations(Context c, String q) throws Exception {
        String url = "https://api.tfl.gov.uk/StopPoint/Search/" + enc(q)
                + "?modes=tube,overground,elizabeth-line,dlr,tram,national-rail&maxResults=6";
        JSONObject d = new JSONObject(Net.get(c, url).body);
        JSONArray m = d.optJSONArray("matches");
        List<Item> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (m == null) return out;
        for (int i = 0; i < m.length() && out.size() < 4; i++) {
            JSONObject o = m.getJSONObject(i);
            String name = Tfl.cleanStation(o.optString("name")).replace(" Station", "");
            if (!seen.add(name.toLowerCase(Locale.UK))) continue;
            Item it = new Item();
            it.kind = "station";
            it.name = name;
            String ics = o.optString("icsId", "");
            it.value = ics.length() > 0 ? ics : o.optDouble("lat") + "," + o.optDouble("lon");
            JSONArray modes = o.optJSONArray("modes");
            if (modes != null) for (int j = 0; j < modes.length(); j++) it.modes.add(modes.optString(j));
            out.add(it);
        }
        return out;
    }

    static List<Item> places(Context c, String q, double nearLat, double nearLon) throws Exception {
        String url = String.format(Locale.US,
                "https://photon.komoot.io/api/?q=%s&limit=8&lang=en&lat=%.4f&lon=%.4f&bbox=-0.56,51.26,0.34,51.70",
                enc(q), nearLat, nearLon);
        JSONObject d = new JSONObject(Net.get(c, url).body);
        JSONArray f = d.optJSONArray("features");
        List<Item> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (f == null) return out;
        for (int i = 0; i < f.length() && out.size() < 5; i++) {
            JSONObject feat = f.getJSONObject(i);
            JSONObject p = feat.optJSONObject("properties");
            JSONArray xy = feat.optJSONObject("geometry") == null ? null
                    : feat.optJSONObject("geometry").optJSONArray("coordinates");
            if (p == null || xy == null) continue;
            String name = p.optString("name", "");
            String street = p.optString("street", "");
            String number = p.optString("housenumber", "");
            if (name.length() == 0) name = (number + " " + street).trim();
            if (name.length() == 0) continue;
            String area = first(p.optString("district", ""), p.optString("locality", ""), p.optString("city", ""));
            StringBuilder sub = new StringBuilder();
            if (street.length() > 0 && !street.equals(name)) sub.append(number.length() > 0 ? number + " " : "").append(street);
            if (area.length() > 0 && !area.equals(name)) {
                if (sub.length() > 0) sub.append(", ");
                sub.append(area);
            }
            if (sub.length() == 0) sub.append("London");
            String key = (name + "|" + sub).toLowerCase(Locale.UK);
            if (!seen.add(key)) continue;
            Item it = new Item();
            it.kind = "place";
            it.name = name;
            it.sub = sub.toString();
            it.value = String.format(Locale.US, "%.6f,%.6f", xy.optDouble(1), xy.optDouble(0));
            out.add(it);
        }
        return out;
    }

    static boolean looksLikePostcode(String q) {
        return q.trim().toUpperCase(Locale.UK).matches("^[A-Z]{1,2}[0-9][A-Z0-9]?( ?[0-9][A-Z]{0,2})?$");
    }

    static List<Item> postcodes(Context c, String q) throws Exception {
        String url = "https://api.postcodes.io/postcodes/" + enc(q.trim()) + "/autocomplete?limit=5";
        JSONObject d = new JSONObject(Net.get(c, url).body);
        JSONArray r = d.optJSONArray("result");
        List<Item> out = new ArrayList<>();
        if (r == null) return out;
        for (int i = 0; i < r.length(); i++) {
            Item it = new Item();
            it.kind = "postcode";
            it.name = r.optString(i);
            it.sub = "Postcode";
            it.value = it.name;
            out.add(it);
        }
        return out;
    }

    private static String first(String... s) {
        for (String x : s) if (x != null && x.length() > 0) return x;
        return "";
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s.trim(), "UTF-8").replace("+", "%20");
    }

    private Suggest() {}
}
