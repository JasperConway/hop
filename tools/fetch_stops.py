import json, sys, time, urllib.request, os
out = sys.argv[1]
os.makedirs(out, exist_ok=True)
def get(url):
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "Hop/1.0 build script"})
            with urllib.request.urlopen(req, timeout=60) as r:
                return json.load(r)
        except Exception as e:
            print("retry", url, e, flush=True); time.sleep(3)
    raise SystemExit("failed " + url)
for name, modes in [("bus", "bus"), ("rail", "tube,dlr,overground,elizabeth-line,tram"), ("nr", "national-rail")]:
    page = 1
    while True:
        path = f"{out}/{name}_{page}.json"
        if not os.path.exists(path):
            d = get(f"https://api.tfl.gov.uk/StopPoint/Mode/{modes}?page={page}")
            json.dump(d.get("stopPoints", []), open(path, "w"))
            n = len(d.get("stopPoints", []))
            print(name, page, n, d.get("total"), flush=True)
            time.sleep(0.4)
        else:
            n = len(json.load(open(path)))
        if n < 1000: break
        page += 1
