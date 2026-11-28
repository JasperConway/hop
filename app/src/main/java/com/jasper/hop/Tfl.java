package com.jasper.hop;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** TfL Unified API (api.tfl.gov.uk). No key needed for personal use. */
final class Tfl {
    private static final String BASE = "https://api.tfl.gov.uk";
    /** Optional free key from api-portal.tfl.gov.uk; raises the rate limit. */
    private static final String APP_KEY = "";

    // ---------- models ----------

    static final class Option {
        final String name, value, type;
        Option(String name, String value, String type) { this.name = name; this.value = value; this.type = type; }
    }

    static final class Leg {
        String mode, lineId, lineName, summary, from, to, depTime, arrTime, direction, platform, disruption;
        int minutes, stops;
        boolean disrupted;
        final List<String> steps = new ArrayList<>();
        String fromId = "", toId = "", letter = "", routeDir = "", depIso = "", arrIso = "";
        double fromLat, fromLon, toLat, toLon;
        final List<String> stopNames = new ArrayList<>();   // stops after boarding, last = where you get off
        double[] path;                                      // lat,lon,lat,lon...
    }

    static final class Journey {
        String start, end, startIso = "", endIso = "";
        int minutes, farePence = -1;
        boolean disrupted;
        final List<Leg> legs = new ArrayList<>();
    }

    static final class JourneyResult {
        final List<Journey> journeys = new ArrayList<>();
        List<Option> fromOptions, toOptions;  // non-null when TfL needs a choice
        String error;
    }

    static final class Stop {
        String id, name, sub, lines, mode;
        String letter = "";            // bus stop letter, e.g. "K"
        String lineIds;                // comma list of TfL line ids (bundled stops only)
        boolean station;               // tube / rail / DLR station rather than a bus stop
        double lat, lon;
        int distance = -1;
        /** Several stops with the same name (e.g. bus stops on each side of a road). */
        List<String> ids;
    }

    static final class Arrival {
        String lineId, lineName, mode, destination, platform, towards;
        String destId = "", direction = "";
        int seconds;
    }

    static final class LineStatus {
        String id, name, mode, status, reason;
        int severity;   // 10 = good service
    }

    // ---------- calls ----------

    /** time is "HHmm" or null for now; date "yyyyMMdd" or null; arriveBy flips timeIs. */
    /** modes: comma list like "bus,walking" or null for any; access: TfL accessibilityPreference or null. */
    static JourneyResult journey(Context c, String from, String to, String date, String time, boolean arriveBy,
                                 String modes, String access) throws Exception {
        StringBuilder url = new StringBuilder(BASE)
                .append("/Journey/JourneyResults/").append(enc(from)).append("/to/").append(enc(to))
                .append("?nationalSearch=false&journeyPreference=leasttime");
        if (modes != null) url.append("&mode=").append(modes);
        if (access != null) url.append("&accessibilityPreference=").append(access);
        if (time != null) {
            url.append("&time=").append(time).append("&timeIs=").append(arriveBy ? "Arriving" : "Departing");
            if (date != null) url.append("&date=").append(date);
        }
        Net.HttpResult r = Net.get(c, key(url.toString()));
        JourneyResult out = new JourneyResult();
        JSONObject d = r.body.startsWith("{") ? new JSONObject(r.body) : new JSONObject();

        if (r.code == 300) {
            out.fromOptions = options(d.optJSONObject("fromLocationDisambiguation"));
            out.toOptions = options(d.optJSONObject("toLocationDisambiguation"));
            if (out.fromOptions == null && out.toOptions == null) out.error = "TfL couldn't work out those places.";
            String fs = status(d.optJSONObject("fromLocationDisambiguation"));
            String ts = status(d.optJSONObject("toLocationDisambiguation"));
            if ("notidentified".equals(fs)) out.error = "Couldn't find \"" + from + "\".";
            else if ("notidentified".equals(ts)) out.error = "Couldn't find \"" + to + "\".";
            return out;
        }
        if (r.code != 200) {
            out.error = d.optString("message", "TfL error " + r.code);
            return out;
        }

        JSONArray js = d.optJSONArray("journeys");
        if (js == null || js.length() == 0) {
            out.error = "No routes found.";
            return out;
        }
        for (int i = 0; i < js.length(); i++) out.journeys.add(parseJourney(js.getJSONObject(i)));
        return out;
    }

    static List<Stop> searchStops(Context c, String q) throws Exception {
        String url = BASE + "/StopPoint/Search/" + enc(q)
                + "?modes=tube,bus,overground,elizabeth-line,dlr,tram,national-rail&maxResults=30";
        JSONObject d = new JSONObject(ok(Net.get(c, key(url))));
        JSONArray m = d.optJSONArray("matches");
        List<Stop> out = new ArrayList<>();
        if (m == null) return out;
        // merge same-name, same-mode results into one row
        java.util.Map<String, Stop> byKey = new java.util.HashMap<>();
        for (int i = 0; i < m.length(); i++) {
            JSONObject o = m.getJSONObject(i);
            String name = cleanStation(o.optString("name"));
            String sub = modesLabel(o.optJSONArray("modes"));
            String k = name + "|" + sub;
            Stop s = byKey.get(k);
            if (s == null) {
                s = new Stop();
                s.id = o.optString("id");
                s.name = name;
                s.sub = sub;
                s.ids = new ArrayList<>();
                byKey.put(k, s);
                out.add(s);
            }
            s.ids.add(o.optString("id"));
        }
        for (Stop s : out) {
            if (s.ids.size() > 1) s.sub = s.sub + "  \u00B7  " + s.ids.size() + " stops";
            else s.ids = null;
        }
        return out;
    }

    /** Full details (letter, direction, lines) for a few stops at once. */
    static List<Stop> byIds(Context c, List<String> ids) throws Exception {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < ids.size() && i < 20; i++) {
            if (b.length() > 0) b.append(',');
            b.append(enc(ids.get(i)));
        }
        String body = ok(Net.get(c, key(BASE + "/StopPoint/" + b)));
        JSONArray a = body.trim().startsWith("[") ? new JSONArray(body) : new JSONArray().put(new JSONObject(body));
        List<Stop> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            JSONArray lines = o.optJSONArray("lines");
            if (lines != null && lines.length() > 0) out.add(stop(o));
            else collectLeaves(o, out, 1);
        }
        return out;
    }

    static List<Stop> nearby(Context c, double lat, double lon) throws Exception {
        return nearby(c, lat, lon, null, 600);
    }

    /** mode: null for everything, or a TfL mode id like "bus", "tube", "overground". */
    static List<Stop> nearby(Context c, double lat, double lon, String mode, int radius) throws Exception {
        String url = BASE + "/StopPoint?lat=" + lat + "&lon=" + lon
                + "&stopTypes=NaptanPublicBusCoachTram,NaptanMetroStation,NaptanRailStation&radius=" + radius
                + "&returnLines=true" + (mode != null ? "&modes=" + mode : "");
        JSONObject d = new JSONObject(ok(Net.get(c, key(url))));
        JSONArray a = d.optJSONArray("stopPoints");
        List<Stop> out = new ArrayList<>();
        if (a == null) return out;
        for (int i = 0; i < a.length() && out.size() < 25; i++) out.add(stop(a.getJSONObject(i)));
        return out;
    }

    /**
     * Stops to draw on a map: bus stops within radius (only when zoomed in enough
     * to see them) plus stations within a wider circle.
     */
    static List<Stop> mapStops(Context c, double lat, double lon, int radius, boolean withBus) throws Exception {
        List<Stop> out = new ArrayList<>();
        int stationRadius = Math.max(radius, 1500);
        String st = BASE + "/StopPoint?lat=" + lat + "&lon=" + lon
                + "&stopTypes=NaptanMetroStation,NaptanRailStation&radius=" + stationRadius + "&returnLines=true";
        JSONArray a = new JSONObject(ok(Net.get(c, key(st)))).optJSONArray("stopPoints");
        if (a != null) {
            for (int i = 0; i < a.length() && out.size() < 40; i++) {
                Stop s = stop(a.getJSONObject(i));
                s.station = true;
                boolean dup = false;
                for (Stop o : out) {
                    if (o.name.equals(s.name) && Math.abs(o.lat - s.lat) < 0.003 && Math.abs(o.lon - s.lon) < 0.004) { dup = true; break; }
                }
                if (!dup) out.add(s);
            }
        }
        if (withBus) {
            String bus = BASE + "/StopPoint?lat=" + lat + "&lon=" + lon
                    + "&stopTypes=NaptanPublicBusCoachTram&radius=" + Math.min(radius, 1000) + "&returnLines=true&modes=bus";
            JSONArray b = new JSONObject(ok(Net.get(c, key(bus)))).optJSONArray("stopPoints");
            if (b != null) for (int i = 0; i < b.length() && i < 120; i++) out.add(stop(b.getJSONObject(i)));
        }
        return out;
    }

    /** Child stops of a stop area (e.g. a bus stop group with letters). */
    static List<Stop> children(Context c, String id) throws Exception {
        JSONObject d = new JSONObject(ok(Net.get(c, key(BASE + "/StopPoint/" + enc(id)))));
        List<Stop> out = new ArrayList<>();
        collectLeaves(d, out, 0);
        return out;
    }

    private static void collectLeaves(JSONObject o, List<Stop> out, int depth) {
        if (o == null) return;
        String type = o.optString("stopType");
        JSONArray lines = o.optJSONArray("lines");
        boolean isStop = type.startsWith("NaptanPublicBus")
                || type.equals("NaptanMetroStation") || type.equals("NaptanRailStation");
        if (depth > 0 && isStop && lines != null && lines.length() > 0) {
            out.add(stop(o));
            return;
        }
        JSONArray kids = o.optJSONArray("children");
        if (kids != null && depth < 4) {
            for (int i = 0; i < kids.length(); i++) collectLeaves(kids.optJSONObject(i), out, depth + 1);
        }
    }

    static List<Arrival> arrivals(Context c, String id) throws Exception {
        JSONArray a = new JSONArray(ok(Net.get(c, key(BASE + "/StopPoint/" + enc(id) + "/Arrivals"))));
        List<Arrival> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Arrival x = new Arrival();
            x.lineId = o.optString("lineId");
            x.lineName = o.optString("lineName");
            x.mode = o.optString("modeName");
            x.destination = cleanStation(o.optString("destinationName", o.optString("towards")));
            if (x.destination.length() == 0) x.destination = o.optString("towards");
            x.platform = o.optString("platformName");
            x.towards = o.optString("towards");
            if ("null".equals(x.towards)) x.towards = "";
            if ("null".equals(x.platform)) x.platform = "";
            x.seconds = o.optInt("timeToStation");
            x.destId = o.optString("destinationNaptanId", "");
            x.direction = o.optString("direction", "").toLowerCase(java.util.Locale.UK);
            if ("null".equals(x.destId)) x.destId = "";
            out.add(x);
        }
        Collections.sort(out, new Comparator<Arrival>() {
            @Override public int compare(Arrival l, Arrival r) { return l.seconds - r.seconds; }
        });
        return out;
    }

    static List<LineStatus> status(Context c) throws Exception {
        String url = BASE + "/Line/Mode/tube,elizabeth-line,overground,dlr,tram/Status";
        JSONArray a = new JSONArray(ok(Net.get(c, key(url))));
        List<LineStatus> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            LineStatus s = new LineStatus();
            s.id = o.optString("id");
            s.name = o.optString("name");
            s.mode = o.optString("modeName");
            JSONArray ls = o.optJSONArray("lineStatuses");
            s.severity = 10;
            s.status = "Good Service";
            StringBuilder reasons = new StringBuilder();
            if (ls != null) {
                StringBuilder names = new StringBuilder();
                int worst = 99;
                for (int j = 0; j < ls.length(); j++) {
                    JSONObject x = ls.getJSONObject(j);
                    int sev = x.optInt("statusSeverity", 10);
                    String desc = x.optString("statusSeverityDescription");
                    if (names.indexOf(desc) < 0) {
                        if (names.length() > 0) names.append(", ");
                        names.append(desc);
                    }
                    worst = Math.min(worst, sev);
                    String reason = x.optString("reason", "").trim();
                    if (reason.length() > 0 && !"null".equals(reason) && reasons.indexOf(reason) < 0) {
                        if (reasons.length() > 0) reasons.append("\n\n");
                        reasons.append(reason);
                    }
                }
                if (names.length() > 0) s.status = names.toString();
                if (worst != 99) s.severity = worst;
            }
            s.reason = reasons.toString();
            out.add(s);
        }
        Collections.sort(out, new Comparator<LineStatus>() {
            @Override public int compare(LineStatus l, LineStatus r) {
                boolean lg = l.severity >= 10, rg = r.severity >= 10;
                if (lg != rg) return lg ? 1 : -1;
                return l.name.compareToIgnoreCase(r.name);
            }
        });
        return out;
    }

    // ---------- parsing helpers ----------

    private static Journey parseJourney(JSONObject j) {
        Journey out = new Journey();
        out.start = hhmm(j.optString("startDateTime"));
        out.end = hhmm(j.optString("arrivalDateTime"));
        out.startIso = j.optString("startDateTime");
        out.endIso = j.optString("arrivalDateTime");
        out.minutes = j.optInt("duration");
        JSONObject fare = j.optJSONObject("fare");
        if (fare != null && fare.has("totalCost")) out.farePence = fare.optInt("totalCost", -1);
        JSONArray legs = j.optJSONArray("legs");
        if (legs != null) {
            for (int i = 0; i < legs.length(); i++) {
                Leg l = parseLeg(legs.optJSONObject(i));
                if (l.disrupted) out.disrupted = true;
                out.legs.add(l);
            }
        }
        return out;
    }

    private static Leg parseLeg(JSONObject o) {
        Leg l = new Leg();
        JSONObject mode = o.optJSONObject("mode");
        l.mode = mode == null ? "" : mode.optString("id");
        l.minutes = o.optInt("duration");
        JSONObject ins = o.optJSONObject("instruction");
        l.summary = ins == null ? "" : ins.optString("summary");
        l.from = name(o.optJSONObject("departurePoint"));
        l.to = name(o.optJSONObject("arrivalPoint"));
        JSONObject dep = o.optJSONObject("departurePoint");
        l.platform = dep == null ? "" : dep.optString("platformName", "");
        l.depIso = o.optString("departureTime");
        l.arrIso = o.optString("arrivalTime");
        if (dep != null) {
            l.fromId = clean(dep.optString("naptanId", ""));
            // buses: the group id (490G...) has no arrivals; the stop on the right side of the road does
            String one = clean(dep.optString("individualStopId", ""));
            if ("bus".equals(l.mode) && one.length() > 0) l.fromId = one;
            l.letter = clean(dep.optString("stopLetter", ""));
            l.fromLat = dep.optDouble("lat", 0);
            l.fromLon = dep.optDouble("lon", 0);
        }
        JSONObject arr = o.optJSONObject("arrivalPoint");
        if (arr != null) {
            l.toId = clean(arr.optString("naptanId", ""));
            l.toLat = arr.optDouble("lat", 0);
            l.toLon = arr.optDouble("lon", 0);
        }
        l.depTime = hhmm(o.optString("departureTime"));
        l.arrTime = hhmm(o.optString("arrivalTime"));
        l.disrupted = o.optBoolean("isDisrupted");
        JSONArray ro = o.optJSONArray("routeOptions");
        if (ro != null && ro.length() > 0) {
            JSONObject r = ro.optJSONObject(0);
            l.lineName = r.optString("name");
            JSONObject li = r.optJSONObject("lineIdentifier");
            l.lineId = li == null ? "" : li.optString("id");
            JSONArray dirs = r.optJSONArray("directions");
            l.direction = dirs != null && dirs.length() > 0 ? cleanStation(dirs.optString(0)) : "";
            l.routeDir = r.optString("direction", "").toLowerCase(java.util.Locale.UK);
        } else {
            l.lineName = "";
            l.lineId = "";
            l.direction = "";
        }
        JSONObject path = o.optJSONObject("path");
        JSONArray sp = path == null ? null : path.optJSONArray("stopPoints");
        l.stops = sp == null ? 0 : sp.length();
        if (sp != null) for (int i = 0; i < sp.length(); i++) l.stopNames.add(cleanStation(sp.optJSONObject(i).optString("name")));
        String ls = path == null ? "" : path.optString("lineString", "");
        if (ls.startsWith("[")) {
            try {
                JSONArray pts = new JSONArray(ls);
                l.path = new double[pts.length() * 2];
                for (int i = 0; i < pts.length(); i++) {
                    JSONArray pt = pts.getJSONArray(i);
                    l.path[i * 2] = pt.getDouble(0);
                    l.path[i * 2 + 1] = pt.getDouble(1);
                }
            } catch (Exception e) {
                l.path = null;
            }
        }
        JSONArray dis = o.optJSONArray("disruptions");
        if (dis != null && dis.length() > 0) {
            String d = dis.optJSONObject(0).optString("description", "");
            l.disruption = d.trim();
        }
        if (ins != null && "walking".equals(l.mode)) {
            JSONArray steps = ins.optJSONArray("steps");
            if (steps != null) {
                for (int i = 0; i < steps.length(); i++) {
                    JSONObject s = steps.optJSONObject(i);
                    String head = s.optString("descriptionHeading", "").trim();
                    String desc = s.optString("description", "").trim();
                    String line = (head + " " + desc).trim();
                    if (line.length() > 0) l.steps.add(line.substring(0, 1).toUpperCase() + line.substring(1));
                }
            }
        }
        return l;
    }

    private static Stop stop(JSONObject p) {
        Stop s = new Stop();
        s.id = p.optString("naptanId", p.optString("id"));
        s.name = cleanStation(p.optString("commonName"));
        String letter = p.optString("stopLetter", "");
        if ("null".equals(letter)) letter = "";
        if (letter.length() > 0 && letter.length() <= 3 && !letter.startsWith("->")) s.letter = letter;
        s.sub = letter.length() > 0 && !letter.startsWith("->") ? "Stop " + letter : modesLabel(p.optJSONArray("modes"));
        JSONArray props = p.optJSONArray("additionalProperties");
        if (props != null) {
            for (int i = 0; i < props.length(); i++) {
                JSONObject x = props.optJSONObject(i);
                if (x != null && "Towards".equals(x.optString("key")) && x.optString("value").length() > 0) {
                    s.sub = s.sub + ", towards " + x.optString("value").replace(" Or ", " / ");
                    break;
                }
            }
        }
        JSONArray lines = p.optJSONArray("lines");
        if (lines != null && lines.length() > 0) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < lines.length() && i < 10; i++) {
                if (b.length() > 0) b.append("  ");
                b.append(lines.optJSONObject(i).optString("name"));
            }
            s.lines = b.toString();
        }
        if (p.has("distance")) s.distance = (int) Math.round(p.optDouble("distance"));
        s.lat = p.optDouble("lat", 0);
        s.lon = p.optDouble("lon", 0);
        JSONArray modes = p.optJSONArray("modes");
        String type = p.optString("stopType");
        s.station = type.equals("NaptanMetroStation") || type.equals("NaptanRailStation");
        s.mode = modes != null && modes.length() > 0 ? modes.optString(0) : "";
        if (s.station && modes != null) {
            // a station's mode list often starts with "bus"; prefer the rail mode
            String[] pref = {"tube", "elizabeth-line", "overground", "dlr", "tram", "national-rail"};
            outer:
            for (String want : pref) {
                for (int i = 0; i < modes.length(); i++) {
                    if (want.equals(modes.optString(i))) { s.mode = want; break outer; }
                }
            }
        }
        return s;
    }

    private static List<Option> options(JSONObject dis) {
        if (dis == null || !"list".equals(dis.optString("matchStatus"))) return null;
        JSONArray a = dis.optJSONArray("disambiguationOptions");
        if (a == null || a.length() == 0) return null;
        List<Option> out = new ArrayList<>();
        for (int i = 0; i < a.length() && out.size() < 15; i++) {
            JSONObject o = a.optJSONObject(i);
            JSONObject p = o.optJSONObject("place");
            String nm = p == null ? o.optString("parameterValue") : p.optString("commonName");
            out.add(new Option(nm, o.optString("parameterValue"), p == null ? "" : p.optString("placeType")));
        }
        return out;
    }

    private static String status(JSONObject dis) {
        return dis == null ? null : dis.optString("matchStatus");
    }

    private static String name(JSONObject p) {
        return p == null ? "" : cleanStation(p.optString("commonName")).replaceFirst("^\\.", "");
    }

    static String cleanStation(String s) {
        if (s == null || "null".equals(s)) return "";
        return s.replace(" Underground Station", "")
                .replace(" DLR Station", "")
                .replace(" Rail Station", "")
                .replace(" (London)", "")
                .trim();
    }

    private static String modesLabel(JSONArray modes) {
        if (modes == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < modes.length(); i++) {
            String m = modes.optString(i);
            String nice = m.equals("tube") ? "Tube" : m.equals("bus") ? "Bus"
                    : m.equals("overground") ? "Overground" : m.equals("elizabeth-line") ? "Elizabeth line"
                    : m.equals("dlr") ? "DLR" : m.equals("tram") ? "Tram" : m.equals("national-rail") ? "Rail" : null;
            if (nice == null) continue;
            if (b.length() > 0) b.append(", ");
            b.append(nice);
        }
        return b.toString();
    }

    private static String clean(String s) { return s == null || "null".equals(s) ? "" : s; }

    // ---------- live departures for one leg of a journey ----------

    /** Next trains/buses for this leg that actually stop where you get off, soonest first. */
    static List<Arrival> legDepartures(Context c, Leg l) throws Exception {
        List<Arrival> out = new ArrayList<>();
        if (l.fromId.length() == 0 || l.lineId == null || l.lineId.length() == 0) return out;
        JSONArray a = new JSONArray(ok(Net.get(c, key(BASE + "/Line/" + enc(l.lineId) + "/Arrivals/" + enc(l.fromId)))));
        List<List<String>> routes = "bus".equals(l.mode) ? null : routes(c, l.lineId, l.routeDir);
        boolean known = routes != null && covers(routes, l.fromId, l.toId);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Arrival x = new Arrival();
            x.lineId = o.optString("lineId");
            x.lineName = o.optString("lineName");
            x.mode = o.optString("modeName");
            x.destination = cleanStation(o.optString("destinationName", ""));
            if (x.destination.length() == 0 || "null".equals(x.destination)) x.destination = cleanStation(o.optString("towards", ""));
            x.platform = clean(o.optString("platformName", ""));
            x.towards = clean(o.optString("towards", ""));
            x.destId = clean(o.optString("destinationNaptanId", ""));
            x.direction = clean(o.optString("direction", "")).toLowerCase(java.util.Locale.UK);
            x.seconds = o.optInt("timeToStation");
            if (!"bus".equals(l.mode)) {
                if (known && x.destId.length() > 0) {
                    if (!passes(routes, l.fromId, l.toId, x.destId)) continue;
                } else if (l.routeDir.length() > 0 && x.direction.length() > 0 && !l.routeDir.equals(x.direction)) {
                    continue;
                }
            }
            out.add(x);
        }
        Collections.sort(out, new Comparator<Arrival>() {
            @Override public int compare(Arrival p, Arrival q) { return p.seconds - q.seconds; }
        });
        return out;
    }

    /** True if some branch of the line goes from -> stop -> ... -> dest (dest may be the stop itself). */
    private static boolean passes(List<List<String>> routes, String from, String stop, String dest) {
        for (List<String> r : routes) {
            int f = r.indexOf(from), s = r.indexOf(stop), d = r.lastIndexOf(dest);
            if (f >= 0 && s > f && d >= s) return true;
        }
        return false;
    }

    private static boolean covers(List<List<String>> routes, String from, String stop) {
        for (List<String> r : routes) {
            int f = r.indexOf(from), s = r.indexOf(stop);
            if (f >= 0 && s > f) return true;
        }
        return false;
    }

    /** The line's branches as ordered station ids, cached on disk for a week. */
    private static List<List<String>> routes(Context c, String lineId, String dir) {
        if (dir == null || !(dir.equals("inbound") || dir.equals("outbound"))) return null;
        java.io.File f = new java.io.File(c.getFilesDir(), "seq-" + lineId.replaceAll("[^a-z0-9-]", "") + "-" + dir + ".json");
        String body = null;
        try {
            if (f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000) {
                body = new String(readAll(new java.io.FileInputStream(f)), "UTF-8");
            } else {
                JSONObject d = new JSONObject(ok(Net.get(c, key(BASE + "/Line/" + enc(lineId) + "/Route/Sequence/" + dir + "?excludeCrowding=true"))));
                JSONArray olr = d.optJSONArray("orderedLineRoutes");
                JSONArray slim = new JSONArray();
                if (olr != null) for (int i = 0; i < olr.length(); i++) slim.put(olr.getJSONObject(i).optJSONArray("naptanIds"));
                body = slim.toString();
                java.io.FileOutputStream os = new java.io.FileOutputStream(f);
                os.write(body.getBytes("UTF-8"));
                os.close();
            }
            JSONArray all = new JSONArray(body);
            List<List<String>> out = new ArrayList<>();
            for (int i = 0; i < all.length(); i++) {
                JSONArray ids = all.optJSONArray(i);
                if (ids == null) continue;
                List<String> r = new ArrayList<>();
                for (int k = 0; k < ids.length(); k++) r.add(ids.optString(k));
                out.add(r);
            }
            return out.isEmpty() ? null : out;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    static String hhmm(String iso) {
        return iso != null && iso.length() >= 16 ? iso.substring(11, 16) : "";
    }

    private static String ok(Net.HttpResult r) throws Exception {
        if (r.code != 200) {
            String msg = "TfL error " + r.code;
            try { msg = new JSONObject(r.body).optString("message", msg); } catch (Exception ignored) {}
            throw new Exception(msg);
        }
        return r.body;
    }

    private static String key(String url) {
        if (APP_KEY.length() == 0) return url;
        return url + (url.indexOf('?') < 0 ? "?" : "&") + "app_key=" + APP_KEY;
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s.trim(), "UTF-8").replace("+", "%20");
    }

    private Tfl() {}
}
