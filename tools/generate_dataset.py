#!/usr/bin/env python3
"""Generate the bundled ProgressionMaster dataset.

  python tools/generate_dataset.py            use cached downloads
  python tools/generate_dataset.py --refresh  download everything again first (about 25 small requests + 2 git pulls)

Every XP task's objectives are summed and compared with the cap published for that task. Differences are written to
docs/coverage.json; they are never silently corrected.
"""
import argparse, collections, datetime as dt, hashlib, json, pathlib, re, subprocess, sys, urllib.request

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import icons, wikifetch, wikitext  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parent.parent
CACHE = ROOT / "tools" / ".cache"
OUT = ROOT / "src/main/resources/assets/progressionmaster/data"
SHARDS = ROOT / "tools" / "vendor" / "skyshards"
SCHEMA = 2
WIKI = "https://hypixelskyblock.minecraft.wiki/w/"
clean = wikitext.clean
ROMAN = {}
for n in range(1, 400):
    s, v = "", n
    for a, b in ((100, "C"), (90, "XC"), (50, "L"), (40, "XL"), (10, "X"), (9, "IX"), (5, "V"), (4, "IV"), (1, "I")):
        while v >= a:
            s += b; v -= a
    ROMAN[s] = n
TIERS = ["COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE"]
AP = {"COMMON": 3, "UNCOMMON": 5, "RARE": 8, "EPIC": 12, "LEGENDARY": 16, "MYTHIC": 22, "DIVINE": 28, "SPECIAL": 0, "VERY_SPECIAL": 0}

warnings, objectives, tasks, used_pages = [], [], {}, set()


def warn(m):
    warnings.append(m)


def load(rel):
    return json.loads((CACHE / rel).read_text(encoding="utf8"))


def page(title):
    p = wikifetch.pages([title])[title]
    if not p:
        warn("wiki page missing: " + title)
        return ""
    used_pages.add((p["title"], p["revid"], p["timestamp"]))
    return p["text"]


def slug(s):
    return re.sub(r"[^a-z0-9]+", "_", s.lower().replace("'", "").replace("è", "e").replace("é", "e")).strip("_")


def plain(s):
    s = re.sub(r"§.|%%\w+%%", "", s)
    return re.sub(r"\s+", " ", re.sub(r"[\ue000-\uf8ff]", " ", s)).strip()


def num(s):
    m = re.search(r"-?[\d,]+(?:\.\d+)?", s)
    return float(m.group().replace(",", "")) if m else None


def intish(v):
    return int(v) if v is not None and float(v).is_integer() else v


def area_id(name):
    return "area." + slug(name)


# ---------------------------------------------------------------- objective builder

def T(at, xp=0, label=None, rewards=None, req=None, cost=None):
    t = {"at": at}
    if xp: t["xp"] = xp
    if label: t["label"] = label
    if rewards: t["rewards"] = rewards
    if req: t["req"] = req
    if cost: t["cost"] = cost
    return t


def R(obj, at=1):
    return {"obj": obj, "at": at}


def add(id, name, cat, sub, type, tiers=None, task=None, linear=None, curve=None, req=None, icon=None, desc=None, how=None,
        wiki=None, unit=None, src="wiki", scope="profile", exclude=None, menu=None, aliases=None, stage=None, status="verified",
        event=None, note=None, optional=False, item=None, steps=None):
    o = {"id": id, "name": name, "cat": cat, "sub": sub, "type": type}
    for k, v in (("tiers", tiers), ("task", task), ("linear", linear), ("curve", curve), ("req", req), ("icon", icon), ("desc", desc),
                 ("how", how), ("wiki", wiki), ("unit", unit), ("exclude", exclude), ("menu", menu), ("aliases", aliases),
                 ("event", event), ("note", note), ("item", item), ("steps", steps)):
        if v:
            o[k] = v
    o["src"] = src
    if scope != "profile": o["scope"] = scope
    if status != "verified": o["status"] = status
    if optional: o["optional"] = True
    objectives.append(o)
    return o


# ---------------------------------------------------------------- sources

parser = argparse.ArgumentParser()
parser.add_argument("--refresh", action="store_true")
args = parser.parse_args()
API = {n: "https://api.hypixel.net/v2/resources/skyblock/" + n for n in ("items", "collections", "skills")}
REPOS = {"neu": "https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO", "shrepo": "https://github.com/SkyHanniStudios/SkyHanni-REPO"}
if args.refresh:
    CACHE.mkdir(parents=True, exist_ok=True)
    for n, url in API.items():
        with urllib.request.urlopen(url, timeout=60) as r:
            (CACHE / f"hypixel-{n}.json").write_bytes(r.read())
    for n, url in REPOS.items():
        d = CACHE / n
        subprocess.run(["git", "-C", str(d), "pull", "-q", "--depth", "1"] if d.exists() else ["git", "clone", "-q", "--depth", "1", url, str(d)], check=True)
    for f in (CACHE / "wiki").glob("*.json"):
        f.unlink()

skills = load("hypixel-skills.json")
GAME = skills["version"]
collections_api = load("hypixel-collections.json")["collections"]
hyp = {i["id"]: i for i in load("hypixel-items.json")["items"]}
C = {n: load(f"neu/constants/{n}.json") for n in ("leveling", "bestiary", "garden", "essenceshops", "carnivalshops", "museum", "misc", "abiphone",
                                                 "george", "pets", "attribute_shards", "trophyfish", "fairy_souls", "hotmlayout", "hotflayout")}
neu = {}
for f in sorted((CACHE / "neu/items").glob("*.json")):
    d = json.loads(f.read_text(encoding="utf8"))
    neu[d["internalname"]] = d
by_name = {}
for i in hyp.values():
    by_name.setdefault(plain(i["name"]).lower(), i["id"])


for a in C["attribute_shards"]["attributes"]:
    if a["bazaarName"] not in neu and a["internalName"] in neu: neu[a["bazaarName"]] = dict(neu[a["internalName"]], recipes=[], recipe=None, crafttext="")


def nm(id):
    if id in hyp: return plain(hyp[id]["name"])
    if id in neu: return plain(neu[id]["displayname"])
    return id.replace("_", " ").title()


# ---------------------------------------------------------------- XP task table

task_text = page("SkyBlock Levels/Tasks").split("Some ways to level up were removed")[0]
GROUPS = {"Core": "Core", "Event": "Event", "Dungeon": "Dungeon", "Essence Shop": "Essence Shop", "Slaying": "Slaying",
          "Skill Related": "Skill Related", "Miscellaneous": "Miscellaneous", "Story": "Story", "Consumables": "Consumables"}
rows = []  # (group, [name path], description, xp cell, max)
for sec in re.split(r"\n\|-\|", task_text):
    g = sec.split("=", 1)[0].strip().split("\n")[-1]
    if g not in GROUPS: continue
    for tb in wikitext.tables(sec):
        head = [clean(c) for c in tb[0]]
        if "Name" not in head: continue
        names = [i for i, h in enumerate(head) if h == "Name"]
        d = head.index("Description")
        for r in tb[1:]:
            r = [clean(c) for c in r]
            path = []
            for i in names:
                if not path or r[i] != path[-1]: path.append(r[i])
            rows.append((g, path, r[d] if d < len(r) else "", r[d + 1] if len(r) > d + 1 else "", r[-1]))
rows = [r for r in rows if r[1] and r[1][0]]


def pick(first, *rest):
    """Rows whose name path starts with the given names."""
    want = [first, *rest]
    out = [r for r in rows if r[1][:len(want)] == want]
    if not out: warn("no XP rows for " + " / ".join(want))
    return out


def xps(rs):
    return [int(num(r[3][r[3].rfind("+"):])) for r in rs]


def task(id, name, group, cap, menu=None, note=None):
    tasks[id] = {"id": id, "name": name, "group": group, "cap": cap}
    if menu: tasks[id]["menu"] = menu
    if note: tasks[id]["note"] = note
    return id


def cap(*path):
    rs = pick(*path)
    return int(num(rs[0][4].replace("+", ""))) if rs else 0


# ---------------------------------------------------------------- areas (unlocked by skills and levels)

AREA_REQ = {}


def area(name, cat, req, wiki=None, desc=None, src="wiki"):
    if area_id(name) in AREA_REQ: return
    AREA_REQ[area_id(name)] = req
    add(area_id(name), name, cat, "Locations", "derived", [T(1)], req=req, icon="minecraft:compass", desc=desc or f"Unlock access to {name}.",
        wiki=wiki or name, src=src, exclude=["stranded"])


# ---------------------------------------------------------------- core

SK = skills["skills"]
SKILL_CAT = {"FARMING": "farming", "MINING": "mining", "COMBAT": "combat", "FORAGING": "foraging", "FISHING": "fishing", "HUNTING": "hunting"}
SKILL_ICON = {"FARMING": "golden_hoe", "MINING": "stone_pickaxe", "COMBAT": "stone_sword", "FORAGING": "jungle_sapling", "FISHING": "fishing_rod",
              "ENCHANTING": "enchanting_table", "ALCHEMY": "brewing_stand", "CARPENTRY": "crafting_table", "RUNECRAFTING": "magma_cream",
              "SOCIAL": "emerald", "TAMING": "bone", "HUNTING": "lead"}
t = task("skill_level", "Skill Level Up", "Core", cap("Skill Level Up"))
NOTES = {"RUNECRAFTING": "Cosmetic skill. It gives no SkyBlock XP and is left out of the skill average.",
         "SOCIAL": "Cosmetic skill shared by your account. It gives no SkyBlock XP and is left out of the skill average.",
         "FORAGING": None}
for k, s in SK.items():
    lv = []
    for l in s["levels"]:
        rew = [plain(u) for u in l["unlocks"]]
        xp = next((int(m.group(1)) for u in rew if (m := re.fullmatch(r"\+(\d+) SkyBlock XP", u))), 0)
        for u in rew:
            m = re.match(r"\+?Access to (?:the )?(.+)", u)
            if m and k in SKILL_CAT and "Rune" not in u and m.group(1) not in ("Wizard Portal",):
                area(m.group(1).strip(), SKILL_CAT[k], [R("skill." + k.lower(), l["level"])], src="hypixel")
        lv.append(T(l["level"], xp, None, [u for u in rew if "SkyBlock XP" not in u]))
    cosmetic = k in ("RUNECRAFTING", "SOCIAL")
    add("skill." + k.lower(), s["name"], "skills", "Cosmetic skills" if cosmetic else "Skills", "level", lv, None if cosmetic else t,
        curve=[intish(l["totalExpRequired"]) for l in s["levels"]], icon="minecraft:" + SKILL_ICON[k], desc=s["description"], wiki=s["name"], unit="level",
        src="hypixel", scope="account" if k == "SOCIAL" else "player", note=NOTES.get(k))

area("Garden", "farming", [{"level": 5}], "Garden")
area("Rift Dimension", "rift", [{"level": 12}], "The Rift", "The Wizard Portal opens at SkyBlock Level 12.")
area("Moonglade Marsh", "foraging", [R("skill.foraging", 12)])
area("Torrhus Canyon", "foraging", [R("foraging.hotf", 4), R("area.moonglade_marsh")])
area("Critter Safari", "hunting", [R("skill.hunting", 15), R("area.torrhus_canyon")], "Safari")
area("Backwater Bayou", "fishing", [R("skill.fishing", 5)])
area("Lotus Atoll", "fishing", [R("skill.fishing", 10), R("area.backwater_bayou")])
area("Dwarven Mines", "mining", [R("skill.mining", 12)], desc="Reach Mining 12 and complete Rhys' quest in the Deep Caverns.")
area("Deep Caverns", "mining", [R("chapter.golemforge.3")], desc="Complete the Golemforge chapters. Profiles from before the chapters existed may already have access.")
area("Glacite Tunnels", "mining", [R("mining.hotm", 7), R("area.dwarven_mines")], desc="Reach Heart of the Mountain 7 and complete the Beyond the Wall quest.")

# Museum: the resource gives XP and stage per item, NEU supplies armour sets and the credit chain.
MU = C["museum"]
t = task("museum", "Museum Progression", "Core", cap("Museum Progression"))
MCAT = {"combat": "Combat", "farming": "Farming", "mining": "Mining", "fishing": "Fishing", "foraging": "Foraging", "dungeoneering": "Dungeoneering",
        "hunting": "Hunting", "special": "Special"}
credited = collections.defaultdict(list)
for higher, lower in MU["children"].items():
    credited[lower].append(higher)
mdone = set()
for c, ids in MU["items"].items():
    for i in ids:
        if i in mdone: continue
        mdone.add(i)
        pieces = MU["sets_to_items"].get(i)
        rep = MU["armor_to_id"].get(i, i)
        if isinstance(pieces, list) and pieces:
            suffix = "Equipment" if any(hyp.get(p, {}).get("category") in ("NECKLACE", "CLOAK", "BELT", "GLOVES", "BRACELET") for p in pieces) and \
                not any(hyp.get(p, {}).get("category") == "CHESTPLATE" for p in pieces) else "Armor"
            name = i.replace("_", " ").title() + " " + suffix
            name = re.sub(r"\b(Of|The|And)\b", lambda m: m.group().lower(), name).replace("Armor Armor", "Armor")
            name = name[0].upper() + name[1:]
        else:
            pieces, name = None, nm(i)
        xp = MU["itemToXp"].get(i, 0)
        st = MU["itemToStage"].get(i)
        o = add("museum." + i.lower(), name, "museum", MCAT[c], "donation", [T(1, 0 if c == "special" else xp)], None if c == "special" else t, icon=rep,
                desc="Donate it to your Museum." if c != "special" else "Special item. Donating it gives no SkyBlock XP.", wiki=name if pieces else nm(i),
                src="neu", item=pieces or [i], optional=c == "special",
                note="Donating " + " or ".join(sorted(nm(MU["armor_to_id"].get(h, h)) for h in credited[i])[:3]) + " also counts." if credited.get(i) else None)
        if credited.get(i): o["impliedBy"] = ["museum." + h.lower() for h in credited[i]]
        if st: o["stage"] = st.lower()

t = task("fairy_souls", "Fairy Souls", "Core", cap("Fairy Souls"))
soul_max = C["fairy_souls"]["Max Souls"]
add("fairy_souls", "Fairy Souls", "quests", "Collectibles", "counter", task=t, linear=[5, soul_max // 5, 10], icon="minecraft:nether_star", unit="souls",
    desc="Find Fairy Souls and exchange them with Tia the Fairy in groups of five.", wiki="Fairy Souls", scope="player")

# Accessories: one objective per upgrade line; Accessory Power by rarity.
t = task("accessory_bag", "Accessory Bag", "Core", cap("Accessory Bag"), note="1 SkyBlock XP per Accessory Power. Recombobulated accessories count as one rarity higher, which these objectives do not include.")
up = {k: [v] if isinstance(v, str) else v for k, v in C["misc"]["talisman_upgrades"].items()}
ignored = set(C["misc"]["ignored_talisman"])
acc = {i: v for i, v in hyp.items() if v.get("category") == "ACCESSORY" and i not in ignored and v.get("origin") != "RIFT" and v.get("tier", "COMMON") in AP}
for v in acc.values(): v.setdefault("tier", "COMMON")  # Hypixel leaves the rarity out when it is common
group = {i: i for i in acc}


def root(i):
    while group[i] != i: i = group[i]
    return i


RANKS = ["Talisman", "Badge", "Ring", "Artifact", "Relic", "Heirloom", "Chronomicon"]
stem = {}
for i in sorted(acc):
    for h in up.get(i, []):
        if h in acc: group[root(h)] = root(i)
    m = re.fullmatch(r"(.+) (%s)" % "|".join(RANKS), nm(i))
    keys = ["n:" + m.group(1)] if m else []
    m = re.fullmatch(r"(.+_)\d+", i)
    if m and "COMPACTOR" not in i and "DELETOR" not in i: keys.append("i:" + m.group(1))
    m = re.fullmatch(r"(PERSONAL_.*(?:COMPACTOR|DELETOR))_\d+", i)
    if m: keys.append("i:" + m.group(1))
    for k in keys:
        if k in stem: group[root(i)] = root(stem[k])
        else: stem[k] = i
lines = collections.defaultdict(list)
for i in acc: lines[root(i)].append(i)


def order(i):
    m = re.search(r"_(\d+)$", i)
    r = next((n for n, w in enumerate(RANKS) if nm(i).endswith(w)), 0)
    return (AP[acc[i]["tier"]], -len([h for h in up.get(i, []) if h in acc]), r, int(m.group(1)) if m else 0, i)


lines = [sorted(l, key=order) for l in lines.values()]
STATS_SKIP = {"BREAKING_POWER"}


def req_text(i):
    ct = neu.get(i, {}).get("crafttext", "")
    return re.sub(r"^Requires: ", "", ct).strip()


for line in sorted(lines, key=lambda l: nm(l[0])):
    tiers, last = [], 0
    for n, i in enumerate(line, 1):
        p = AP[acc[i]["tier"]]
        tiers.append(T(n, max(0, p - last), nm(i)))
        last = max(last, p)
    add("accessory." + line[0].lower(), nm(line[0]) if len(line) == 1 else nm(line[-1]), "accessories", "Upgrade lines" if len(line) > 1 else "Single accessories",
        "item", tiers, t, icon=line[-1], item=line, wiki=nm(line[-1]), src="hypixel", unit="tier", aliases=[nm(i) for i in line[:-1]] or None)

# Pets
t = task("pet_score", "Pet Score", "Core", cap("Pet Score"), note="3 SkyBlock XP per Pet Score. A pet at its maximum level adds one more point.")
pets, pet_item = collections.defaultdict(set), {}
for i, d in neu.items():
    m = re.fullmatch(r"([A-Z_0-9]+);(\d)", i)
    if m and "petInfo" in d["nbttag"] and "Lvl" in d["displayname"]:
        col = re.search(r"\] ?(?:§.)*§([fa956d])", d["displayname"]) or re.match(r".*§([fa956d])", d["displayname"])
        r_ = "fa956d".index(col.group(1)) if col else int(m.group(2))
        pets[m.group(1)].add(r_); pet_item[(m.group(1), r_)] = i
for p, rar in sorted(pets.items()):
    d = neu[pet_item[(p, max(rar))]]
    name = plain(re.sub(r"\[Lvl.*?\]", "", plain(d["displayname"]))).strip()
    kind = C["pets"]["pet_types"].get(p, "Other").title()
    tiers = [T(n + 1, 3 * (n + 1) if first else 3 * (n - prev), TIERS[n].title()) for first, prev, n in
             [(k == 0, sorted(rar)[k - 1] if k else 0, r) for k, r in enumerate(sorted(x for x in rar if x < 6))]]
    if not tiers: continue
    tiers.append(T(tiers[-1]["at"] + 1, 3, "Maximum level"))
    lore = [plain(l) for l in d["lore"]]
    add("pet." + p.lower(), name + " Pet", "pets", kind + " pets", "pet", tiers, t, icon=pet_item[(p, max(rar))], wiki=name + " Pet", src="neu", unit="score", item=[p],
        note="Only obtainable on Bingo profiles." if p == "BINGO" else None, exclude=["classic", "ironman", "stranded"] if p == "BINGO" else None,
        how=[l for l in lore if l.startswith("Obtain") or "obtained" in l.lower()] or None)
gc = page("George")

# Collections
t = task("collections", "Collections", "Core", cap("Collections"))
coll_by_name, unlocks = {}, {}
CCAT = {"FARMING": "Farming", "MINING": "Mining", "COMBAT": "Combat", "FORAGING": "Foraging", "FISHING": "Fishing", "RIFT": "Rift"}
gen_types = collections.defaultdict(dict)
for i in hyp.values():
    if i.get("generator"): gen_types[i["generator"]][i["generator_tier"]] = i["id"]
for g, v in collections_api.items():
    for i, c in v["items"].items():
        cid = "collection." + slug(c["name"])
        tiers = []
        for ti in c["tiers"]:
            rew = [plain(u) for u in ti["unlocks"]]
            xp = next((int(m.group(1)) for u in rew if (m := re.fullmatch(r"\+(\d+) SkyBlock XP", u))), 0)
            for u in rew:
                m = re.fullmatch(r"(.+?) Recipes?", u)
                if m: unlocks.setdefault(m.group(1).lower(), (cid, ti["tier"]))
            tiers.append(T(ti["amountRequired"], xp, None, [u for u in rew if "SkyBlock XP" not in u]))
        coll_by_name[c["name"].lower()] = cid
        add(cid, c["name"], "collections", CCAT.get(g, g.title()), "counter", tiers, t, icon=i.replace(":", "-") if i not in hyp and i.replace(":", "-") in neu else i,
            wiki=c["name"], src="hypixel", unit="collected", scope="coop", item=[i], req=[R("area.rift_dimension")] if g == "RIFT" else None,
            exclude=["stranded"] if g == "RIFT" else None)

# Minions
t = task("minions", "Craft Minions", "Core", cap("Craft Minions"), menu=["Crafted Minions"])
mxp = xps(pick("Craft Minions"))
minion_ids, GENERATORS = {}, {}
for g, tiers in sorted(gen_types.items()):
    base = tiers[min(tiers)]
    name = re.sub(r" (?:Minion )?[IVX]+$", "", nm(base)) if not nm(base).endswith("Minion") else nm(base)
    name = name if name.endswith("Minion") else name + " Minion"
    req = None
    ct = req_text(base)
    ts = [T(n, mxp[n - 1], cost={"item": tiers[n]}) for n in sorted(tiers) if n <= 12]
    o = add("minion." + slug(name.replace(" Minion", "")), name, "minions", "Minions", "item", ts, t, icon=base, wiki=name, src="hypixel", unit="tier", scope="coop",
            how=["Tier XII is bought from Terry after crafting the previous tiers."] if 12 in tiers and f"{g}" and not neu.get(tiers[12], {}).get("recipe") else None)
    if o.get("how"): o["how"] = None; o.pop("how")
    o["_base"] = base
    GENERATORS[g] = o["id"]
    minion_ids[name.lower()] = o["id"]

slot_rows = [(int(num(clean(r[0]))), int(num(clean(r[1])))) for r in next(wikitext.tables(page("Minions")))[1:]]
add("minions.unique", "Unique minions crafted", "minions", "Minion slots", "counter", [T(a_, 0, f"Slot +{b_}", ["+1 minion slot"]) for a_, b_ in slot_rows], icon="minecraft:armor_stand", unit="unique crafts", wiki="Minions", scope="coop",
    desc="Every unique minion tier counts once. Reaching a threshold adds a minion slot.")
objectives[-1]["sumOf"] = "minion."

# Bank
t = task("bank", "Bank Upgrades", "Core", cap("Bank Upgrades"))
bank = {}
for r in next(wikitext.tables(page("Bank")))[2:]:
    c = [clean(x) for x in r]
    bank.setdefault(c[0], (c[2].replace("\n", ", "), c[3], c[1]))
bt = []
for n, (r, x) in enumerate(zip(pick("Bank Upgrades"), xps(pick("Bank Upgrades"))), 1):
    acct = r[1][1].replace(" Bank Upgrade", "")
    info = bank.get(acct)
    m = re.search(r"([\d.,]+)\s*[mM]\b", (info or ("", "", ""))[2])
    bt.append(T(n, x, acct, [f"Maximum balance {info[1]}"] if info else None, [{"text": info[0]}] if info and info[0] not in ("bc", "") else None,
                {"coins": int(float(m.group(1).replace(",", "")) * 1e6)} if m else None))
add("bank", "Bank account", "quests", "Bank and shop upgrades", "tiered", bt, t, icon="minecraft:gold_block", wiki="Bank", unit="tier", scope="coop",
    desc="Upgrade your bank account with a banker.")

# Travel scrolls
t = task("travel_scrolls", "Fast Travels Unlocked", "Core", cap("Fast Travels Unlocked"), menu=["Fast Travel"])
seen_s = {}
for r in next(wikitext.tables(page("Travel Scroll")))[1:]:
    c = [clean(x) for x in r]
    sid = c[7].strip()
    source = re.sub(r"\s*\n?-{4}\s*", ": ", c[4]).replace("\n", " or " if "chance" in c[4] else ", ")
    source = re.sub(r"[*:, ]+$", "", re.sub(r"\s+", " ", source))
    if sid in seen_s:
        seen_s[sid]["how"].append(source)
        continue
    seen_s[sid] = add("scroll." + slug(sid.replace("_TRAVEL_SCROLL", "")), "Fast travel: " + c[1], "quests", "Travel scrolls", "unlock", [T(1, 15)], t, icon=sid,
                      wiki="Travel Scroll", how=[source], desc="Command: " + c[3].split("\n")[0], item=[sid], scope="player", exclude=["stranded"])

# ---------------------------------------------------------------- events

EV = {"Mining Fiesta": "mining_fiesta", "Fishing Festival": "fishing_festival", "Spooky Festival": "spooky_festival", "Season of Jerry": "season_of_jerry",
      "Mythological Ritual": "mythological_ritual", "Harvest Feast": "harvest_feast", "Hoppity's Hunt": "hoppitys_hunt"}
t = task("mining_fiesta", "Mining Fiesta", "Event", cap("Mining Fiesta"))
add("event.mining_fiesta", "Mining Fiesta ores", "events", "Mining Fiesta", "counter", task=t, linear=[5000, 200, 1], icon="minecraft:iron_pickaxe", unit="ores",
    event="mining_fiesta", wiki="Mining Fiesta", desc="Mine ores during the Mining Fiesta. A block counts for as much as its Breaking Power.")
t = task("fishing_festival", "Fishing Festival", "Event", cap("Fishing Festival"))
add("event.fishing_festival", "Fishing Festival sharks", "events", "Fishing Festival", "counter", task=t, linear=[50, 100, 1], icon="minecraft:prismarine_shard", unit="sharks",
    event="fishing_festival", wiki="Fishing Festival", desc="Kill sharks during the Fishing Festival.")
rs = pick("Spooky Festival")
t = task("spooky_festival", "Spooky Festival", "Event", cap("Spooky Festival"))
add("event.spooky_brackets", "Spooky Festival bracket", "events", "Spooky Festival", "tiered", [T(n, x, r[1][1].replace(" Bracket", "")) for n, (r, x) in enumerate(zip(rs, xps(rs)), 1)],
    t, icon="minecraft:jack_o_lantern", event="spooky_festival", wiki="Spooky Festival", unit="bracket", desc="Reach a point bracket in a single Spooky Festival.")
t = task("hoppity", "Hoppity's Hunt", "Event", sum(cap("Hoppity's Hunt", n) for n in ("Chocolate Factory Prestige", "Mythic Chocolate Rabbits", "Divine Chocolate Rabbits")))
add("event.cf_prestige", "Chocolate Factory prestige", "events", "Chocolate Factory", "tiered", [T(n, 25, f"Factory {ROMAN_}" ) for n, ROMAN_ in ((1, "II"), (2, "III"), (3, "IV"), (4, "V"), (5, "VI"))],
    t, icon="minecraft:cocoa_beans", wiki="Chocolate Factory", unit="prestige", menu=["Chocolate Factory Prestige"], desc="Prestige your Chocolate Factory. It can be worked on all year.")
add("event.mythic_rabbits", "Mythic Chocolate Rabbits", "events", "Chocolate Factory", "counter", task=t, linear=[1, 11, 10], icon="minecraft:rabbit_foot", unit="rabbits", wiki="Chocolate Rabbits")
add("event.divine_rabbits", "Divine Chocolate Rabbits", "events", "Chocolate Factory", "counter", task=t, linear=[1, 5, 10], icon="minecraft:rabbit_hide", unit="rabbits", wiki="Chocolate Rabbits")
rabbits = load("neu/constants/hoppity.json")["hoppity"]["rarities"]
for r_, v_ in rabbits.items():
    if r_ in ("mythic", "divine"): continue  # already XP objectives above
    n_ = v_["rabbits"] if isinstance(v_["rabbits"], int) else len(v_["rabbits"])
    add(f"event.rabbits.{r_}", f"{r_.title()} Chocolate Rabbits", "events", "Chocolate Factory", "counter", [T(n) for n in range(1, n_ + 1)], icon="minecraft:rabbit_foot", unit="rabbits", wiki="Chocolate Rabbits", src="neu", scope="player",
        desc="Unique rabbits of this rarity. They come from Hoppity's Hunt eggs, Hoppity's shop and stray rabbits.")
t = task("jacob_gold", "Jacob's Farming Contest", "Event", cap("Jacob's Farming Contest"))
CROPS = {"WHEAT": "Wheat", "CARROT": "Carrot", "POTATO": "Potato", "MELON": "Melon Slice", "PUMPKIN": "Pumpkin", "SUGAR_CANE": "Sugar Cane", "COCOA_BEANS": "Cocoa Beans",
         "CACTUS": "Cactus", "MUSHROOM": "Mushroom", "NETHER_WART": "Nether Wart", "MOONFLOWER": "Moonflower", "SUNFLOWER": "Sunflower", "WILD_ROSE": "Wild Rose"}
CROP_ICON = {"MELON": "melon_slice", "COCOA_BEANS": "cocoa_beans", "MUSHROOM": "red_mushroom", "MOONFLOWER": "blue_orchid", "WILD_ROSE": "rose_bush"}
for k, n in CROPS.items():
    add("farming.jacob_gold." + k.lower(), f"Gold medal: {n}", "farming", "Jacob's contests", "unlock", [T(1, 10)], t, icon="minecraft:" + CROP_ICON.get(k, k.lower()),
        wiki="Jacob's Farming Contest", event="jacobs_contest", menu=[n], desc=f"Win a gold medal in a {n} contest.", scope="player")
SHOPS = C["carnivalshops"]["carnivalTokenShops"]
for ev, shopname in (("Spooky Festival", "Spooky Festival Perk Shop"), ("Season of Jerry", "Season of Jerry Perk Shop"), ("Fishing Festival", "Fishing Festival Perk Shop"),
                     ("Mining Fiesta", "Mining Fiesta Perk Shop"), ("Mythological Ritual", "Mythological Ritual Perk Shop"), ("Harvest Feast", "Harvest Feast Shop")):
    rs = pick(shopname)
    t = task("shop_" + slug(ev), shopname, "Event", cap(shopname))
    costs = {slug(p["name"]): p["costs"] for p in SHOPS.get(ev.replace(" ", "_"), {}).values()}
    costs.update({k: p["costs"] for k, p in SHOPS.get(ev.replace(" ", "_"), {}).items()})
    for perk in dict.fromkeys(r[1][1] for r in rs):
        pr = pick(shopname, perk)
        co = costs.get(slug(perk))
        add(f"event.shop.{slug(perk)}", perk, "events", ev, "tiered", [T(n, x, None, [f"Costs {co[n-1]:,} event tokens"] if co and n <= len(co) else None) for n, x in enumerate(xps(pr), 1)], t,
            icon="minecraft:sunflower", event=EV[ev], wiki=ev, unit="level", desc=f"Perk from the {shopname}.")
t = task("harvest_seasoning", "Harvest Feast Seasoning", "Event", cap("Harvest Feast Seasoning"))
add("event.seasoning", "Seasoning donated", "events", "Harvest Feast", "counter", task=t, linear=[15, 100, 1], icon="minecraft:glowstone_dust", unit="seasoning", event="harvest_feast", wiki="Harvest Feast",
    desc="Collect Seasoning from the four in-season crops during the Harvest Feast.")
t = task("year_witch", "Year of the Witch", "Event", cap("Year of the Witch"))
add("event.witch_brews", "Witches Stew brews", "events", "Yearly events", "counter", task=t, linear=[1, 21, 5], icon="minecraft:cauldron", unit="brews", event="year_of_the_witch", wiki="Year of the Witch",
    desc="Drink Witches Stew during the Year of the Witch. Yearly events rotate on a 12-year cycle.")

# ---------------------------------------------------------------- dungeons

lv = C["leveling"]
cum = lambda a: [sum(a[:n + 1]) for n in range(len(a))]
t = task("catacombs_level", "Catacombs Level Up", "Dungeon", cap("Catacombs Level Up"))
add("dungeon.catacombs", "Catacombs", "dungeons", "Levels", "level", [T(n, 20 if n < 40 else 40) for n in range(1, 51)], t, curve=cum(lv["catacombs"][:50]), icon="minecraft:wither_skeleton_skull",
    unit="level", wiki="The Catacombs", desc="Complete dungeon runs to raise your Catacombs level.", scope="player", req=[R("area.the_catacombs")] if "area.the_catacombs" in AREA_REQ else None, exclude=["stranded"])
t = task("class_level", "Class Level Up", "Dungeon", cap("Class Level Up"))
for c, ic in (("Healer", "splash_potion"), ("Mage", "blaze_rod"), ("Berserk", "iron_sword"), ("Archer", "bow"), ("Tank", "leather_chestplate")):
    add("dungeon.class." + c.lower(), c, "dungeons", "Classes", "level", [T(n, 4) for n in range(1, 51)], t, curve=cum(lv["catacombs"][:50]), icon="minecraft:" + ic, unit="level",
        wiki=c, scope="player", desc=f"Play {c} in dungeons to level the class.", exclude=["stranded"])
t = task("complete_dungeons", "Complete Dungeons", "Dungeon", 540)
rs = pick("Complete Dungeons", "Complete The Catacombs")
FLOORS = ["Entrance"] + ["Floor " + r for r in ("I", "II", "III", "IV", "V", "VI", "VII")]
add("dungeon.floors", "Catacombs floors", "dungeons", "Floors", "tiered", [T(n, x, FLOORS[n - 1]) for n, x in enumerate(xps(rs), 1)], t, icon="minecraft:mossy_cobblestone", unit="floor",
    wiki="The Catacombs", menu=["Complete The Catacombs"], scope="player", desc="Clear each floor once. Beating a floor unlocks the next one.", exclude=["stranded"])
rs = pick("Complete Dungeons", "Complete Master Mode Catacombs")
add("dungeon.master", "Master Mode floors", "dungeons", "Floors", "tiered", [T(n, x, "Master " + FLOORS[n]) for n, x in enumerate(xps(rs), 1)], t, icon="minecraft:nether_star", unit="floor",
    wiki="The Catacombs", menu=["Complete Master Mode Catacombs"], req=[R("dungeon.floors", 8)], scope="player", desc="Master Mode opens after defeating Necron on Floor VII.", exclude=["stranded"])
# Boss collections come from the wiki's collection template.
t = task("boss_collections", "Boss Collections", "Slaying", cap("Boss Collections"))
bosses = ["Bonzo", "Scarf", "The Professor", "Thorn", "Livid", "Sadan", "Necron", "Kuudra"]
bf = CACHE / "boss_collections.json"
if not bf.exists() or args.refresh:
    bf.write_text(json.dumps({b: wikifetch._api({"action": "expandtemplates", "text": "{{CollectionTable|%s}}" % b, "prop": "wikitext"})["expandtemplates"]["wikitext"] for b in bosses}), encoding="utf8")
for n, (b, html) in enumerate(json.loads(bf.read_text(encoding="utf8")).items(), 1):
    ts = []
    for tr in re.findall(r"<tr.*?</tr>", html, flags=re.S)[1:]:
        td = [clean(re.sub(r"<br\s*/?>", "; ", x)) for x in re.findall(r"<td.*?</td>", tr, flags=re.S)]
        if len(td) < 4: continue
        ts.append(T(int(num(td[1])), int(num(td[3]) or 0), None, [td[2]]))
    if not ts: warn("no boss collection tiers for " + b); continue
    coll_by_name[b.lower()] = "boss." + slug(b)
    add("boss." + slug(b), b + " collection", "dungeons" if b != "Kuudra" else "crimson", "Boss collections" if b != "Kuudra" else "Kuudra", "counter", ts, t, icon="minecraft:wither_skeleton_skull",
        unit="points", wiki=b, req=[R("dungeon.floors", n + 1)] if b != "Kuudra" else [R("kuudra.tiers", 1)], scope="player", menu=[b],
        desc=f"Defeat {b}. Harder versions are worth more points.", exclude=["stranded"])

# Essence shops: perks and prices from NEU, XP by perk tier from the wiki.
exp = [2, 2, 3, 5, 7, 8, 8, 8, 9, 10]
got = [int(num(clean(r[1]))) for tb in wikitext.tables(task_text) if clean(tb[0][0]) == "Perk Tier" for r in tb[1:]]
if got != exp: warn(f"essence tier XP changed: {got}")
exp = got or exp
ECAT = {"DRAGON": "combat", "UNDEAD": "dungeons", "WITHER": "dungeons", "ICE": "dungeons", "SPIDER": "combat", "CRIMSON": "crimson", "GOLD": "mining", "DIAMOND": "mining",
        "FOREST": "foraging", "FOSSIL": "mining", "SAFARI": "hunting"}
shop_caps = {r[1][0].replace(" Essence Shop", "").upper(): int(num(r[4])) for r in rows if r[0] == "Essence Shop"}
for e, perks in C["essenceshops"].items():
    k = e.replace("ESSENCE_", "")
    nmE = k.title() + " Essence Shop"
    t = task("essence_" + k.lower(), nmE, "Essence Shop", shop_caps.get(k, 0))
    for pid, p in perks.items():
        add(f"essence.{k.lower()}.{pid}", p["name"], ECAT[k], "Essence shops", "tiered", [T(n, exp[n - 1], cost={"items": [[e, c]]}) for n, c in enumerate(p["costs"], 1)], t,
            icon=e, wiki=nmE, src="neu", unit="level", scope="player", desc=f"Perk from the {nmE}.", exclude=["stranded"] if k in ("UNDEAD", "WITHER", "CRIMSON", "FOSSIL", "FOREST", "SAFARI") else None)

# ---------------------------------------------------------------- slaying

SL = {"zombie": ("Zombie Slayer", "Revenant Horror", "rotten_flesh"), "spider": ("Spider Slayer", "Tarantula Broodfather", "cobweb"), "wolf": ("Wolf Slayer", "Sven Packmaster", "mutton"),
      "enderman": ("Enderman Slayer", "Voidgloom Seraph", "ender_pearl"), "blaze": ("Blaze Slayer", "Inferno Demonlord", "blaze_powder"),
      "vampire": ("Vampire Slayer", "Riftstalker Bloodfiend", "redstone")}
t = task("slayer_level", "Slayer Level Up", "Slaying", cap("Slayer Level Up"))
tb = task("defeat_slayers", "Defeat Slayers", "Slaying", sum(int(num(pick("Defeat Slayers", "Defeat " + v[1])[0][4])) for v in SL.values()))
for k, (name, boss, ic) in SL.items():
    # The Tasks page says 70 for level 5, the slayer pages say 75; only 75 adds up to the published cap.
    text = page(name)
    per = {ROMAN[a]: int(b) for a, b in re.findall(r"\{\{Text anchor\|([IVX]+)\|\d+\}\}.*?\{\{SBXP\|(\d+)\}\}", text, flags=re.S)}
    table = dict(enumerate(xps(pick("Slayer Level Up")), 1))
    cost = [2000, 7500, 20000, 50000, 100000]
    pt = lv["slayer_boss_xp_type"].get(k, lv["slayer_boss_xp"])
    n = len(lv["slayer_xp"][k])
    ts = [T(i, per.get(i, table[i])) for i in range(1, n + 1)]
    for i in range(1, n + 1):
        if i in per and per[i] != table[i]: warn(f"{name} {i}: wiki pages disagree ({table[i]} vs {per[i]} XP); used {per[i]}")
    rq = [R("area.rift_dimension")] if k == "vampire" else None
    add(f"slayer.{k}", name, "slayers", name, "level", ts, t, curve=lv["slayer_xp"][k], icon="minecraft:" + ic, unit="level", wiki=name, scope="player", req=rq,
        desc=f"Defeat {boss} to earn Slayer XP.", aliases=[boss], src="neu")
    objectives[-1]["slayer"] = {"boss": boss, "xp": pt[:lv["slayer_to_highest_tier"][k]], "cost": cost[:lv["slayer_to_highest_tier"][k]] if k != "vampire" else None}
    rs = pick("Defeat Slayers", "Defeat " + boss)
    add(f"slayer.{k}.boss", boss, "slayers", name, "tiered", [T(i, x, "Tier " + r[1][-1].replace("Tier ", "")) for i, (r, x) in enumerate(zip(rs, xps(rs)), 1)], tb, icon="minecraft:" + ic,
        unit="tier", wiki=boss, menu=["Defeat " + boss], req=rq, scope="player", desc=f"Defeat every tier of {boss} once.")
    listed, top = sum(xps(rs)), int(num(rs[0][4]))
    if listed != top:  # e.g. Sven Packmaster V is on the boss page and in the cap, but missing from the task table
        if re.search(r"Tier V\b", page(boss)) and len(rs) == 4 and top - listed == 75:
            objectives[-1]["tiers"].append(T(5, 75, "Tier V")); warn(f"{boss}: tier V added from the boss page; the task table omits it but its cap includes it")
        else: warn(f"{boss}: listed XP {listed} but cap {top}")
    chain = {"spider": ("zombie", 2), "wolf": ("spider", 2), "vampire": ("wolf", 3)}.get(k)
    if chain:
        for o_ in objectives[-2:]: o_["req"] = (o_.get("req") or []) + [R(f"slayer.{chain[0]}.boss", chain[1])]
    gt = wikifetch.pages(["Tutorial:Slayer Guide/" + name.split()[0]])["Tutorial:Slayer Guide/" + name.split()[0]]
    if gt:
        gear = {}
        for sec in re.split(r"\n(?==== )", gt["text"]):
            m = re.match(r"=== *Tier ([IVX]+)", sec)
            if not m: continue
            names = [clean(r[1]).split("\n")[0] for tb_ in wikitext.tables(sec) for r in tb_[1:] if len(r) > 1]
            names = [x for x in dict.fromkeys(names) if x and x != "Name" and len(x) < 40]
            if names: gear[str(ROMAN[m.group(1)])] = names[:8]
        if gear: objectives[-1]["gear"] = {"page": gt["title"], "tiers": gear}
    for i, tt in enumerate(objectives[-1]["tiers"]):
        if k != "vampire" and i < len(cost): tt["cost"] = {"coins": cost[i]}

# Bestiary
B = C["bestiary"]
t = task("bestiary", "Bestiary Progress", "Slaying", cap("Bestiary Progress"))
BAREA = {"farming_1": "area.the_barn", "combat_1": "area.spiders_den", "combat_3": "area.the_end", "crimson_isle": "area.crimson_isle", "mining_2": "area.deep_caverns", "mining_3": "area.dwarven_mines",
         "crystal_hollows": "area.crystal_hollows", "foraging_1": "area.the_park", "foraging_2": "area.moonglade_marsh", "foraging_3": "area.torrhus_canyon", "lotus_atoll": "area.lotus_atoll", "backwater_bayou": "area.backwater_bayou", "safari": "area.critter_safari", "garden": "area.garden"}
BEV = {"spooky_festival": "spooky_festival", "jerry": "season_of_jerry", "mythological_creatures": "mythological_ritual", "fishing_festival": "fishing_festival"}
btiers = 0
BMOBS = {}
BTIERS = {k: [int(x) for x in re.findall(r"\d+", v)] for k, v in re.findall(r'\["([^"]+)"\] = \{([^}]*)\}', page("Module:BestiaryTiers"))}


def bestiary_names(node):
    if "mobs" in node: return [plain(m["name"]) for m in node["mobs"]]
    return [n for v in node.values() if isinstance(v, dict) for n in bestiary_names(v)]


BENTRY = {}
_names = sorted({n for k, v in B.items() if k not in ("brackets", "bracketSets") for n in bestiary_names(v)})
BPAGES = {k: v["text"] for k, v in wikifetch.pages(_names).items() if v}
for _n, _t in BPAGES.items():
    for _e in re.findall(r"\{\{Bestiary Entry([^{}]*)", _t):
        _p = dict((a.strip(), b.strip()) for a, b in (x.split("=", 1) for x in _e.split("|") if "=" in x))
        if _p.get("max_tier", "").isdigit() and _p.get("bracket") in BTIERS: BENTRY.setdefault(_p.get("name", _n), (_p["bracket"], int(_p["max_tier"]), _p.get("section", "")))


def bestiary(key, node, parent=None):
    global btiers
    if "mobs" not in node:
        for k, v in node.items():
            if isinstance(v, dict) and "mobs" in v: bestiary(k, v, key)
        return
    for m in node["mobs"]:
        st = B["bracketSets"][m["bracketSet"]] if m.get("bracketSet") else B["brackets"]
        br = st.get(str(m["bracket"])) if m.get("bracket") is not None else None
        name = plain(m["name"])
        if not br: warn(f"bestiary bracket missing: {name}"); continue
        steps = [n for n in br if n < m["cap"]] + [m["cap"]]
        entry = BENTRY.get(name)
        # Creatures that can be hunted use brackets of their own with ten tiers up to the same number of kills.
        if entry and entry[0].startswith("Hunting") and BTIERS[entry[0]][:entry[1]][-1] == m["cap"]: steps = BTIERS[entry[0]][:entry[1]]
        btiers += len(steps)
        base = f"bestiary.{slug(parent + '_' + key if parent else key)}.{slug(name)}"
        while any(o["id"] == base for o in objectives[-400:]): base += "_2"
        BMOBS[base] = m["mobs"]
        ev = BEV.get(key)
        rq = BAREA.get(key) or BAREA.get(parent)
        add(base, name, "bestiary", (B[parent]["name"] + ": " if parent else "") + node["name"], "counter", [T(n, 1) for n in steps], t, icon="minecraft:zombie_head", unit="kills", src="neu",
            wiki=name, scope="player", event=ev, req=[R(rq)] if rq and rq in AREA_REQ else None, exclude=["stranded"] if key not in ("dynamic", "garden") else None)


for k, v in B.items():
    if k not in ("brackets", "bracketSets"): bestiary(k, v)
add("bestiary.milestones", "Bestiary milestone bonus", "bestiary", "Milestones", "counter", task=t, linear=[100, btiers // 100, 10], icon="minecraft:writable_book", unit="family tiers",
    desc="Every ten family tiers is one milestone. Every tenth milestone gives bonus XP.", wiki="Bestiary", scope="player", src="wiki")
objectives[-1]["sumOf"] = "bestiary."

t = task("mythological_kills", "Mythological Creatures", "Slaying", cap("Mythological Creatures"), menu=["Mythological Kills"])
add("combat.mythological", "Mythological creature kills", "combat", "Mythological Ritual", "counter", task=t, linear=[100, 100, 1], icon="minecraft:golden_shovel", unit="kills", event="mythological_ritual",
    wiki="Mythological Creatures", scope="player", desc="Dig up burrows with a Griffin pet and an Ancestral Spade while Diana is mayor or minister.")
t = task("slay_dragons", "Slay Dragons", "Slaying", cap("Slay Dragons"))
for r, x in zip(pick("Slay Dragons"), xps(pick("Slay Dragons"))):
    n = r[1][1].replace("Slay ", "")
    add("combat.dragon." + slug(n.replace(" Dragon", "")), n, "combat", "Ender Dragons", "boss", [T(1, x)], t, icon="minecraft:dragon_head", wiki=n, menu=[r[1][1]], req=[R("area.the_end")] if "area.the_end" in AREA_REQ else None,
        scope="player", desc=f"Defeat the {n} once in the Dragon's Nest.", exclude=["stranded"])
t = task("defeat_kuudra", "Defeat Kuudra", "Slaying", cap("Defeat Kuudra"))
rs = pick("Defeat Kuudra")
rep = [None, 1000, 3000, 7000, 12000]
ktxt = page("Kuudra")
if [int(x) for x in re.findall(r"\{\{Reputation\|\|(\d+)\}\} in any faction", ktxt)] != rep[1:]: warn("Kuudra reputation requirements changed")
add("kuudra.tiers", "Kuudra tiers", "crimson", "Kuudra", "tiered", [T(n, x, r[1][1].replace(" Tier", ""), req=[{"any": [R("crimson.reputation.mage", rep[n - 1]), R("crimson.reputation.barbarian", rep[n - 1])]}] if rep[n - 1] else None)
    for n, (r, x) in enumerate(zip(rs, xps(rs)), 1)], t, icon="minecraft:magma_cream", unit="tier", wiki="Kuudra", scope="player", req=[R("area.crimson_isle")] if "area.crimson_isle" in AREA_REQ else None,
    desc="Beat each Kuudra tier once. Every tier needs the previous one, and Hot also needs the faction questline.", exclude=["stranded"])
t = task("defeat_arachne", "Defeat Arachne", "Slaying", cap("Defeat Arachne"))
add("combat.arachne", "Arachne", "combat", "Bosses", "tiered", [T(n, x, f"Tier {n}") for n, x in enumerate(xps(pick("Defeat Arachne")), 1)], t, icon="minecraft:spider_eye", unit="tier", wiki="Arachne",
    req=[R("area.spiders_den")] if "area.spiders_den" in AREA_REQ else None, scope="player", desc="Summon Arachne in Arachne's Sanctuary.", exclude=["stranded"])
t = task("mob_types", "Collect Mob Types", "Slaying", cap("Collect Mob Types"), menu=["Collect unique Mob Types"])
add("combat.mob_types", "Mob types collected", "combat", "Mob types", "counter", [T(n, 1 if n < 25 else 11) for n in range(1, 26)], t, icon="minecraft:name_tag", unit="types", wiki="Mob Types", scope="player",
    desc="Kill at least one mob of every Mob Type.")

# ---------------------------------------------------------------- mining

t = task("hotm", "Heart of the Mountain", "Skill Related", 1175)
rs = [r for r in pick("Mining", "Heart of the Mountain") if r[3].startswith("Tier")]
add("mining.hotm", "Heart of the Mountain", "mining", "Heart of the Mountain", "level", [T(n, x) for n, x in enumerate(xps(rs), 1)], t, curve=cum(lv["HOTM"]), icon="minecraft:redstone_block", unit="tier",
    wiki="Heart of the Mountain", scope="player", req=[R("area.dwarven_mines")] if "area.dwarven_mines" in AREA_REQ else None, src="neu", desc="Earn HotM experience, mostly from commissions.", exclude=["stranded"])


def powder_tiers(per, top, factor):
    """1 XP per `per` up to 600,000, then the shrinking tail from NotEnoughUpdates (SkillRelatedTaskLevel). Reaches the published caps exactly."""
    out, c = [T(per * n, 1) for n in range(1, 600000 // per + 1)], 1758267 / top
    k = int(2 * factor)  # the curve starts with this much as soon as the limit is passed
    out.append(T(600001, k)); k += 1
    while True:
        over = ((((k / factor + 3) ** 2 - 1) / 8) ** 2 - 9) / c
        if 600000 + over > top: return out
        out.append(T(int(600000 + over) + 1, 1)); k += 1


TAIL = "Above 600,000 the XP per unit shrinks until {:,}. The curve comes from NotEnoughUpdates and adds up to the published cap."
t = task("powder", "Powder", "Skill Related", 1942, menu=["Mithril Powder", "Gemstone Powder", "Glacite Powder"])
for p, per, top, fac in (("Mithril", 2400, 12_500_000, 3.75), ("Gemstone", 2500, 20_000_000, 4.25), ("Glacite", 2500, 20_000_000, 4.25)):
    add("mining.powder." + p.lower(), p + " Powder (lifetime)", "mining", "Powder", "counter", powder_tiers(per, top, fac), t, icon="minecraft:prismarine_crystals", unit="powder", wiki=p + " Powder", scope="player",
        req=[R("mining.hotm", 1)], menu=[p + " Powder"], note="Tracks powder earned in total, not your current balance. " + TAIL.format(top))
t = task("commission_milestones", "Commission Milestones", "Skill Related", 255)
ct = [r for r in list(wikitext.tables(page("Commissions")))[1][1:]]
add("mining.commissions", "Commission milestones", "mining", "Commissions", "counter", [T(int(num(clean(r[1]))), x, "Milestone " + clean(r[0]), [l.strip("* ") for l in clean(r[2]).split("\n") if "mining" not in l and not re.fullmatch(r"\*\+\d+", l.strip())])
    for r, x in zip(ct, xps(pick("Mining", "Commission Milestones")))], t, icon="minecraft:writable_book", unit="commissions", wiki="Commissions", scope="player", req=[R("area.dwarven_mines")], exclude=["stranded"])
t = task("nucleus", "Crystal Nucleus Runs", "Skill Related", cap("Mining", "Crystal Nucleus Runs"))
add("mining.nucleus", "Crystal Nucleus runs", "mining", "Crystal Hollows", "counter", task=t, linear=[1, 50, 4], icon="minecraft:amethyst_cluster", unit="runs", wiki="Crystal Nucleus", scope="player",
    req=[R("area.crystal_hollows")] if "area.crystal_hollows" in AREA_REQ else [R("mining.hotm", 3)], desc="Place all five crystals in the Crystal Nucleus.", exclude=["stranded"])
t = task("potm", "Peak of the Mountain", "Skill Related", cap("Mining", "Peak of the Mountain"))
add("mining.potm", "Peak of the Mountain", "mining", "Heart of the Mountain", "tiered", [T(n, x) for n, x in enumerate(xps(pick("Mining", "Peak of the Mountain")), 1)], t, icon="minecraft:redstone_block", unit="level",
    wiki="Heart of the Mountain", scope="player", req=[R("mining.hotm", 5)], aliases=["Core of the Mountain"], exclude=["stranded"])
t = task("fossil_research", "Fossil Research", "Skill Related", cap("Mining", "Fossil Research"))
add("mining.fossils", "Fossil research", "mining", "Glacite Tunnels", "counter", task=t, linear=[1, 8, 10], icon="minecraft:bone_block", unit="fossils", wiki="Fossil Excavator", scope="player", req=[R("area.glacite_tunnels")],
    desc="Donate each unique fossil to the Research Center.", exclude=["stranded"])
t = task("corpse_milestones", "Corpse Milestones", "Skill Related", cap("Mining", "Corpse Milestones"))
add("mining.corpses", "Frozen Corpse milestones", "mining", "Glacite Tunnels", "tiered", [T(n, x) for n, x in enumerate(xps(pick("Mining", "Corpse Milestones")), 1)], t, icon="minecraft:blue_ice", unit="milestone",
    wiki="Frozen Corpse", scope="player", req=[R("area.glacite_tunnels")], desc="Loot Frozen Corpses in Glacite Mineshafts.", exclude=["stranded"])


def tree(prefix, cat, sub, perks, tier_obj, currency):
    for pid, p in perks.items():
        if p.get("maxLevel", 1) < 1: continue
        lore = [plain(re.sub(r"\{\w+\}", "X", l)) for l in p.get("lore", []) if isinstance(l, str)] if isinstance(p.get("lore"), list) else []
        add(f"{prefix}.{pid}", plain(p["name"]), cat, sub, "perk", [T(1, 0, "Unlocked"), T(p["maxLevel"], 0, "Maxed")] if p["maxLevel"] > 1 else [T(1, 0, "Unlocked")], icon="minecraft:emerald", unit="level",
            wiki=sub, src="neu", scope="player", req=[R(tier_obj, 1)], optional=True, desc=" ".join(lore)[:220] or None,
            note=f"Upgraded with {p['powder'].replace('_', ' ').title()}{'' if 'WHISPERS' in p.get('powder', '') else ' Powder'}." if p.get("powder") else None, exclude=["stranded"])


tree("mining.perk", "mining", "Heart of the Mountain", C["hotmlayout"]["hotm"]["perks"], "mining.hotm", "powder")

# ---------------------------------------------------------------- farming

G = C["garden"]
gr = [R("area.garden")]
t = task("anita", "Anita's Shop Upgrades", "Skill Related", cap("Farming", "Anita's Shop Upgrades"))
add("farming.anita.level_cap", "Farming level cap", "farming", "Anita's shop", "tiered", [T(n, 10, f"Farming {50 + n}") for n in range(1, 11)], t, icon="minecraft:golden_hoe", unit="level", wiki="Anita", scope="player")
add("farming.anita.drops", "Extra Farming Drops", "farming", "Anita's shop", "tiered", [T(n, 10) for n in range(1, 16)], t, icon="minecraft:wheat", unit="level", wiki="Anita", scope="player")
t = task("garden_level", "Garden Level", "Skill Related", cap("Farming", "Garden Level"))
add("garden.level", "Garden level", "farming", "Garden", "level", [T(n, 10 if n > 1 else 0) for n in range(1, 16)], t, curve=cum(G["garden_exp"]), icon="minecraft:grass_block", unit="level", wiki="Garden", req=gr, scope="coop", src="neu")
vis = [list(tb) for tb in wikitext.tables(page("The Garden/Visitor Milestones"))]
for key, name, tk, tbl in (("unique", "Unique visitors served", "Garden Visitors Served", vis[0]), ("offers", "Visitor offers accepted", "Offers Accepted", vis[1])):
    t = task("visitors_" + key, tk, "Skill Related", cap("Farming", tk))
    add("garden.visitors." + key, name, "farming", "Visitors", "counter", [T(int(num(clean(r[2]))), 3) for r in tbl[1:]], t, icon="minecraft:villager_spawn_egg", unit="visitors" if key == "unique" else "offers", wiki="Visitors", req=gr, scope="coop", menu=[tk])
t = task("crop_upgrades", "Crop Upgrades", "Skill Related", cap("Farming", "Crop Upgrades"))
t2 = task("crop_milestones", "Garden Crop Milestones Reached", "Skill Related", cap("Farming", "Garden Crop Milestones Reached"))
for k, n in CROPS.items():
    ic = "minecraft:" + CROP_ICON.get(k, k.lower())
    add("garden.upgrade." + k.lower(), n + " upgrade", "farming", "Crop upgrades", "tiered", [T(i, 1, cost={"other": f"{c:,} Copper"}) for i, c in enumerate(G["crop_upgrades"], 1)], t, icon=ic, unit="tier", wiki="Garden", req=gr, scope="coop", src="neu")
    add("garden.milestone." + k.lower(), n + " milestone", "farming", "Crop milestones", "counter", [T(c, 1) for c in cum(G["crop_milestones"][k])], t2, icon=ic, unit="crops", wiki="Garden", req=gr, scope="coop", src="neu")
t = task("garden_plots", "Garden Unlocked Plots", "Skill Related", cap("Farming", "Garden Unlocked Plots"))
pc = [x for g in ("beginner", "intermediate", "advanced", "expert") for x in G["plot_costs"][g]]
add("garden.plots", "Garden plots unlocked", "farming", "Garden", "tiered", [T(n, 5, cost={"items": [[c["item"], c["amount"]]]}) for n, c in enumerate(pc, 1)], t, icon="minecraft:oak_fence_gate", unit="plots", wiki="Garden", req=gr, scope="coop", src="neu")
t = task("composter", "Composter Upgrades", "Skill Related", cap("Farming", "Composter Upgrades"))
for k, ups in G["composter_upgrades"].items():
    add("garden.composter." + k, "Composter: " + k.replace("_", " "), "farming", "Composter", "tiered",
        [T(int(n), 1 if int(n) < 8 else 2 if int(n) < 14 else 3 if int(n) < 20 else 4, cost={"items": [[i.upper(), a] for i, a in u["items"].items()], "other": f"{u['copper']:,} Copper"}) for n, u in ups.items()], t,
        icon="minecraft:composter", unit="tier", wiki="Composter", req=gr, scope="coop", src="neu")
for key, name, tk, n, x, wk, ds in (("garden.greenhouse", "Greenhouse upgrades", "Greenhouse Upgrades", 20, 5, "Greenhouse", None), ("garden.visitor_upgrades", "Visitor upgrades", "Visitor Upgrades", 11, 5, "Visitors", None),
                               ("garden.dna", "DNA Analysis milestones", "DNA Analysis Milestones", 6, 15, "Greenhouse", "Analyse mutated plants in the Greenhouse.")):
    t = task(slug(tk), tk, "Skill Related", cap("Farming", tk))
    add(key, name, "farming", "Greenhouse" if "visitor" not in key else "Visitors", "tiered", [T(i, x) for i in range(1, n + 1)], t, icon="minecraft:glass", unit="upgrades", wiki=wk, req=gr, scope="coop", desc=ds)
t = task("farming_chips", "Farming Chips", "Skill Related", cap("Farming", "Farming Chips"))
for n in sorted({plain(i["name"]) for i in hyp.values() if i.get("category") == "GARDEN_CHIP"}):
    add("farming.chip." + slug(n), n, "farming", "Farming chips", "tiered", [T(1, 1, "Unlocked"), T(2, 15, "Epic"), T(3, 25, "Legendary")], t, icon=by_name.get(n.lower()), unit="stage", wiki=n, req=gr, scope="player")
t = task("sowdust", "Sowdust", "Skill Related", cap("Farming", "Sowdust"))
add("farming.sowdust", "Sowdust collected", "farming", "Garden", "counter", task=t, linear=[1_000_000, 250, 1], icon="minecraft:glowstone_dust", unit="sowdust", wiki="Sowdust", req=gr, scope="player")

# ---------------------------------------------------------------- fishing

t = task("trophy_fish", "Trophy Fish", "Skill Related", cap("Fishing", "Trophy Fish"))
TR = ["Bronze", "Silver", "Gold", "Diamond"]
tx, fx = xps(pick("Fishing", "Trophy Fish")), xps(pick("Fishing", "Trophy Frogs"))
ftab = {}
for r in next(wikitext.tables(page("Trophy Fish/List")))[1:]:
    c = [clean(x) for x in r]
    ftab[slug(c[1])] = c
for i in C["trophyfish"]:
    n = nm(i + "_BRONZE").replace(" BRONZE", "").replace(" Bronze", "")
    row = ftab.get(slug(n)) or ftab.get(slug(n.replace("-", " ")))
    if not row: warn("no trophy fish row for " + n)
    add("fishing.trophy." + i.lower(), n, "fishing", "Trophy Fish", "tiered", [T(k, x, TR[k - 1]) for k, x in enumerate(tx, 1)], t, icon=i + "_BRONZE", unit="rarity", wiki=n, scope="player",
        how=[row[3].replace("\n", " ")] if row else None, item=[i + "_" + x.upper() for x in TR], req=[R("area.crimson_isle")] if "area.crimson_isle" in AREA_REQ else None, exclude=["stranded"])
t = task("trophy_frogs", "Trophy Frogs", "Skill Related", cap("Fishing", "Trophy Frogs"))
for r in next(wikitext.tables(page("Trophy Frogs/List")))[2:]:
    c = [clean(x) for x in r]
    add("fishing.frog." + slug(c[1]), c[1], "fishing", "Trophy Frogs", "tiered", [T(k, x, TR[k - 1]) for k, x in enumerate(fx, 1)], t, icon="minecraft:frog_spawn_egg", unit="rarity", wiki="Trophy Frogs", scope="player",
        how=[c[3].replace("\n", " ") + f" Catch chance: {c[4]}."], req=[R("area.lotus_atoll")], exclude=["stranded"])
t = task("hub_fishing", "Hub Fishing Challenges", "Skill Related", cap("Fishing", "Hub Fishing Challenges"), menu=["Complete Hub Fishing Challenges"])
for r in pick("Fishing", "Hub Fishing Challenges"):
    n, x = r[3].split(":")
    add("fishing.hub." + slug(n), n + " (Hub)", "fishing", "Hub Fishing Challenges", "boss", [T(1, int(num(x)))], t, icon="minecraft:cod", wiki=n, scope="player", menu=[n], desc=f"Catch a {n} in the Hub for the first time.", exclude=["stranded"])
t = task("ship_parts", "Ship Parts", "Skill Related", cap("Fishing", "Ship Parts"))
for r in pick("Fishing", "Ship Parts"):
    n, x = r[3].split(":")
    add("fishing.ship." + slug(n), n, "fishing", "Ship", "unlock", [T(1, int(num(x)))], t, icon="minecraft:oak_boat", wiki="Ship", scope="player", menu=[n], desc="Apply this part to your Ship.", exclude=["stranded"])
t = task("ship_crew", "Ship Crew", "Skill Related", cap("Fishing", "Ship Crew"))
add("fishing.crew", "Ship crew recruited", "fishing", "Ship", "counter", task=t, linear=[1, 2, 10], icon="minecraft:villager_spawn_egg", unit="crew", wiki="Ship", scope="player", exclude=["stranded"])

# ---------------------------------------------------------------- foraging and hunting

rs = [r for r in pick("Foraging", "Heart of the Forest") if r[3].startswith("Tier")]
t = task("hotf", "Heart of the Forest", "Skill Related", 725)
add("foraging.hotf", "Heart of the Forest", "foraging", "Heart of the Forest", "level", [T(n, x) for n, x in enumerate(xps(rs), 1)], t, curve=cum(lv["HOTF"]), icon="minecraft:oak_sapling", unit="tier", wiki="Heart of the Forest",
    scope="player", src="neu", req=[R("area.moonglade_marsh")], desc="Talk to Hina in Tangleburg's Path, then earn HotF experience from Tree Gifts and contests.", exclude=["stranded"])
for p in ("Forest", "Desert"):
    t = task(p.lower() + "_whispers", p + " Whispers", "Skill Related", 620)
    add("foraging.whispers." + p.lower(), p + " Whispers (lifetime)", "foraging", "Whispers", "counter", powder_tiers(2400, 12_500_000, 3.75), t, icon="minecraft:echo_shard", unit="whispers", wiki=p + " Whispers", scope="player",
        req=[R("foraging.hotf", 1)] + ([R("area.torrhus_canyon")] if p == "Desert" else []), menu=[p + " Whispers"], exclude=["stranded"],
        note="Tracks whispers earned in total. " + TAIL.format(12_500_000))
t = task("cotf", "Center of the Forest", "Skill Related", cap("Foraging", "Center of the Forest"))
add("foraging.cotf", "Center of the Forest", "foraging", "Heart of the Forest", "tiered", [T(n, x) for n, x in enumerate(xps(pick("Foraging", "Center of the Forest")), 1)], t, icon="minecraft:oak_log", unit="level", wiki="Heart of the Forest",
    scope="player", req=[R("foraging.hotf", 5)], status="unverified", note="The required Heart of the Forest tier is assumed to mirror Peak of the Mountain and still needs an in-game check.", exclude=["stranded"])
t = task("tree_gifts", "Tree Gift Milestones", "Skill Related", cap("Foraging", "Tree Gift Milestones"))
add("foraging.tree_gifts", "Tree Gift milestones", "foraging", "Galatea", "tiered", [T(n, 4) for n in range(1, 22)], t, icon="minecraft:chest", unit="milestones", wiki="Tree Gift", scope="player", req=[R("area.moonglade_marsh")], exclude=["stranded"])
t = task("safari_milestones", "Safari Milestones", "Skill Related", cap("Foraging", "Safari Milestones"))
SAFARI = page("Andrea/UI")
for b in ("Cavern", "Forest", "Haunted", "Icy"):
    part = SAFARI[SAFARI.index(f"{{{{UI|{b} Biome"):]
    part = part[:part.index("\n}}")]
    ms = {}
    for line in part.split("\n"):
        m = re.search(r"Milestone ([IVX]+)[^\n]*?&b(\d+) SkyBlock XP.*?&6\\?/&e([\d.,]+k?)$", line)
        if m: ms[ROMAN[m.group(1)]] = (int(float(m.group(3).replace(",", "").rstrip("k")) * (1000 if m.group(3).endswith("k") else 1)), int(m.group(2)))
    if len(ms) != 10: warn(f"Safari {b}: {len(ms)} milestones found")
    add("hunting.safari." + b.lower(), f"{b} Biome milestones", "hunting", "Critter Safari", "counter", [T(ms[n][0], ms[n][1], f"Milestone {next(k for k, v in ROMAN.items() if v == n)}") for n in sorted(ms)], t, icon="minecraft:spyglass", unit="critters",
        wiki="Andrea", scope="player", req=[R("area.critter_safari")], menu=[b + " Biome Milestones"], how=[f"Catch critters in the {b} biome of the Critter Safari. Andrea at the entrance shows the progress."], exclude=["stranded"])
tree("foraging.perk", "foraging", "Heart of the Forest", C["hotflayout"]["hotf"]["perks"], "foraging.hotf", "whispers")

# Attributes and shards
t = task("attributes", "Attribute Levels", "Miscellaneous", cap("Attribute Levels"))
sm = json.loads((SHARDS / "manifest.json").read_text(encoding="utf8"))
shards = json.loads((SHARDS / "shards.json").read_text(encoding="utf8"))
noconsume = set(C["attribute_shards"]["unconsumable_attributes"])
for s in shards:
    if s["internalId"] in noconsume: continue
    need = cum(sm["shardsPerLevel"][s["rarity"]])
    eff = "".join((f"{p[0]:g} to {p[1]:g}{p[2]}" if isinstance(p[0], (int, float)) else p[0]) for p in s["effect"]).strip()
    how = list(dict.fromkeys(plain("".join(p[0] for p in h["text"])) for h in s["hunt"]))
    add("attribute." + s["id"].lower(), s["attribute"], "hunting", "Attributes: " + s["category"], "tiered", [T(n, 1, cost={"items": [[s["internalId"], sm["shardsPerLevel"][s["rarity"]][n - 1]]]}) for n in range(1, 11)], t,
        icon=s["internalId"], unit="level", wiki=s["attribute"], src="skyshards", scope="player", desc=eff, how=how or None, aliases=[s["name"] + " Shard", s["id"]], item=[s["internalId"]])
    objectives[-1]["rarity"] = s["rarity"].upper()
for k, n in (("combat", "Combat"), ("water", "Water"), ("forest", "Forest"), ("trap", "Trap"), ("salt", "Salt")):
    add("hunting.milestone." + k, f"{n} hunting milestones", "hunting", "Hunting milestones", "tiered", [T(i) for i in range(1, 29)], icon="minecraft:lead", unit="milestones", wiki="Hunting Milestones", scope="player")

# ---------------------------------------------------------------- miscellaneous

t = task("timecharms", "Timecharms", "Miscellaneous", cap("Timecharms"))
for r in next(wikitext.tables(page("Timecharms")))[1:]:
    c = [clean(x) for x in r]
    add("rift.timecharm." + slug(c[1]), c[1], "rift", "Timecharms", "unlock", [T(1, 100)], t, icon=by_name.get(c[1].lower(), "minecraft:clock"), wiki=c[1], scope="player", menu=[c[1]],
        how=["Found around " + c[2].replace("\n", ", ") + "."], req=[R("area.rift_dimension")], exclude=["stranded"])
souls = {k: len(v) for k, v in load("shrepo/constants/EnigmaSouls.json")["areas"].items()}
add("rift.enigma_souls", "Enigma Souls", "rift", "Collectibles", "counter", [T(n) for n in range(1, sum(souls.values()) + 1)], icon="minecraft:purple_dye", unit="souls", wiki="Enigma Soul", src="skyhanni", scope="player",
    desc="Hidden souls across the Rift, traded to Enigma.", how=[f"{k}: {n}" for k, n in souls.items()], req=[R("area.rift_dimension")], exclude=["stranded"])
t = task("powers", "Unlocking Powers", "Miscellaneous", cap("Unlocking Powers"))
stones = re.findall(r"^([A-Z_]+)(?:<br>)?$", page("Power Stones"), flags=re.M)
for s in dict.fromkeys(x for x in stones if x in hyp):
    add("power." + s.lower(), f"Power from {nm(s)}", "accessories", "Powers", "unlock", [T(1, 15, cost={"items": [[s, 9]]})], t, icon=s, wiki=nm(s), scope="player", item=[s], desc=f"Give 9 {nm(s)} to Maxwell to unlock its power.")
t = task("relays", "Upgraded Relays", "Miscellaneous", cap("Upgraded Relays"))
add("quest.relays", "9f™ Relay Towers", "quests", "Collectibles", "counter", task=t, linear=[1, 9, 5], icon="minecraft:lightning_rod", unit="relays", wiki="Abiphone", scope="player", desc="Repair 9f™ Relay Towers.", exclude=["stranded"])
t = task("taming_cap", "Taming Cap Increases", "Miscellaneous", cap("Taming Cap Increases"))
add("pets.taming_cap", "Taming level cap", "pets", "Pet milestones", "tiered", [T(n, 10, f"Taming {50 + n}") for n in range(1, 11)], t, icon="minecraft:bone", unit="increases", wiki="George", scope="player", desc="Trade George the pets he asks for to raise your Taming cap.")
t = task("hootie", "Hootie Upgrades", "Miscellaneous", cap("Hootie Upgrades"))
add("pets.hootie_slots", "Hootie training slots", "pets", "Pet milestones", "tiered", [T(1, 5, "Second slot"), T(2, 15, "Third slot")], t, icon="minecraft:feather", unit="slots", wiki="Hootie", scope="player", how=["Great Carrot Candy opens the second slot.", "Ultimate Carrot Candy opens the third slot."])
add("pets.hootie_coins", "Hootie coin milestones", "pets", "Pet milestones", "counter", task=t, linear=[1, 9, 5], icon="minecraft:feather", unit="milestones", wiki="Hootie", scope="player")
t = task("dojo", "The Dojo", "Miscellaneous", cap("The Dojo"))
rs = pick("The Dojo")
add("crimson.dojo", "Dojo belt", "crimson", "Dojo", "tiered", [T(n, x, r[1][1]) for n, (r, x) in enumerate(zip(rs, xps(rs)), 1)], t, icon="minecraft:leather_leggings", unit="belt", wiki="Dojo", scope="player", req=[R("area.crimson_isle")] if "area.crimson_isle" in AREA_REQ else None, exclude=["stranded"])
t = task("harp", "Harp Songs", "Miscellaneous", 236)
for song in dict.fromkeys(r[1][1] for r in pick("Harp Songs")):
    rs = pick("Harp Songs", song)
    add("quest.harp." + slug(song), song, "quests", "Melody's Harp", "tiered", [T(n, x, r[1][-1] + " score") for n, (r, x) in enumerate(zip(rs, xps(rs)), 1)], t, icon="minecraft:note_block", unit="stage", wiki="Melody's Harp", scope="player", exclude=["stranded"])
t = task("abiphone", "Abiphone Contacts", "Miscellaneous", cap("Abiphone Contacts"))
for n, a in C["abiphone"].items():
    rq = [re.sub(r"^\s*[-•]\s*", "", plain(x)) for x in a["requirement"]]
    rq = [x for x in rq if x and not x.lower().startswith("no requirement")]
    add("abiphone." + slug(n), n, "quests", "Abiphone contacts", "unlock", [T(1, 10)], t, icon="minecraft:player_head", wiki=n, src="neu", scope="player", how=rq or ["Talk to them with an Abiphone in your inventory."], exclude=["stranded"])
for g, sub in (("Community Shop", None),):
    t = task("community_shop", "Community Shop", "Miscellaneous", 120, menu=["Community Shop Upgrades"])
    for up_ in dict.fromkeys(r[1][1] for r in pick("Community Shop")):
        rs = pick("Community Shop", up_)
        add("shop." + slug(up_), up_, "minions" if up_ in ("Island Size", "Minion Slots", "Guests Limit") else "quests", "Private island" if up_ in ("Island Size", "Guests Limit", "Minion Slots") else "Bank and shop upgrades",
            "tiered", [T(n, x) for n, x in enumerate(xps(rs), 1)], t, icon="minecraft:emerald", unit="tier", wiki="Community Shop", scope="coop", req=[{"level": 3}], desc="Profile upgrade from Elizabeth in the Community Shop.")
t = task("personal_bank", "Personal Bank Upgrades", "Miscellaneous", cap("Personal Bank Upgrades"))
add("bank.personal", "Personal Bank", "quests", "Bank and shop upgrades", "tiered", [T(n, x, "Tier " + r) for n, x, r in zip((1, 2, 3), xps(pick("Personal Bank Upgrades")), ("II", "III", "IV"))], t, icon="minecraft:ender_chest", unit="upgrades", wiki="Personal Bank",
    scope="player", req=[R("collection.emerald", next(o for o in objectives if o["id"] == "collection.emerald")["tiers"][6]["at"])])
for f in ("Mage", "Barbarian"):
    t = task(f.lower() + "_reputation", f + " Reputation", "Miscellaneous", cap(f + " Reputation"))
    add("crimson.reputation." + f.lower(), f + " reputation", "crimson", "Factions", "counter", [T(a, x, l) for a, x, l in zip((1000, 3000, 7000, 12000), xps(pick(f + " Reputation")), ("Friendly", "Trusted", "Honored", "Hero"))], t,
        icon="minecraft:blaze_rod" if f == "Mage" else "minecraft:iron_axe", unit="reputation", wiki="Reputation", scope="player", req=[R("area.crimson_isle")] if "area.crimson_isle" in AREA_REQ else None, exclude=["stranded"])
for key, name, tk, n, x, cat, sub, ic, wk, ds in (
        ("foraging.starlyn", "Starlyn Sister levels", "Starlyn Sisters Levels", 8, 5, "foraging", "Galatea", "sunflower", "Agatha", "Take part in Starlyn contests on Galatea."),
        ("foraging.beacon", "Moonglade Beacon signal strength", "Beacon Tiers", 8, 5, "foraging", "Galatea", "beacon", "Moonglade Beacon", None),
        ("fishing.fish_family", "Fish Family members shown", "Fish Family", 15, 3, "fishing", "Collectibles", "tropical_fish", "Fish Family", "Show Coral unique Fish Family members.")):
    t = task(slug(tk), tk, "Miscellaneous", cap(tk))
    add(key, name, cat, sub, "counter", task=t, linear=[1, n, x], icon="minecraft:" + ic, unit="", wiki=wk, scope="player", desc=ds, exclude=["stranded"])
t = task("carrolyn", "Carrolyn's Exportable Crops", "Miscellaneous", cap("Carrolyn's Exportable Crops"))
for r in next(wikitext.tables(page("Carrolyn")))[1:]:
    n = clean(r[0])
    add("farming.export." + slug(n), "Export " + n, "farming", "Exportable crops", "counter", [T(3000, 5, None, [clean(r[2]).split("\n")[0].strip("* ") + " bonus"])], t, icon=by_name.get(n.lower(), "minecraft:hay_block"), unit="delivered", wiki="Carrolyn", scope="player",
        desc=f"Bring 3,000 {n} to Carrolyn.", menu=[n], exclude=["stranded"])

# ---------------------------------------------------------------- story

t = task("rift_guide", "Rift Guide", "Story", cap("Rift Guide"))
rtext, rn = page("Rift Guide"), []
for sec in re.split(r"\n\|-\|", "\n" + rtext.split("<tabber>", 1)[1].split("== Enigma")[0]):
    where = sec.split("=", 1)[0].replace("|-|", "").strip()
    for tb in wikitext.tables(sec):
        for r in tb[1:]:
            rn.append((where, [clean(c) for c in r]))
guide_ids = {k: [y for x in z for y in (x.get("tasks") or [x]) if y.get("id")] for k, z in load("neu/constants/rift_guide.json").items()}
api_of = {}
for z in guide_ids.values():
    for g_ in z: api_of.setdefault(slug(re.sub("^(Enigma|Soul): ", "", g_["name"])), []).append(g_["id"])
listed = json.loads((ROOT / "tools/curated/rift_objectives.json").read_text(encoding="utf8"))["ids"]
rseen, used_ids = collections.Counter(), set()
for where, c in rn:
    if c[1] == "Eleanor": continue  # one wiki row for the five Eleanor tasks the game counts
    b = "rift.guide." + slug(where) + "." + slug(c[1])
    rseen[b] += 1
    o = add(b + (f"_{rseen[b]}" if rseen[b] > 1 else ""), c[1], "rift", where, "quest", [T(1, 3)], t, icon="minecraft:mycelium", wiki="Rift Guide", scope="player", desc=c[2], how=[c[3]] if len(c) > 3 else None,
        req=[R("area.rift_dimension")], exclude=["stranded"])
    ids_ = [x for x in api_of.get(slug(c[1]), []) if x not in used_ids]
    if not ids_:  # spelling differs between the wiki and the game data; the zone and most words must still agree
        words = set(slug(c[1]).split("_")) - {"the", "eye", "s"}
        near = [g_["id"] for k_, z_ in guide_ids.items() if slug(k_)[:6] == slug(where)[:6] for g_ in z_ if g_["id"] not in used_ids and words and any(w_[:5] in slug(g_["name"]).replace("8th", "eighth").replace("7th", "seventh").replace("gillman", "gill_man") for w_ in words if len(w_) > 3)]
        ids_ = near if len(near) == 1 else []
    if ids_: o["api"] = ids_[0]; used_ids.add(ids_[0])
ZONES = {g_["id"]: k.replace("_", " ").title() for k, z in guide_ids.items() for g_ in z}
NAMES = {g_["id"]: g_ for z in guide_ids.values() for g_ in z}
for x in dict.fromkeys(listed + list(NAMES)):
    if x in used_ids: continue
    g_ = NAMES.get(x)
    nice = x.replace("rift_", "").replace("_", " ").title()
    o = add("rift.objective." + x[5:], g_["name"] if g_ else "Rift objective: " + nice, "rift", ZONES.get(x, "Other Rift objectives"), "quest", [T(1, 3)], t, icon="minecraft:mycelium", wiki="Enigma Soul" if "enigma" in x or "soul" in x else "Rift Guide", src="neu", scope="player",
            desc=g_["description"] if g_ else "Counted by the game as a Rift Guide objective. Its name comes from the game's internal id.", req=[R("area.rift_dimension")], exclude=["stranded"])
    o["api"] = x
if len([o for o in objectives if o.get("task") == "rift_guide"]) * 3 != tasks["rift_guide"]["cap"]:
    warn(f"Rift Guide: {len([o for o in objectives if o.get('task') == 'rift_guide'])} objectives at 3 XP against a cap of {tasks['rift_guide']['cap']}")
t = task("chapters", "Chapters", "Story", cap("Chapters"))
CH = {"Golemforge": ("mining", "area.golemforge"), "Deep Caverns": ("mining", "area.deep_caverns"), "Fishing Outpost": ("fishing", None), "Backwater Bayou": ("fishing", "area.backwater_bayou"), "Lotus Atoll": ("fishing", "area.lotus_atoll"),
      "Moonglade Marsh": ("foraging", "area.moonglade_marsh"), "Torrhus Canyon": ("foraging", "area.torrhus_canyon")}
for loc, (cat, rq) in CH.items():
    prev = None
    for sec in re.split(r"\n?\|-\|", page("Chapters/" + loc)):
        m = re.match(r"\s*Chapter (\w+)\s*=", sec)
        if not m: continue
        n = int(m.group(1)) if m.group(1).isdigit() else ROMAN.get(m.group(1), 0)
        steps, xp, rew = [], 0, []
        for tb in wikitext.tables(sec):
            done = False
            for r in tb:
                c = [clean(x) for x in r]
                if re.match(r"Chapter .* Rewards", c[0]): done = True; continue
                if done or re.search(r"\{\{(?:SBXP|SkyBlock XP)", r[0]):
                    rew = [l.strip("* ") for l in re.split(r"\n+", c[0]) if l.strip()]
                    x = re.search(r"\{\{(?:SBXP|SkyBlock XP)\|\+?(\d+)", r[0]); xp = int(x.group(1)) if x else 0
                    rew = [l for l in rew if l != f"+{xp}"]
                    break
                if c[0] and c[0] not in ("Task",) and len(c) > 1: steps.append(c[0] + (": " + c[1].split("\n")[0] if c[1] else ""))
        if not steps: warn(f"no steps for {loc} chapter {n}"); continue
        i = f"chapter.{slug(loc)}.{n}"
        add(i, f"{loc}: Chapter {n}", "quests", "Chapters", "quest", [T(1, xp, None, rew)], t, icon="minecraft:book", wiki="Chapters", scope="player", steps=steps,
            req=([R(prev)] if prev else [R(rq)] if rq and rq in AREA_REQ else None), exclude=["stranded"], menu=[f"Complete {loc} Chapter {n}"])
        prev = i
t = task("objectives", "Complete Objectives", "Story", cap("Complete Objectives"))
qs = page("Quests")
qb = qs[qs.find("== Quest Log Quests =="):qs.find("== Removed Quests ==")]
for sec in re.split(r"\n(?==== )", qb):
    m = re.match(r"=== (.+?) ===", sec)
    if not m: continue
    for tb in wikitext.tables(sec):
        for r in tb[1:]:
            c = [clean(x) for x in r]
            name = c[0].split("\n")[-1].strip()
            name = re.sub(r"^(?:Paper|[A-Z]\w+ Head|Fairy Soul)\s+", "", name)
            if not name or name == "Find all Fairy Souls": continue
            x = re.search(r"\{\{(?:SBXP|SkyBlock XP)\|\+?(\d+)", r[4]) if len(r) > 4 else None
            same = [o for o in objectives if o["id"].startswith("quest.log." + slug(name)) and o["name"].split(" (")[0] == name]
            if same: name += f" ({c[2].split(chr(10))[0]})" if len(same) == 1 and c[2] else f" ({len(same) + 1})"
            add("quest.log." + slug(name), name, "quests", "Quest log: " + m.group(1), "quest", [T(1, int(x.group(1)) if x else 0)], t if x else None, icon="minecraft:paper", wiki="Quests", scope="player", desc=c[1].replace("\n", " ")[:400],
                how=["Where: " + c[2].replace("\n", ", ")] + (["Talk to: " + c[3].replace("\n", ", ")] if len(c) > 3 and c[3] not in ("", "Bc", "bc") else []), menu=[name], exclude=["stranded"])

# ---------------------------------------------------------------- consumables

detail = {}
for r in next(wikitext.tables(page("Consumables")))[1:]:
    c = [clean(x) for x in r]
    detail[slug(c[1])] = c
for r in [r for r in rows if r[0] == "Consumables"]:
    n = r[1][0]
    x, top = xps([r])[0], int(num(r[4]))
    t = task("consume_" + slug(n), n, "Consumables", top)
    c = detail.get(slug(n))
    if not c: warn("no consumable details for " + n)
    how = [re.sub(r"\s*-{4}\s*", " / ", re.sub(r"\s*\n\s*", " ", c[5])).strip(" /")[:260]] if c else None
    add("consumable." + slug(n), n, "quests", "Permanent consumables", "counter", task=t, linear=[1, top // x, x], icon=by_name.get(n.lower().replace("’", "'"), "minecraft:honey_bottle"), unit="uses", wiki=n, scope="player", how=how,
        desc=("Permanent effect: " + re.sub(r"\s*\n\s*", " ", c[3]).replace("*", "").strip()[:160]) if c and c[3] not in ("bc",) else None, item=[by_name[n.lower()]] if n.lower() in by_name else None, menu=[n])

# ---------------------------------------------------------------- items: gear, accessories and the recipes behind them

GEAR = {"HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS", "SWORD", "LONGSWORD", "BOW", "AXE", "PICKAXE", "DRILL", "GAUNTLET", "FARMING_TOOL", "FISHING_ROD", "FISHING_ROD_PART", "WAND", "NECKLACE", "CLOAK", "BELT", "GLOVES", "BRACELET",
        "DEPLOYABLE", "SPADE", "SHEARS", "VACUUM", "WATERING_CAN", "TRAP", "LASSO", "FISHING_NET", "CHISEL"}
FL = {"CATACOMBS": "dungeon.floors", "MASTER_CATACOMBS": "dungeon.master"}
KT = {"NONE": 1, "HOT": 2, "BURNING": 3, "FIERY": 4, "INFERNAL": 5}
ALIAS = {"zombie": "zombie", "spider": "spider", "wolf": "wolf", "enderman": "enderman", "blaze": "blaze", "vampire": "vampire"}
coll_ids = {i: "collection." + slug(c["name"]) for g in collections_api.values() for i, c in g["items"].items()}
coll_obj = {o["id"]: o for o in objectives if o["id"].startswith("collection.")}
unmapped = collections.Counter()


def requirement(r):
    k = r["type"]
    if k == "SKILL": return R("skill." + r["skill"].lower(), r["level"])
    if k == "SLAYER": return R("slayer." + r["slayer_boss_type"], r["level"])
    if k == "DUNGEON_TIER": return R(FL.get(r["dungeon_type"], "dungeon.floors"), r["tier"] + (1 if r["dungeon_type"] == "CATACOMBS" else 0))
    if k == "DUNGEON_SKILL": return R("dungeon.catacombs", r["level"])
    if k == "KUUDRA_COMPLETION" and r["kuudra_tier"] in KT: return R("kuudra.tiers", KT[r["kuudra_tier"]])
    if k == "GARDEN_LEVEL": return R("garden.level", r["level"])
    if k == "HEART_OF_THE_MOUNTAIN": return R("mining.hotm", r["tier"])
    if k == "COLLECTION" and r["collection"] in coll_ids:
        o = coll_obj[coll_ids[r["collection"]]]
        if r["tier"] <= len(o["tiers"]): return R(o["id"], o["tiers"][r["tier"] - 1]["at"])
    if k == "CRIMSON_ISLE_REPUTATION": return R("crimson.reputation." + {"BARBARIANS": "barbarian", "MAGES": "mage"}.get(r["faction"], "mage"), r["reputation"])
    if k in ("ANY_OF", "ONE_OF"): return {"any": [requirement(x) for x in r["requirements"]]}
    if k == "PROFILE_TYPE": return {"mode": "stranded" if r["profile_type"] == "ISLAND" else r["profile_type"].lower()}
    if k == "CHAPTER_TIER": return R("chapter." + {"lotus": "lotus_atoll"}.get(r["chapter"], r["chapter"]) + "." + str(r["tier"]))
    unmapped[k] += 1
    if k == "TROPHY_FISHING": return {"text": f"{r['reward'].title()} {'Trophy Frog' if r['trophy_type'] == 'FROG' else 'Trophy Fish'} reward"}
    return {"text": k.replace("_", " ").capitalize() + (" " + str(r.get("level") or r.get("mode") or r.get("minimum_age") or "")).rstrip()}


SLN = {"zombie": "zombie", "spider": "spider", "wolf": "wolf", "enderman": "enderman", "blaze": "blaze", "vampire": "vampire"}


def craft_req(i):
    """Recipe requirement as published in the item repository, e.g. 'Iron Ingot VII' or 'Zombie Slayer 3'."""
    x = req_text(i)
    if not x: return None
    m = re.fullmatch(r"(\w+) Slayer (?:LVL )?(\d+)", x)
    if m and m.group(1).lower() in SLN: return R("slayer." + m.group(1).lower(), int(m.group(2)))
    m = re.fullmatch(r"(.+?) ([IVXL]+|\d+)", x)
    if m:
        n = ROMAN.get(m.group(2)) or (int(m.group(2)) if m.group(2).isdigit() else 0)
        cid = coll_by_name.get(m.group(1).lower())
        o = coll_obj.get(cid)
        if o and 0 < n <= len(o["tiers"]): return R(cid, o["tiers"][n - 1]["at"])
        if m.group(1).lower() in {s["name"].lower() for s in SK.values()}: return R("skill." + m.group(1).lower(), n)
        if m.group(1).lower() in ("heart of the mountain", "hotm"): return R("mining.hotm", n)
        if m.group(1).lower() in ("heart of the forest", "hotf"): return R("foraging.hotf", n)
    return {"text": x}


prestige = {}  # Crimson armor and similar: the next tier is made from the previous one
for h_ in hyp.values():
    p_ = h_.get("prestige") or {}
    if p_.get("item_id") in hyp:
        prestige[p_["item_id"]] = ["prestige", 1, [[h_["id"], 1]] + [[c["item_id"] if c["type"] == "ITEM" else "ESSENCE_" + c["essence_type"], c["amount"]] for c in p_.get("costs", []) if c["type"] in ("ITEM", "ESSENCE")]]


def recipe(i):
    if i in prestige: return prestige[i]
    d = neu.get(i)
    if not d: return None
    cand = ([dict(d["recipe"], type="crafting")] if d.get("recipe") else []) + [r for r in d.get("recipes", []) if r.get("type") in ("crafting", "forge")]
    for r in cand:
        if r.get("overrideOutputId", i) != i: continue
        q = collections.Counter()
        vals = r["inputs"] if r["type"] == "forge" else [r.get(a + b, "") for a in "ABC" for b in "123"]
        for v in vals:
            if not v: continue
            a, _, n = v.rpartition(":") if re.search(r":[\d.]+$", v) else (v, "", "1")
            q[a] += int(float(n))
        if q: return [r["type"], int(r.get("count", 1) or 1), [[a, n] for a, n in q.items()]] + ([r["duration"]] if r.get("duration") else [])
    return None


items = {}


def item(i, full):
    if i in items and (not full or items[i].get("full")): return
    h, d = hyp.get(i), neu.get(i)
    if not h and not d: return
    e = {"n": nm(i)}
    if h:
        if h.get("tier"): e["t"] = h["tier"]
        ic = icons.icon(h)
    else:
        m = re.search(r"texture/([0-9a-f]+)", d["nbttag"])
        ic = {"item": d["itemid"] if d["itemid"] != "minecraft:skull" else "minecraft:player_head"}
        mm = re.search(r'textures:\[0:\{.*?Value:\\?"([A-Za-z0-9+/=]+)', d["nbttag"])
        if mm:
            import base64
            raw = base64.b64decode(mm.group(1) + "==").decode("utf8", "replace")
            tx_ = re.search(r"texture/([0-9a-f]+)", raw)
            if tx_: ic["skin"] = tx_.group(1)
    e["i"] = {"item": ic["item"].replace("minecraft:", ""), **{k: v for k, v in ic.items() if k != "item"}}
    if e["i"] == {"item": "paper"}: del e["i"]
    if full and h:
        e["full"] = 1
        e["c"] = h.get("category")
        st = {k.lower(): intish(round(v, 2)) for k, v in h.get("stats", {}).items() if isinstance(v, (int, float))}
        if h.get("tiered_stats") and not st:
            st = {k.lower(): v[0] for k, v in h["tiered_stats"].items() if v}
        if st: e["s"] = st
        rq = [requirement(r) for r in h.get("requirements", []) + h.get("catacombs_requirements", [])]
        if rq: e["r"] = [json.loads(x) for x in dict.fromkeys(json.dumps(x) for x in rq)]
        if h.get("dungeon_item"): e["d"] = 1
        if h.get("soulbound"): e["sb"] = h["soulbound"]
        if h.get("origin"): e["o"] = h["origin"]
        if h.get("upgrade_costs"):
            e["u"] = [[[c.get("essence_type") and "ESSENCE_" + c["essence_type"] or c.get("item_id", "?"), c["amount"]] for c in s if c.get("amount")] for s in h["upgrade_costs"]]
        if h.get("gemstone_slots"): e["g"] = len(h["gemstone_slots"])
    cr = craft_req(i) if d else None
    if cr: e["cr"] = cr
    rc = recipe(i)
    if rc: e["rec"] = rc
    if d:
        shops, drops = [], []
        for r in d.get("recipes", []):
            if r.get("type") == "drops": pass
        if full:
            txt = [plain(l) for l in d["lore"]]
            ob = h.get("obtainment") if h else None
            if ob: e["ob"] = re.sub(r"\{recipe_unlock:[^}]*\}", cr_name(cr) or "a collection or slayer", plain(ob))[:240]
    items[i] = e
    if rc:
        for a, _ in rc[2]: item(a, False)


def cr_name(cr):
    if not cr: return None
    if "text" in cr: return cr["text"]
    o = next((o for o in objectives if o["id"] == cr.get("obj")), None)
    if not o: return None
    return o["name"] + " " + (str(cr["at"]) if o["type"] == "level" else next((str(n) for n, t_ in enumerate(o.get("tiers", []), 1) if t_["at"] == cr["at"]), ""))


# Items sold by NPCs or dropped by mobs, indexed by result.
sold, dropped = collections.defaultdict(list), collections.defaultdict(list)
for i, d in neu.items():
    for r in d.get("recipes", []):
        if r.get("type") == "npc_shop":
            rid = re.sub(r":[\d.]+$", "", r["result"])
            cost = [(re.sub(r":[\d.]+$", "", c), num(c.rpartition(":")[2]) if ":" in c else 1) for c in r["cost"]]
            sold[rid].append((re.sub(r"\s*\(.*?\)", "", plain(d["displayname"])), cost))
        elif r.get("type") == "drops":
            for dr in r.get("drops", []):
                rid = re.sub(r":[\d.]+$", "", dr.get("id", ""))
                if rid: dropped[rid].append((plain(r["name"]), plain(str(dr.get("chance", "")))))
sys.setrecursionlimit(5000)


def obtainable(i):
    """Admin and unreleased items are in the resource too. Anything a player can get leaves at least one trace."""
    h = hyp[i]
    return bool(h.get("museum_data") or h.get("museum") or recipe(i) or sold.get(i) or dropped.get(i) or h.get("obtainment") or i in prices_seen or i in neu or i in prestige)


prices_seen = set(load("hypixel-bazaar.json")["products"]) if (CACHE / "hypixel-bazaar.json").exists() else set()
hidden = [i for i, h in hyp.items() if h.get("category") in GEAR and not obtainable(i)]
for i, h in hyp.items():
    if h.get("category") in GEAR and obtainable(i) or h.get("category") == "ACCESSORY": item(i, True)
for o in objectives:
    for c in [o.get("icon"), *(o.get("item") or [])]:
        if c and not c.startswith("minecraft:"): item(c, False)
    for tt in o.get("tiers", []):
        c = tt.get("cost") or {}
        if c.get("item"): item(c["item"], False)
        for a, _ in c.get("items", []): item(a, False)
for i, e in items.items():
    how = []
    for npc, cost in sold.get(i, [])[:2]:
        how.append("Buy from " + npc + " for " + ", ".join(f"{intish(n):,} {'coins' if a in ('SKYBLOCK_COIN', 'coins') else nm(a)}" for a, n in cost))
        if len(cost) == 1 and cost[0][0] == "SKYBLOCK_COIN": e["npc"] = intish(cost[0][1])
    for mob, ch in dropped.get(i, [])[:3]:
        how.append("Drops from " + mob + (f" ({ch})" if ch else ""))
    if how: e["how"] = how
    e.pop("full", None)

# Finish minions now that craft requirements can be resolved.
for o in objectives:
    b = o.pop("_base", None)
    if b:
        cr = craft_req(b)
        if cr: o["req"] = [cr]
        elif nm(b).lower() in unlocks: o["req"] = [R(*[(c, coll_obj[c]["tiers"][n - 1]["at"]) for c, n in [unlocks[nm(b).lower()]]][0])]
    if o["cat"] in ("museum", "accessories") and o.get("icon") not in items: o["icon"] = "minecraft:paper"
    if o.get("icon") and not o["icon"].startswith("minecraft:") and o["icon"] not in items:
        warn(f"icon missing: {o['id']} -> {o['icon']}"); o["icon"] = "minecraft:paper"
    if not o.get("icon"): o["icon"] = "minecraft:paper"

# ---------------------------------------------------------------- item upgrades

KEYS = {"speed": "walk_speed", "crit_chance": "critical_chance", "crit_damage": "critical_damage", "bonus_attack_speed": "attack_speed", "ability_damage": "ability_damage_percent", "trophy_chance": "trophy_fish_chance"}
upgrades = {"reforges": [], "gems": {}, "enchants": {}, "exclusive": [], "maxEnchant": {}}
SHORT = ("RUBY", "AMETHYST", "SAPPHIRE", "JASPER", "JADE", "TOPAZ", "AMBER", "AQUAMARINE", "CITRINE", "PERIDOT", "ONYX", "OPAL")
for src_, key_ in (("reforges", None), ("reforgestones", "internalName")):
    for r in load(f"neu/constants/{src_}.json").values():
        ty = r.get("itemTypes")
        if not isinstance(ty, str) or not r.get("reforgeStats"): continue
        st = {q: {KEYS.get(k, k): v for k, v in m.items() if isinstance(v, (int, float)) and v} for q, m in r["reforgeStats"].items() if isinstance(m, dict)}
        cost = r.get("reforgeCosts")
        upgrades["reforges"].append({k: v for k, v in {"id": slug(r["reforgeName"]), "name": r["reforgeName"], "types": ty.split("/"), "stats": st, "stone": r.get(key_) if key_ else None, "stoneName": nm(r[key_]) if key_ else None, "cost": cost if isinstance(cost, dict) else None,
                                                       "ability": isinstance(r.get("reforgeAbility"), (str, dict)) or None}.items() if v})
for k, g in load("neu/constants/gemstones.json")["gemstoneTypes"].items():
    if g.get("stats", {}).get("FINE"): upgrades["gems"][k] = {"stat": slug(g["statName"]), "fine": g["stats"]["FINE"]}
en = load("neu/constants/enchants.json")
known = {re.sub(r"_\d+$", "", i[len("ENCHANTMENT_"):]).lower(): 0 for i in prices_seen if i.startswith("ENCHANTMENT_")}
for i in prices_seen:
    m = re.fullmatch(r"ENCHANTMENT_(.+)_(\d+)", i)
    if m: known[m.group(1).lower()] = max(known.get(m.group(1).lower(), 0), int(m.group(2)))
for cat_, l in en["enchants"].items(): upgrades["enchants"][cat_] = sorted({e.lower() for e in l if e.lower() in known})
upgrades["maxEnchant"] = {k: v for k, v in sorted(known.items()) if any(k in l for l in upgrades["enchants"].values())}
book, stars_ = re.sub(r"\s+", " ", page("Hot Potato Book")), re.sub(r"\s+", " ", page("Upgrade Star"))
for text_, need in ((book, "{{Stat|hp|+4}}<br>{{Stat|def|+2}}"), (book, "{{Stat|str}} | {{Red|+2}}"), (book, "{{Stat|dmg}} | {{Red|+2}}"), (stars_, "{{Green|+2%}} stat boost"), (stars_, "{{Green|+10%}} stat boost")):
    if need not in text_: warn("item upgrade facts changed on the wiki: " + need)
upgrades["bookWeapon"], upgrades["bookArmor"] = {"damage": 2, "strength": 2}, {"health": 4, "defense": 2}
upgrades["star"], upgrades["starDungeon"] = 0.02, 0.1
upgrades["exclusive"] = [[e.lower() for e in p_] for p_ in en["enchant_pools"]]

# ---------------------------------------------------------------- how to get it

VERBS = re.compile(r"\b(obtain|found|spawn|drop(?:s|ped)?\b|bought|purchas|reward|craft|forg(?:e|ed|ing)\b|fished|catch|caught|unlock|breaking|killing|slaying|defeating|mined|summon|trad(?:e|ing)\b|fusing|harvested|reaching|completing|claimed|accessed|located|given|can be given|sold by|chopp)", re.I)
JUNK = re.compile(r"\{\||\$|\|\||==|\[\[|\}\}|File:|Infobox|\bRow\b|  |^[a-z]|http|\bupcoming\b|\bremoved\b|\bformerly\b|previously|was added|Raffle of the Century|See the |\( ?\)|\bby the wiki\b|&|^\W")


def prose(text, limit):
    out = []
    for line in clean(text).split("\n"):
        line = line.strip("*#: ").strip()
        if line.startswith(("!", "|", "=", "{")): continue
        for q in re.split(r"(?<=[.!]) (?=[A-Z])", line):
            if 25 <= len(q) <= 260 and q.endswith((".", "!")) and VERBS.search(q) and not JUNK.search(q) and q not in out: out.append(q)
    return out[:limit]


def wiki_how(title, limit=3):
    """Sentences of the wiki page that say how something is obtained, from its own section when there is one."""
    v = HOWPAGES.get(title)
    if not v: return []
    t_ = re.sub(r"<!--.*?-->", "", v["text"], flags=re.S)
    parts = re.split(r"^(==[^=\n]+==)\s*$", t_, flags=re.M)
    lead, found = prose(re.sub(r"\{\{(?:Infobox|Vanilla)[\s\S]*?\n\}\}", "", parts[0]), 2), []
    for h, body in zip(parts[1::2], parts[2::2]):
        if re.search(r"Obtain|Spawn|Location|Acqui|Unlock|Source|Summon|Collection", h): found += prose(body, limit)
    return list(dict.fromkeys(found or lead))[:limit]


CURATED_HOW = json.loads((ROOT / "tools/curated/how.json").read_text(encoding="utf8"))
HOWPAGES = wikifetch.pages(sorted({w_ for o in objectives if not o.get("how") for w_ in (o.get("wiki"), o["name"], *([o["name"] + " Pet"] if o["cat"] == "pets" else [])) if w_}))
shared = collections.Counter(o.get("wiki") for o in objectives)
howsrc = collections.Counter()
for o in objectives:
    if o.get("how"): howsrc["own"] += 1; continue
    got = next((h for pre, h in sorted(CURATED_HOW["how"].items(), key=lambda e: -len(e[0])) if o["id"] == pre or o["id"].startswith(pre.rstrip(".") + ".")), None)
    lines_ = []
    if got: lines_ += [l.replace("{name}", o["name"]) for l in got]
    elif o["cat"] == "pets": lines_ += wiki_how(o["name"] + " Pet") or wiki_how(o["name"])
    elif o.get("wiki") and shared[o["wiki"]] <= 3: lines_ += wiki_how(o["wiki"])
    elif HOWPAGES.get(o["name"]): lines_ += wiki_how(o["name"])
    if lines_: o["how"] = lines_; howsrc["curated" if got else "wiki"] += 1
    else: howsrc["none"] += 1
print("instructions", dict(howsrc))

# ---------------------------------------------------------------- SkyBlock Guide stages

index = {}
for o in objectives:
    index.setdefault((o["cat"], slug(o["name"])), o)
bycat = lambda pre: {slug(o["name"]): o for o in objectives if o["id"].startswith(pre)}
idx = {"collection": bycat("collection."), "minion": bycat("minion."), "skill": bycat("skill."), "museum": bycat("museum."), "pet": bycat("pet."), "essence": bycat("essence."), "boss": {slug(k): next(o for o in objectives if o["id"] == v) for k, v in coll_by_name.items() if v.startswith("boss.")},
       "slayer": {slug(o["name"]): o for o in objectives if o["cat"] == "slayers"}, "harp": bycat("quest.harp."), "abiphone": bycat("abiphone."), "class": bycat("dungeon.class."), "trophy": bycat("fishing.trophy."), "hub": bycat("fishing.hub."), "dragon": bycat("combat.dragon."), "timecharm": bycat("rift.timecharm.")}
accidx = {slug(nm(i)): (o, n) for o in objectives if o["id"].startswith("accessory.") for n, i in enumerate(o["item"], 1)}
museum_alias = {slug(nm(i)): o for o in objectives if o["id"].startswith("museum.") for i in o["item"]}
RN = re.compile(r"^(.*?)[ -]+(?:LVL )?([IVXLC]+|\d+)$")
guide, unresolved, resolved = [], collections.Counter(), 0
stage_text = page("SkyBlock Guide")
desc = {clean(r[0]): clean(r[1]).split("\n") for r in next(wikitext.tables(stage_text))[1:]}


byid = {o["id"]: o for o in objectives}
ALIAS = json.loads((ROOT / "tools/curated/guide_alias.json").read_text(encoding="utf8"))
PREFIX = {"Complete Golemforge": "golemforge", "Complete Deep Caverns": "deep_caverns", "Complete Fishing Outpost": "fishing_outpost"}


def whole(oid):
    """Every tier of an objective."""
    o = byid.get(oid)
    return [[oid, o["tiers"][-1]["at"] if o.get("tiers") else o["linear"][0] * o["linear"][1]]] if o else []


def special(kind, title, text):
    """Entries that name their target in the title or cover several objectives. -> list of [objective, value]"""
    m = RN.match(title)
    base, n = (m.group(1).strip(), ROMAN.get(m.group(2)) or (int(m.group(2)) if m.group(2).isdigit() else None)) if m else (title, None)

    def tier(oid, k):
        t_ = byid.get(oid, {}).get("tiers") or []
        return [[oid, t_[k - 1]["at"]]] if k and k <= len(t_) else []
    for pre, area in PREFIX.items():
        if kind.startswith(pre + " Chapter") and n: return whole(f"chapter.{area}.{n}")
    if kind == "Slayer Level Up" and base.split()[0] in [k.title() for k in ("zombie", "spider", "wolf", "enderman", "blaze", "vampire")]: return tier("slayer." + base.split()[0].lower(), n)
    if kind == "Defeat Slayers": return next((tier(o["id"], n) for o in objectives if o["id"].startswith("slayer.") and o["id"].endswith(".boss") and slug(o["name"]) == slug(base)), [])
    if kind.endswith("Essence Shop") and n: return next((tier(o["id"], n) for o in objectives if o["id"].startswith("essence.") and slug(o["name"]) == slug(base)), [])
    if kind == "Timecharms": return [r for o in objectives if o["id"].startswith("rift.timecharm.") for r in whole(o["id"])]
    if kind == "Rift Guide": return [r for o in objectives if o.get("task") == "rift_guide" for r in whole(o["id"])]
    if kind == "Mythic Chocolate Rabbits": return whole("event.mythic_rabbits")
    if kind == "Bank Upgrades": return next(([["bank", t_["at"]]] for t_ in byid["bank"]["tiers"] if slug(t_.get("label") or "").startswith(slug(base.replace("Bank Account", "").strip()))), [])
    if kind == "Personal Bank Upgrades": return tier("bank.personal", n)
    if kind == "Defeat Kuudra": return tier("kuudra.tiers", 5) if "Infernal" in title else []
    if kind.startswith("Anita") and not m: return []
    return []


def resolve(kind, text, title):
    """-> (objective, tier number) for one guide bullet."""
    m = RN.match(text)
    base, n = (m.group(1), ROMAN.get(m.group(2)) or (int(m.group(2)) if m.group(2).isdigit() else None)) if m else (text, None)
    s, sb = slug(text), slug(base)
    if kind == "Skill Level Up": return idx["skill"].get(sb), n
    if kind == "Slayer Level Up": return idx["slayer"].get(sb), n
    if kind.startswith("Museum") and text in ALIAS["museum"]: s = slug(ALIAS["museum"][text])
    if kind == "Accessory Bag" and text in ALIAS["accessory"]: s = slug(ALIAS["accessory"][text])
    if kind.startswith("Museum"): return idx["museum"].get(s) or museum_alias.get(s), 1
    if kind == "Accessory Bag": return accidx.get(s) or accidx.get(sb + "_" + str(n)) or accidx.get(sb) or (None, None)
    if kind == "Pet Score": return idx["pet"].get(s) or idx["pet"].get(s + "_pet") or idx["pet"].get(re.sub("_pet$", "", s)), 1
    if kind == "Collections": return idx["collection"].get(sb) or idx["collection"].get(sb.replace("_wood", "_log")), n
    if kind == "Bank Upgrades": return next(((byid["bank"], k) for k, t_ in enumerate(byid["bank"]["tiers"], 1) if slug(t_.get("label") or "").startswith(sb)), (None, None))
    if kind == "Complete Dungeons" and n: return (byid["dungeon.master"], n) if "Master" in text else (byid["dungeon.floors"], n + 1)
    if kind.startswith("Anita") and n: return byid["farming.anita.level_cap" if "Level Cap" in text else "farming.anita.drops"], n
    if kind in ("Craft Minions", "Minions"): return idx["minion"].get(sb), n
    if kind.endswith("Essence Shop"): return idx["essence"].get(sb), n
    if kind == "Boss Collections": return idx["boss"].get(sb), n
    if kind == "Defeat Slayers": return idx["slayer"].get(sb), n
    if kind == "Class Level Up": return idx["class"].get(sb), n
    if kind == "Harp Songs": return idx["harp"].get(s), 4
    if kind == "Abiphone Contacts": return idx["abiphone"].get(s), 1
    if kind == "Timecharms": return idx["timecharm"].get(s), 1
    if kind == "Slay Dragons": return idx["dragon"].get(s) or idx["dragon"].get(s + "_dragon"), 1
    if kind == "Complete Hub Fishing Challenges": return idx["hub"].get(s + "_hub"), 1
    if kind == "Trophy Fish":
        for k, q in enumerate(TR, 1):
            if text.startswith(q + " "): return idx["trophy"].get(slug(text[len(q):])), k
    if kind == "The Dojo": return next((o, k) for o in objectives if o["id"] == "crimson.dojo" for k, t_ in enumerate(o["tiers"], 1) if t_["label"] == text) if any(text == t_["label"] for o in objectives if o["id"] == "crimson.dojo" for t_ in o["tiers"]) else (None, None)
    if kind == "Community Shop": return next((o for o in objectives if o["id"] == "shop." + sb), None), n
    if kind == "Defeat Kuudra":
        k = re.search(r"\((\w+)\)", text)
        return next(o for o in objectives if o["id"] == "kuudra.tiers"), {"Basic": 1, "Hot": 2, "Burning": 3, "Fiery": 4, "Infernal": 5}.get(k.group(1)) if k else None
    return None, None


SINGLE = {"Heart of the Mountain": "mining.hotm", "Peak of the Mountain": "mining.potm", "Catacombs Level Up": "dungeon.catacombs", "Commission Milestones": "mining.commissions"}
for s in ("Starter", "Amateur", "Intermediate", "Skilled", "Expert", "Professional", "Master"):
    ents = []
    for tb in wikitext.tables(page("SkyBlock Guide/Tasks/" + s)):
        for r in tb[1:]:
            title, kind, body, xp = clean(r[1]), clean(r[2]), r[3], int(num(clean(r[4])) or 0)
            if kind in ("Accessory Bag Upgrades", "Rock Pet Milestones", "Dolphin Pet Milestones"): continue  # removed from the game in 0.27.3 / 0.28
            refs, texts = [], []
            bullets = [clean(b) for b in re.findall(r"^\*\s*(.+)$", body, flags=re.M)]
            for b in bullets:
                o, n = resolve(kind, b, title)
                if o:
                    tl = o.get("tiers") or []
                    at = tl[n - 1]["at"] if n and n <= len(tl) else (tl[0]["at"] if tl else 1)
                    refs.append([o["id"], at]); resolved += 1
                else:
                    texts.append(b); unresolved[kind] += 1
            fixed = [] if bullets else special(kind, title, clean(body))
            if fixed: refs += fixed; resolved += 1
            if not bullets and not fixed:
                m = RN.match(title)
                oid = SINGLE.get(kind)
                n = (ROMAN.get(m.group(2)) or (int(m.group(2)) if m.group(2).isdigit() else None)) if m else None
                if kind == "Complete Dungeons" and n: oid, n = ("dungeon.master" if "Master" in title or "Master Mode" in body else "dungeon.floors"), n if "Master" in title or "Master Mode" in body else n + 1
                if kind.startswith("Bestiary") and n: refs.append(["bestiary.milestones", n * 10])
                elif oid and n and n <= len(byid[oid]["tiers"]): refs.append([oid, byid[oid]["tiers"][n - 1]["at"]]); resolved += 1
                elif kind == "Anita's Shop Upgrades" and (m2 := re.search(r"Extra Farming Drops ([IVX]+)", clean(body))): refs.append(["farming.anita.drops", ROMAN[m2.group(1)]]); resolved += 1
                else: unresolved[kind] += 1
            ents.append({"name": title, "kind": kind, "xp": xp, "refs": refs, **({"text": clean(body).split("\n")[0]} if not refs else {}), **({"other": texts} if texts else {})})
    guide.append({"id": s.lower(), "name": s, "phase": desc[s][0], "desc": " ".join(desc[s][1:]), "entries": ents})
for st in guide:  # lowest stage in which each tier appears
    for e in st["entries"]:
        for oid, at in e["refs"]:
            byid[oid].setdefault("stages", {}).setdefault(str(at), st["id"])

# ---------------------------------------------------------------- validate and write

ids = collections.Counter(o["id"] for o in objectives)
errors = ["duplicate id " + i for i, n in ids.items() if n > 1]


def refs(r):
    if "obj" in r: yield r["obj"]
    for x in r.get("any", []): yield from refs(x)


for o in objectives:
    rq = list(o.get("req") or []) + [x for t_ in o.get("tiers", []) for x in t_.get("req", [])]
    for r in rq:
        for x in refs(r):
            if x not in byid: errors.append(f"{o['id']} needs unknown {x}")
    if o.get("task") and o["task"] not in tasks: errors.append(f"{o['id']} has unknown task {o['task']}")
    at = [t_["at"] for t_ in o.get("tiers", [])]
    if at != sorted(set(at)): errors.append(f"{o['id']} tiers are not increasing")
for i, e in items.items():
    for r in e.get("r", []) + ([e["cr"]] if e.get("cr") else []):
        for x in refs(r):
            if x not in byid: errors.append(f"item {i} needs unknown {x}")

sums = collections.Counter()
for o in objectives:
    if o.get("task"):
        sums[o["task"]] += sum(t_.get("xp", 0) for t_ in o.get("tiers", [])) + (o["linear"][1] * o["linear"][2] if o.get("linear") else 0)
audit = [{"task": t_["id"], "name": t_["name"], "group": t_["group"], "cap": t_["cap"], "implemented": sums[t_["id"]], "objectives": sum(1 for o in objectives if o.get("task") == t_["id"])} for t_ in tasks.values()]
attr = {a["shardId"]: a for a in C["attribute_shards"]["attributes"]}
attribute_ids = {"attribute." + s_["id"].lower(): s_["attributeId"] for s_ in shards}
import api_map  # noqa: E402
APIMAP = api_map.build(objectives, G, BMOBS, GENERATORS, [k for k in SK], attribute_ids)
for o in objectives: o.pop("api", None)
manifest_neu = subprocess.run(["git", "-C", str(CACHE / "neu"), "log", "-1", "--format=%H %cI"], capture_output=True, text=True).stdout.split()
today = dt.date.today().isoformat()
sources = [
    {"id": "hypixel", "name": "Hypixel public resources API", "url": "https://api.hypixel.net/v2/resources/skyblock/items", "retrieved": today, "version": GAME, "categories": ["skills", "collections", "items", "requirements", "minions"], "license": "Hypixel API policies", "attribution": "Data from the Hypixel Public API", "verification": "official"},
    {"id": "wiki", "name": "Hypixel SkyBlock Wiki", "url": WIKI + "SkyBlock_Levels/Tasks", "retrieved": today, "version": GAME, "categories": ["XP tasks", "guide stages", "events", "quests", "milestones"], "license": "CC BY-NC-SA 3.0", "attribution": "Hypixel SkyBlock Wiki contributors", "verification": "community, cross-checked against caps",
     "revisions": {t_: r for t_, r, _ in sorted(used_pages)}},
    {"id": "neu", "name": "NotEnoughUpdates-REPO", "url": "https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO", "retrieved": today, "version": manifest_neu[0], "categories": ["recipes", "bestiary brackets", "garden", "essence shops", "pets", "museum sets", "abiphone"], "license": "MIT", "attribution": "Moulberry and NEU contributors", "verification": "community, validated"},
    {"id": "skyhanni", "name": "SkyHanni-REPO", "url": REPOS["shrepo"], "retrieved": today, "version": subprocess.run(["git", "-C", str(CACHE / "shrepo"), "log", "-1", "--format=%H"], capture_output=True, text=True).stdout.strip(), "categories": ["Enigma Souls", "text formats"], "license": "MIT", "attribution": "hannibal2 and SkyHanni contributors", "verification": "community"},
    {"id": "skyshards", "name": "SkyShards", "url": sm["source"], "retrieved": today, "version": sm["commit"], "categories": ["attribute shards", "fusion recipes"], "license": "MIT", "attribution": "Campion", "verification": "community, validated"},
]
adv = json.loads((ROOT / "tools/curated/advice.json").read_text(encoding="utf8"))
apages = {"Hot Potato Book", "Upgrade Star"} | {a["page"] for k in ("advice", "money", "gear") for a in adv[k]} | set(CURATED_HOW["pages"])
for p_, v in wikifetch.pages(sorted(apages)).items():
    if not v: errors.append("advice cites a missing page: " + p_)
for a in adv["advice"]:
    if a["obj"] not in byid and a["obj"] != "accessory_bag": errors.append("advice for unknown objective " + a["obj"])
for a in adv["money"]:
    for r in a["req"]:
        if r["obj"] not in byid: errors.append("money method needs unknown " + r["obj"])
if errors:
    print("\n".join(errors[:60])); print(len(errors), "errors; nothing written"); sys.exit(1)

OUT.mkdir(parents=True, exist_ok=True)
for f in OUT.rglob("*.json"): f.unlink()
files = {}


def write(rel, data):
    p = OUT / rel
    p.parent.mkdir(parents=True, exist_ok=True)
    b = json.dumps(data, ensure_ascii=False, separators=(",", ":")).encode("utf8")
    p.write_bytes(b)
    files[rel] = hashlib.sha256(b).hexdigest()


cats = collections.defaultdict(list)
for o in objectives: cats[o["cat"]].append(o)
for v in cats.values(): v.sort(key=lambda o: o["id"].startswith("area."))  # locations go last
for c, v in sorted(cats.items()): write(f"objectives/{c}.json", v)
write("tasks.json", list(tasks.values()))
write("guide.json", guide)
write("items.json", items)
write("sources.json", sources)
daily, seen_d = [], set()
for tb_ in list(wikitext.tables(page("Tutorial:Periodic Tasks")))[:2]:
    for r in tb_[1:]:
        c = [clean(x).replace("\n", " ") for x in r]
        kind = c[2]
        if len(c) < 6 or c[1] in seen_d or kind not in ("Daily", "Weekly", "Cooldown"): continue
        seen_d.add(c[1])
        hours = {"Daily": 24, "Weekly": 168}.get(kind)
        if kind == "Cooldown":
            h = re.findall(r"(\d+):(\d\d):(\d\d)", c[3])
            if len(h) != 1: continue
            hours = int(h[0][0]) + int(h[0][1]) / 60
            if hours < 12: continue
        note = re.sub(r"\s+", " ", c[5]).strip()
        low = c[1].lower()
        cat = next((v for k_, v in (("kuudra", "crimson"), ("faction", "crimson"), ("ashfang", "crimson"), ("duke", "crimson"), ("bladesoul", "crimson"), ("magma boss", "crimson"), ("outlaw", "crimson"), ("training session", "crimson"), ("aranya", "crimson"), ("pearls", "crimson"),
                    ("dungeon", "dungeons"), ("experiments", "skills"), ("rose", "farming"), ("hiker", "farming"), ("gift", "foraging"), ("wishes", "foraging"), ("free trial", "foraging"), ("starlyn", "foraging"), ("kiara", "hunting"), ("sanger", "hunting"),
                    ("grind", "mining"), ("powder", "mining"), ("front loaded", "mining"), ("commission", "mining"), ("fetchur", "mining"), ("fossil", "mining"), ("puzzler", "mining")) if k_ in low), "crimson" if "Barbarian" in note or "Mage" in note else "events")
        cnt = c[4].replace(",", "")
        daily.append({"id": "daily." + slug(c[1]), "name": c[1], "hours": round(hours, 2), "daily": kind == "Daily", "count": int(cnt) if cnt.isdigit() else 1, "cat": cat, **({"note": note[:200]} if len(note) > 6 else {}), "wiki": "Tutorial:Periodic Tasks"})
write("recurring.json", daily)
for name in ("events", "advice"):
    write(name + ".json", json.loads((ROOT / "tools" / "curated" / f"{name}.json").read_text(encoding="utf8")))
b = (SHARDS / "recipes.txt").read_bytes(); (OUT / "shard_recipes.txt").write_bytes(b); files["shard_recipes.txt"] = hashlib.sha256(b).hexdigest()
write("upgrades.json", upgrades)
write("api_map.json", {k: ([{a: b for a, b in r.items() if a != "evidence"} for r in v] if k == "rules" else [x[:2] for x in v] if k != "readers" else v) for k, v in APIMAP.items() if k != "readers"})
write("shards.json", [{k: s[k] for k in ("id", "name", "internalId", "rarity", "category", "families", "fuseAmount")} for s in shards])
levels = {"features": [], "note": "100 SkyBlock XP is one level"}
lt = page("SkyBlock Levels")
for a, b_ in re.findall(r"\|\{\{\w+\|((?:Access|Auto|Daily)[^}|]*)\}\}\n\|\{\{SBL\|(\d+)\}\}", lt): levels["features"].append([int(b_), a])
for a, b_ in re.findall(r"\|\{\{\w+\|([\w ]+?)\}\}\n\|\{\{Rmt[^\n]*\n\|\{\{SBL\|(\d+)\}\}", lt): levels["features"].append([int(b_), a + " level prefix"])
levels["features"].sort()
write("levels.json", levels)
rev = hashlib.sha256("".join(files[k] for k in sorted(files)).encode()).hexdigest()
(OUT / "manifest.json").write_text(json.dumps({"schema": SCHEMA, "game": GAME, "version": today.replace("-", ".") + "+" + rev[:8], "generated": today, "objectives": len(objectives), "files": files}, indent=1), encoding="utf8")
(ROOT / "docs").mkdir(exist_ok=True)
summary = {"game": GAME, "objectives": len(objectives), "tiers": sum(len(o.get("tiers", [])) or o["linear"][1] for o in objectives), "xpCap": sum(t_["cap"] for t_ in tasks.values()), "xpImplemented": sum(min(sums[t_["id"]], t_["cap"]) for t_ in tasks.values()),
           "guideResolved": resolved, "guideUnresolved": dict(unresolved), "unmappedItemRequirements": dict(unmapped), "gearWithoutKnownSource": sorted(hidden), "categories": {c: len(v) for c, v in sorted(cats.items())}, "tasks": audit, "warnings": warnings}
(ROOT / "docs" / "coverage.json").write_text(json.dumps(summary, indent=1, ensure_ascii=False), encoding="utf8")
(ROOT / "docs" / "api_mapping.json").write_text(json.dumps({"readers": APIMAP["readers"], "coverage": api_map.coverage(objectives, APIMAP), "rules": [{"target": r.get("obj") or "task:" + r["task"], "path": r["path"], "op": r["op"], "status": r["status"], "evidence": r["evidence"]} for r in APIMAP["rules"]]}, indent=0, ensure_ascii=False), encoding="utf8")
(ROOT / "backend").mkdir(exist_ok=True)
(ROOT / "backend" / "fields.json").write_text(json.dumps(api_map.backend_fields(APIMAP), indent=2) + "\n", encoding="utf8")
print({k: v for k, v in summary.items() if k not in ("tasks", "warnings", "gearWithoutKnownSource")}, "gear without known source:", len(hidden))
print("Tasks whose objectives do not add up to the published cap:")
for a in audit:
    if a["cap"] != a["implemented"]: print("  ", a["name"], a["implemented"], "of", a["cap"], f"({a['objectives']} objectives)")
print(len(warnings), "warnings"); print("\n".join(warnings[:40]))
