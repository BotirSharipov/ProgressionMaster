#!/usr/bin/env python3
"""Counts objectives without acquisition instructions, per category, and samples the texts."""
import collections, json, pathlib, random, sys
sys.stdout.reconfigure(encoding="utf8")
D = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/progressionmaster/data"
items = json.loads((D / "items.json").read_text(encoding="utf8"))
tot, none, ex, sample = collections.Counter(), collections.Counter(), collections.defaultdict(list), collections.defaultdict(list)
for f in sorted((D / "objectives").glob("*.json")):
    for o in json.loads(f.read_text(encoding="utf8")):
        tot[o["cat"]] += 1
        if o.get("how"): sample[o["cat"]].append((o["id"], o["how"]))
        elif not any(items.get(i, {}).get(k) for i in o.get("item", []) for k in ("how", "ob", "rec")): none[o["cat"]] += 1; ex[o["cat"]].append(o["id"])
for k in sorted(tot): print(k, f"{tot[k] - none[k]}/{tot[k]}", " ".join(ex[k][:int(sys.argv[1]) if len(sys.argv) > 1 else 8]))
print("total", sum(tot.values()) - sum(none.values()), "/", sum(tot.values()))
random.seed(4)
if len(sys.argv) > 2:
    for k in sorted(sample):
        for i, h in random.sample(sample[k], min(int(sys.argv[2]), len(sample[k]))): print("  ", i, "=>", " | ".join(h)[:330])
