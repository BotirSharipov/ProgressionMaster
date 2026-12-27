#!/usr/bin/env python3
"""Fetch wiki pages into tools/.cache/wiki (batched, cached, rate limited). Usage: wikifetch.py TITLE..."""
import hashlib, json, pathlib, sys, time, urllib.parse, urllib.request

API = "https://hypixelskyblock.minecraft.wiki/api.php"
CACHE = pathlib.Path(__file__).resolve().parent / ".cache" / "wiki"


def _path(title):
    return CACHE / (hashlib.sha1(title.encode()).hexdigest()[:16] + ".json")


def _api(params):
    params = dict(params, format="json", formatversion="2")
    for attempt in range(4):
        try:
            req = urllib.request.Request(API + "?" + urllib.parse.urlencode(params),
                                         headers={"User-Agent": "ProgressionMaster-dataset-generator/1.0"})
            with urllib.request.urlopen(req, timeout=60) as r:
                return json.load(r)
        except OSError:
            if attempt == 3:
                raise
            time.sleep(2 ** (attempt + 1))


def pages(titles, refresh=False):
    """{requested title: {title, revid, text} or None when the page does not exist}."""
    CACHE.mkdir(parents=True, exist_ok=True)
    todo = [t for t in dict.fromkeys(titles) if refresh or not _path(t).exists()]
    for i in range(0, len(todo), 40):
        batch = todo[i:i + 40]
        res = _api({"action": "query", "prop": "revisions", "rvprop": "content|ids|timestamp", "rvslots": "main",
                    "redirects": "1", "titles": "|".join(batch)})["query"]
        hop = {m["from"]: m["to"] for m in res.get("normalized", []) + res.get("redirects", [])}
        found = {p["title"]: p for p in res["pages"] if "revisions" in p}
        for t in batch:
            f = t
            for _ in range(4):
                f = hop.get(f, f)
            p = found.get(f)
            rec = None
            if p:
                r = p["revisions"][0]
                rec = {"title": f, "revid": r["revid"], "timestamp": r["timestamp"], "text": r["slots"]["main"]["content"]}
            _path(t).write_text(json.dumps({"requested": t, "page": rec}), encoding="utf8")
        time.sleep(0.5)
    return {t: json.loads(_path(t).read_text(encoding="utf8"))["page"] for t in titles}


def prefix(p):
    out, cont = [], {}
    while True:
        res = _api({"action": "query", "list": "allpages", "apprefix": p, "aplimit": "500", **cont})
        out += [x["title"] for x in res["query"]["allpages"]]
        if "continue" not in res:
            return out
        cont = res["continue"]


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf8")
    for t, p in pages(sys.argv[1:]).items():
        print("=====", t, "->", p and (p["title"], p["revid"], p["timestamp"], len(p["text"])))
        print(p["text"] if p else "MISSING")
