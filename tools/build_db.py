import json, glob, sqlite3, os, sys
src, dst = sys.argv[1], sys.argv[2]
if os.path.exists(dst): os.remove(dst)
db = sqlite3.connect(dst)
db.execute("CREATE TABLE android_metadata (locale TEXT)")
db.execute("INSERT INTO android_metadata VALUES ('en_GB')")
db.execute("""CREATE TABLE stops (id TEXT PRIMARY KEY, name TEXT, letter TEXT, towards TEXT, lines TEXT,
    line_ids TEXT, mode TEXT, station INTEGER, lat REAL, lon REAL, search TEXT)""")
PREF = ["tube", "elizabeth-line", "overground", "dlr", "tram", "national-rail"]
seen = set(); counts = {"bus": 0, "station": 0}
def inside(s): return 51.25 <= s.get("lat", 0) <= 51.75 and -0.62 <= s.get("lon", 0) <= 0.36
for f in sorted(glob.glob(src + "/*.json")):
    for s in json.load(open(f)):
        t = s["stopType"]; lines = s.get("lines") or []
        if t == "NaptanPublicBusCoachTram":
            if not lines or "bus" not in s.get("modes", []): continue
            station = 0
        elif t in ("NaptanMetroStation", "NaptanRailStation"):
            station = 1
        else:
            continue
        if not inside(s) or s["naptanId"] in seen: continue
        seen.add(s["naptanId"])
        modes = s.get("modes", [])
        mode = "bus" if not station else next((m for m in PREF if m in modes), modes[0] if modes else "national-rail")
        letter = s.get("stopLetter") or ""
        if letter.startswith("->") or len(letter) > 3: letter = ""
        towards = next((p["value"] for p in s.get("additionalProperties", []) if p.get("key") == "Towards" and p.get("value")), "")
        names = "  ".join(l["name"] for l in lines[:12])
        ids = ",".join(l["id"] for l in lines[:12])
        db.execute("INSERT INTO stops VALUES (?,?,?,?,?,?,?,?,?,?,?)", (s["naptanId"], s["commonName"], letter,
                   towards.replace(" Or ", " / "), names, ids, mode, station, round(s["lat"], 6), round(s["lon"], 6), s["commonName"].lower()))
        counts["station" if station else "bus"] += 1
db.execute("CREATE INDEX stops_lat ON stops(lat)")
db.commit(); db.execute("VACUUM"); db.close()
print(counts, os.path.getsize(dst))
