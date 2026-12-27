#!/usr/bin/env python3
"""Write docs/FEATURE_MATRIX.md from docs/coverage.json and the dataset."""
import collections, json, pathlib, re
R = pathlib.Path(__file__).resolve().parent.parent
c = json.loads((R / "docs/coverage.json").read_text(encoding="utf8"))
D = R / "src/main/resources/assets/progressionmaster/data/objectives"
AUTO = {"skills": "Your Skills menu, chat, tab list", "collections": "Collection menus, chat", "museum": "Museum menus, chat", "bestiary": "Bestiary menus, chat", "minions": "Crafted Minions menu, task menu", "accessories": "Accessory Bag, seen items",
        "pets": "Pets menu", "quests": "Task menu, Abiphone", "combat": "Task menu", "slayers": "Slayer menu, task menu, chat", "dungeons": "Dungeon menus, chat, task menu", "mining": "Heart of the Mountain, task menu", "farming": "Garden menus, task menu, chat",
        "fishing": "Trophy Fish menu, chat, task menu", "foraging": "Heart of the Forest, task menu", "hunting": "Hunting Box, Attribute Menu", "crimson": "Task menu", "rift": "Task menu totals", "events": "Task menu"}
LIMIT = {"rift": "Single guide tasks only through an import or by hand", "hunting": "Safari and hunting milestones only by hand", "quests": "Scrolls, quests and chapters mostly by hand unless the task menu lists them",
         "accessories": "Recombobulated accessories only through the in-game Accessory Power", "events": "Yearly events have no calculable date", "crimson": "Reputation and Dojo by hand or through task XP",
         "museum": "Counts only after Your Museum was opened", "pets": "Price of pets unknown"}
out = ["# Coverage", "", f"Generated from game data {c['game']} by `tools/coverage_matrix.py`. \"Unverified\" means a value could not be confirmed by a second source. Every objective can be entered by hand and every open one can be recommended.", "",
       "| Area | Objectives | Tiers | Unverified | Read automatically from | Known limits |", "|---|---:|---:|---:|---|---|"]
for k, n in c["categories"].items():
    o = json.loads((D / f"{k}.json").read_text(encoding="utf8"))
    out.append(f"| {k.title()} | {n} | {sum(len(x.get('tiers', [])) or x['linear'][1] for x in o):,} | {sum(x.get('status') == 'unverified' for x in o)} | {AUTO[k]} | {LIMIT.get(k, '')} |")
WHY = {"museum": "Two sources differ by 1", "accessory_bag": "The cap includes recombobulated accessories, Abicase and Rift Prism power. That explains about 2,125; the rest is unexplained", "pet_score": "Probably pets newer than the wiki cap", "minions": "The API lists more minion tiers than the cap covers", "travel_scrolls": "The cap covers 27 scrolls, the wiki lists 37; which ones count is unknown", "essence_safari": "Published total differs by 2",
       "bestiary": "Differs by 2", "visitors_unique": "The wiki cap covers 16 of 32 milestones", "cotf": "The wiki's tiers add up to 250",
       "abiphone": "Two more contacts listed than the cap covers", "objectives": "Not every counted quest has a published XP value"}
bad = [t for t in c["tasks"] if t["cap"] != t["implemented"]]
out += ["", "## XP check", "", f"{len(c['tasks'])} XP tasks with a published total of {c['xpCap']:,} XP. {len(c['tasks']) - len(bad)} match their cap exactly; {c['xpImplemented']:,} XP ({c['xpImplemented'] / c['xpCap']:.0%}) is attributed to single objectives. Once a task was seen in the in-game menu, its real numbers are used instead.", "",
        "| Task | Attributed | Published cap | Reason |", "|---|---:|---:|---|"]
out += [f"| {t['name']} | {t['implemented']:,} | {t['cap']:,} | {WHY.get(t['task'], 'Not explained yet')} |" for t in bad]
u = c["guideUnresolved"]
out += ["", "## SkyBlock Guide", "", f"{c['guideResolved']:,} guide entries are linked to objectives. {sum(u.values())} are shown as text because their name could not be matched, mostly {', '.join(k for k, _ in sorted(u.items(), key=lambda x: -x[1])[:3])}."]
m = json.loads((R / "docs/api_mapping.json").read_text(encoding="utf8"))
status = {r["target"]: r["status"] for r in m["rules"]}


def way(o):
    if o["id"] in status: return status[o["id"]]
    if o["id"].startswith("accessory."): return "inventory"
    return "derived" if o.get("sumOf") or o["type"] == "derived" else "none"


java = (R / "src/main/java/dev/progressionmaster/sync/MenuChecklist.java").read_text(encoding="utf8")
menus = [p for p in re.findall(r'"([a-z_]+\.[a-z_.]*)"', java)] + ["area."]
kinds, passive, only = collections.Counter(), 0, collections.Counter()
for k in c["categories"]:
    for o in json.loads((D / f"{k}.json").read_text(encoding="utf8")):
        a = way(o); seen = any(o["id"].startswith(p) for p in menus) and not (o.get("optional") and o["id"].startswith("museum."))
        kinds[a] += 1; passive += seen
        if a == "none" and not seen: only["optional" if o.get("optional") else "manual"] += 1
n = sum(kinds.values())
pc = lambda x: f"{x:,} ({x / n:.1%})"
out += ["", "## Where progress comes from", "", f"Counted over all {n:,} objectives of the dataset. \"Two readers\" means at least two independent open-source projects read the same field; none of it was checked against a live request.", "", "| Way | Objectives |", "|---|---:|",
        f"| Import, field confirmed by two readers | {pc(kinds['corroborated'])} |", f"| Import, field known from one reader or only partly usable | {pc(kinds['partial'])} |", f"| Import, through decoded inventories | {pc(kinds['inventory'])} |", f"| Worked out from other objectives | {pc(kinds['derived'])} |",
        f"| No import field known | {pc(kinds['none'])} |", f"| Read passively from menus, chat or the tab list | {pc(passive)} |", f"| Only by hand | {pc(only['manual'])} |", f"| Only by hand, optional completionist entries | {pc(only['optional'])} |"]
(R / "docs/FEATURE_MATRIX.md").write_text("\n".join(out) + "\n", encoding="utf8")
print("\n".join(out[5:]))
