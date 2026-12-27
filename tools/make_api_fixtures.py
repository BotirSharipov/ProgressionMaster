#!/usr/bin/env python3
"""Invent upstream answers for the backend mock. Shapes follow docs/api_mapping.json; no real player is involved."""
import base64, gzip, io, json, pathlib, random, struct
R = pathlib.Path(__file__).resolve().parent.parent
D = R / "src/main/resources/assets/progressionmaster/data"
OUT = R / "backend/fixtures"
A, B = "0000000000004000800000000000000a", "0000000000004000800000000000000c"
P = {"mid": "11111111111141118111111111111111", "ironman": "22222222222242228222222222222222", "hidden": "33333333333343338333333333333333", "new": "44444444444444448444444444444444", "stranded": "55555555555545558555555555555555", "bingo": "66666666666646668666666666666666", "odd": "77777777777747778777777777777777"}
api = json.loads((D / "api_map.json").read_text(encoding="utf8"))
objs = {o["id"]: o for f in (D / "objectives").glob("*.json") for o in json.loads(f.read_text(encoding="utf8"))}


def nbt(v, name=None):
    """Encode dict/list/str/int as NBT. Python ints become TAG_Int, bools TAG_Byte."""
    t = {dict: 10, list: 9, str: 8, bool: 1, int: 3}[type(v)]
    s = lambda x: struct.pack(">H", len(x.encode())) + x.encode()
    head = b"" if name is None else bytes([t]) + s(name)
    if t == 10: return head + b"".join(nbt(x, k) for k, x in v.items()) + b"\0"
    if t == 9: return head + bytes([{dict: 10, str: 8}.get(type(v[0]) if v else dict, 10)]) + struct.pack(">i", len(v)) + b"".join(nbt(x) for x in v)
    if t == 8: return head + s(v)
    return head + (struct.pack(">b", v) if t == 1 else struct.pack(">i", v))


def items(*ex):
    l = [{"id": 1, "Count": True, "tag": {"ExtraAttributes": e}} if e else {} for e in ex]
    raw = nbt({"i": l}, "")
    return {"type": 0, "data": base64.b64encode(gzip.compress(raw, mtime=0)).decode()}


def put(root, path, v):
    parts = path if isinstance(path, list) else path.split(".")
    for p in parts[:-1]: root = root.setdefault(p, {})
    root[parts[-1]] = v


def member(share, seed):
    """Fill the raw field behind every mapped objective at roughly the given share of its tiers."""
    rnd, m, shared, garden, museum = random.Random(seed), {}, {}, {}, []
    m["leveling"] = {"experience": int(30000 * share) + 42, "completed_tasks": [], "completions": {}, "highest_pet_score": int(300 * share)}
    m["objectives"] = {"tutorial": []}
    for r in api["rules"]:
        if "obj" not in r: continue
        o = objs[r["obj"]]
        n = len(o.get("tiers", [])) or o["linear"][1]
        k = max(0, min(n, round(n * share + rnd.uniform(-.15, .15) * n)))
        at = 0 if k == 0 else o["tiers"][k - 1]["at"] if "tiers" in o else o["linear"][0] * k
        root = garden if r["path"].startswith("garden.") else m
        path = r["path"][7:] if root is garden else r["path"]
        op = r["op"]
        if op == "num" and at: put(root, path.split(".", 1) if path.startswith("collection.") else path, at)
        elif op == "xp" and k: put(root, path, o["curve"][k - 1] + 7)
        elif op == "flag" and k: put(root, path, 3)
        elif op == "kills":
            for i in range(k): put(root, f"{path}{i}", 4)
        elif op == "run": put(root, path, {x: 2.0 for x in r["keys"][:k]} | {"total": 9.0})
        elif op == "sum":
            if at: root.setdefault("bestiary", {}).setdefault("kills", {})[r["keys"][0]] = at
        elif op == "total" and k: put(root, path, {r["keys"][0]: at})
        elif op == "stack" and k: put(root, path, sum(int(t["cost"]["items"][0][1]) for t in o["tiers"][:k]))
        elif op == "tree":
            a, perk = path.split(":")
            if at: put(root, a + "." + perk, at)
        elif op == "powder": put(root, path, 1000 * k); put(root, path.replace("powder_", "powder_spent_"), 500 * k)
        elif op == "size": put(root, path, [f"X{i}" for i in range(int(at))])
        elif op == "offset" and k: put(root, path, k - int(r["key"]))
        elif op == "list": m["leveling"]["completed_tasks"] += r["keys"][:k]
        elif op == "songs": m["leveling"]["completed_tasks"] += [f"{r['key']}_{q}" for q in (50, 70, 80, 90)[:k]]
        elif op == "tutorial" and k: m["objectives"]["tutorial"].append(r["key"] + str(k))
        elif op == "status" and rnd.random() < .5: put(root, path, {"status": "COMPLETE" if k else "ACTIVE", "progress": 0, "completed_at": 0})
        elif op == "upgrade":
            shared.setdefault("community_upgrades", {"currently_upgrading": None, "upgrade_states": []})["upgrade_states"] += [{"upgrade": r["key"], "tier": t, "started_ms": 1} for t in range(1, k + 1)]
        elif op == "minion": m.setdefault("player_data", {}).setdefault("crafted_generators", []).extend(f"{r['key']}_{t}" for t in range(1, k + 1))
        elif op == "trophy":
            for q in ("bronze", "silver", "gold", "diamond")[:k]: put(root, f"{path}_{q}", 2)
        elif op == "medal" and k: m.setdefault("jacobs_contest", {}).setdefault("unique_brackets", {}).setdefault("gold", []).append(r["key"])
        elif op == "chip" and k: put(root, path, 3)
        elif op == "charm" and k: m.setdefault("rift", {}).setdefault("gallery", {}).setdefault("secured_trophies", []).append({"type": r["key"], "timestamp": 1, "visits": 0})
        elif op == "contact" and k: m.setdefault("nether_island_player_data", {}).setdefault("abiphone", {}).setdefault("active_contacts", []).append(r["key"])
        elif op == "pet" and k: m.setdefault("pets_data", {}).setdefault("pets", []).append({"type": r["key"], "tier": ["COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC"][max(0, min(5, k - 1))], "exp": 1.0, "active": False, "uuid": None})
        elif op == "museum" and k: museum.append(r["key"])
    m["trophy_fish"]["rewards"] = [1, 2]; m["trophy_fish"]["total_caught"] = 99
    m["leveling"]["completed_tasks"] += ["FAST_TRAVEL_HUB_CASTLE", "FAST_TRAVEL_RIFT"]
    m["currencies"] = {"coin_purse": 1234567.8, "motes_purse": 500.0, "essence": {"WITHER": {"current": 4321}}}
    m["accessory_bag_storage"] = {"highest_magical_power": 512, "selected_power": "forceful", "unlocked_powers": ["silky", "bloody"], "tuning": {}}
    m["player_data"]["visited_zones"] = ["dwarven_mines", "hub"]
    m["shards"] = {"owned": [{"type": "GROVE", "amount_owned": 14, "captured": 1}]}
    m["profile"] = m.get("profile", {}) | {"first_join": 1, "bank_account": 50.0}
    m["some_future_section"] = {"x": 1}
    blade = {"id": "HYPERION", "modifier": "heroic", "hot_potato_count": 10, "upgrade_level": 5, "rarity_upgrades": 1, "enchantments": {"ultimate_wise": 5, "sharpness": 6}, "gems": {"COMBAT_0": "FINE", "COMBAT_0_gem": "SAPPHIRE", "unlocked_slots": ["COMBAT_0"]}, "uuid": "x"}
    m["inventory"] = {"inv_contents": items(blade, None, {"id": "TITANIUM_DRILL_2", "enchantments": {"efficiency": 5}, "drill_part_engine": "mithril_drill_engine"}), "ender_chest_contents": items({"id": "ASPECT_OF_THE_DRAGON"}), "inv_armor": items({"id": "SQUASH_BOOTS", "modifier": "mossy"}, {"id": "SQUASH_LEGGINGS"}, None, None),
                      "equipment_contents": items({"id": "MITHRIL_BELT"}), "backpack_contents": {"0": items({"id": "ROGUE_SWORD"}), "3": items(None)}, "bag_contents": {"talisman_bag": items({"id": "FARMING_TALISMAN", "rarity_upgrades": 1}, {"id": "WOLF_RING"})}, "personal_vault_contents": {"type": 0, "data": "broken"}}
    m["loadout"] = {"armor": {"1": {"HELMET": items({"id": "FARM_SUIT_HELMET"})}}}
    return m, shared, garden, museum


def write(name, v): (OUT / f"{name}.json").write_text(json.dumps(v, separators=(",", ":")), encoding="utf8")


OUT.mkdir(parents=True, exist_ok=True)
profiles, gardens, museums = [], {}, {}


def profile(key, name, mode, share, selected=False, mates=None, hide=()):
    m, shared, g, mu = member(share, len(key))
    for h in hide:
        parts = h.split("."); t = m
        for p in parts[:-1]: t = t.get(p, {})
        t.pop(parts[-1], None)
    p = {"profile_id": P[key], "cute_name": name, "selected": selected, "members": {A: m, **(mates or {})}, **shared}
    if mode: p["game_mode"] = mode
    if key != "ironman": p["banking"] = {"balance": 9876543.2, "transactions": [{"amount": 5, "initiator_name": "SomeoneElse", "action": "DEPOSIT", "timestamp": 1}]}
    profiles.append(p)
    if g and "garden" not in hide: gardens[P[key]] = {"success": True, "garden": {"uuid": P[key], **g, "active_commissions": {"secret": 1}, "selected_barn_skin": "x"}}
    if "museum" not in hide: museums[P[key]] = {"success": True, "members": {A: {"value": 5, "appraisal": True, "items": {i: {"donated_time": 1, "items": {"type": 0, "data": "PRIVATE"}} for i in mu}, "special": []}, B: {"value": 1, "items": {"MATE_ONLY": {}}}}}
    return m


mate = {"collection": {"WHEAT": 1000}, "player_data": {"crafted_generators": ["WHEAT_12", "COAL_1"], "experience": {"SKILL_COMBAT": 999999}}, "currencies": {"coin_purse": 77777777}, "profile": {}}
gone = {"collection": {"WHEAT": 5000000}, "profile": {"deletion_notice": {"timestamp": 1}}}
invited = {"collection": {"WHEAT": 6000000}, "profile": {"coop_invitation": {"confirmed": False}}}
profile("mid", "Mango", None, .45, True, {B: mate, "0" * 31 + "1": gone, "0" * 31 + "2": invited})
profile("ironman", "Apple", "ironman", .7)
profile("hidden", "Lemon", None, .5, False, None, ("inventory", "loadout", "collection", "player_data.experience", "museum", "garden"))
profile("new", "Pear", None, 0)
profile("stranded", "Kiwi", "island", .3)
profile("bingo", "Peach", "bingo", .2)
profile("odd", "Zucchini", "some_new_mode", .3)
write("profiles", {A: {"success": True, "profiles": profiles}, B: {"success": True, "profiles": None}})
write("garden", gardens)
write("museum", museums)
print({k: round((OUT / f"{k}.json").stat().st_size / 1024) for k in ("profiles", "garden", "museum")}, "KiB")
