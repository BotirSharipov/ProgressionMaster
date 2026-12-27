"""API field mappings: which profile field fills which objective, how, and who else reads that field.

A mapping is "corroborated" when at least two independent projects (or Hypixel's own spec) read the same field the same
way, otherwise "partial". Neither means it was tested against a live response. Only field names were taken from the
other projects, no code.
"""
import collections, json, pathlib, re

READERS = {"official": "https://api.hypixel.net/ (OpenAPI spec)", "skycrypt": "SkyCrypt-Types and SkyCrypt-Backend", "skyblocker": "Skyblocker profileviewer2 model", "neu": "NotEnoughUpdates profile viewer", "skyhanni": "SkyHanni HypixelPlayerApiJson"}
S, K, N, H, O = "skycrypt", "skyblocker", "neu", "skyhanni", "official"
CROPS = {"wheat": "WHEAT", "carrot": "CARROT_ITEM", "potato": "POTATO_ITEM", "melon": "MELON", "pumpkin": "PUMPKIN", "sugar_cane": "SUGAR_CANE", "cocoa_beans": "INK_SACK:3", "cactus": "CACTUS", "mushroom": "MUSHROOM_COLLECTION",
         "nether_wart": "NETHER_STALK", "moonflower": "MOONFLOWER", "sunflower": "DOUBLE_PLANT", "wild_rose": "WILD_ROSE"}
CHARMS = {"supreme_timecharm": "wyldly_supreme", "mrahcemit_esrevrorrim": "mirrored", "chicken_n_egg_timecharm": "chicken_n_egg", "skyblock_citizen_timecharm": "citizen", "living_timecharm": "lazy_living", "globulate_timecharm": "slime",
          "vampiric_timecharm": "vampiric", "celestial_timecharm": "mountain"}
SONGS = {"hymn_to_the_joy": "SONG_HYMN_JOY", "frere_jacques": "SONG_FRERE_JACQUES", "amazing_grace": "SONG_AMAZING_GRACE", "brahms_lullaby": "SONG_BRAHMS", "happy_birthday_to_you": "SONG_HAPPY_BIRTHDAY", "greensleeves": "SONG_GREENSLEEVES",
         "geothermy": "SONG_JEOPARDY", "minuet": "SONG_MINUET", "joy_to_the_world": "SONG_JOY_WORLD", "godly_imagination": "SONG_PURE_IMAGINATION", "la_vie_en_rose": "SONG_VIE_EN_ROSE", "through_the_campfire": "SONG_FIRE_AND_FLAMES", "pachelbel": "SONG_PACHELBEL"}


def build(objectives, neu_garden, bestiary, generators, skill_ids, attribute_ids):
    ids = {o["id"]: o for o in objectives}
    rules = []

    def add(obj, op, path, evidence, section, **extra):
        if obj not in ids: raise SystemExit("api_map: unknown objective " + obj)
        rules.append({"obj": obj, "op": op, "path": path, "section": section, **extra, "evidence": evidence})

    def task(tid, op, path, xp, evidence, section, **extra):
        rules.append({"task": tid, "op": op, "path": path, "xp": xp, "section": section, **extra, "evidence": evidence})

    # Maps in the API leave out entries that are zero. "zero" says so for a rule whose map was present.
    for s in skill_ids:
        add("skill." + s.lower(), "xp", "player_data.experience.SKILL_" + s, [S, K, N], "Skills", zero=True)
    for o in objectives:
        i = o["id"]
        if i.startswith("collection."):
            add(i, "num", "collection." + o["item"][0], [S, N], "Collections", zero=True, shared=True)
        elif i.startswith("slayer.") and i.endswith(".boss"):
            add(i, "kills", "slayer.slayer_bosses.%s.boss_kills_tier_" % i.split(".")[1], [S, K, N], "Slayers", zero=True)
        elif i.startswith("slayer."):
            add(i, "xp", "slayer.slayer_bosses.%s.xp" % i.split(".")[1], [S, K, N], "Slayers", zero=True)
        elif i.startswith("dungeon.class."):
            add(i, "xp", "dungeons.player_classes.%s.experience" % i.split(".")[2], [S, K, N], "Dungeons", zero=True)
        elif i.startswith("essence."):
            add(i, "num", "player_data.perks." + i.split(".", 2)[2], [K, N], "Essence shops", zero=True)
        elif i.startswith("event.shop."):
            pass  # perk ids of the event shops are not used by any other reader
        elif i.startswith("mining.perk."):
            add(i, "tree", "skill_tree.nodes.mining:" + i[12:], [S, K], "Mining", zero=True)
        elif i.startswith("foraging.perk."):
            add(i, "tree", "skill_tree.nodes.foraging:" + i[14:], [S, K], "Foraging", zero=True)
        elif i.startswith("attribute."):
            add(i, "stack", "attributes.stacks." + attribute_ids[i], [S, K], "Hunting", zero=True)
        elif i.startswith("pet.") :
            add(i, "pet", "pets_data.pets", [S, K, N], "Pets", key=o["item"][0], zero=True)
        elif i.startswith("museum.") and not o.get("optional"):
            add(i, "museum", "museum.items", [O, S, N], "Museum", key=i[7:].upper(), zero=True)
        elif i.startswith("fishing.trophy."):
            add(i, "trophy", "trophy_fish." + i[15:].lower(), [S, K, N, H], "Fishing", zero=True)
        elif i.startswith("garden.upgrade."):
            add(i, "num", "garden.crop_upgrade_levels." + CROPS[i[15:]], [O, S, N], "Garden", zero=True, shared=True)
        elif i.startswith("garden.milestone."):
            add(i, "num", "garden.resources_collected." + CROPS[i[17:]], [O, S, N], "Garden", zero=True, shared=True)
        elif i.startswith("garden.composter."):
            add(i, "num", "garden.composter_data.upgrades." + i[17:], [S, N], "Garden", zero=True, shared=True)
        elif i.startswith("farming.jacob_gold."):
            add(i, "medal", "jacobs_contest.unique_brackets", [S, K, N], "Farming", key=CROPS[i[19:]], zero=True)
        elif i.startswith("farming.chip."):
            chip = i[13:].replace("_chip", "")
            add(i, "chip", "player_data.garden_chips." + chip, [S, K], "Farming", zero=True)
        elif i.startswith("rift.timecharm."):
            add(i, "charm", "rift.gallery.secured_trophies", [S, N], "Rift", key=CHARMS[i[15:]], zero=True)
        elif i.startswith("rift.") and o.get("api"):
            add(i, "status", "objectives." + o["api"], [N], "Rift")
        elif i.startswith("quest.harp."):
            add(i, "songs", "leveling.completed_tasks", [N], "Quests", key=SONGS[i[11:]], zero=True)
        elif i.startswith("abiphone."):
            add(i, "contact", "nether_island_player_data.abiphone.active_contacts", [S, K, N], "Quests", key=i[9:], zero=True)
        elif i.startswith("combat.dragon."):
            add(i, "flag", "player_stats.kills.%s_dragon" % i[14:], [S, N], "Combat", zero=True)
    for g, oid in generators.items():
        add(oid, "minion", "player_data.crafted_generators", [S, K, N], "Minions", key=g, zero=True, shared=True)
    for oid, mobs in bestiary.items():
        add(oid, "sum", "bestiary.kills", [S, K, N], "Bestiary", keys=mobs, zero=True)
    for b, f in (("bonzo", 1), ("scarf", 2), ("the_professor", 3), ("thorn", 4), ("livid", 5), ("sadan", 6), ("necron", 7)):
        add("boss." + b, "weighted", "dungeons.dungeon_types", [S, N], "Dungeons", weights={f"catacombs.tier_completions.{f}": 1, f"master_catacombs.tier_completions.{f}": 2}, zero=True)
    KU = "nether_island_player_data.kuudra_completed_tiers"
    TIERS = ["none", "hot", "burning", "fiery", "infernal"]
    add("boss.kuudra", "weighted", KU, [S, N], "Crimson Isle", weights={t: n for n, t in enumerate(TIERS, 1)}, zero=True)
    add("kuudra.tiers", "run", KU, [S, K, N], "Crimson Isle", keys=TIERS, zero=True)
    add("dungeon.catacombs", "xp", "dungeons.dungeon_types.catacombs.experience", [S, K, N], "Dungeons", zero=True)
    add("dungeon.floors", "run", "dungeons.dungeon_types.catacombs.tier_completions", [S, K, N], "Dungeons", keys=[str(n) for n in range(8)], zero=True)
    add("dungeon.master", "run", "dungeons.dungeon_types.master_catacombs.tier_completions", [S, K, N], "Dungeons", keys=[str(n) for n in range(1, 8)], zero=True)
    add("fairy_souls", "num", "fairy_soul.total_collected", [S, K, N], "Quests")
    add("mining.hotm", "xp", "skill_tree.experience.mining", [S, K], "Mining")
    add("mining.potm", "tree", "skill_tree.nodes.mining:core_of_the_mountain", [S, K], "Mining", zero=True)
    add("foraging.hotf", "xp", "skill_tree.experience.foraging", [S, K], "Foraging")
    add("foraging.cotf", "tree", "skill_tree.nodes.foraging:center_of_the_forest", [S, K], "Foraging", zero=True)
    for p in ("mithril", "gemstone", "glacite"):
        # Current plus spent is what other readers call the total; refunds and slots can hide more.
        add("mining.powder." + p, "powder", "mining_core.powder_" + p, [S, K], "Mining", minimum=True)
    for p in ("forest", "desert"):
        add("foraging.whispers." + p, "num", f"foraging_core.whispers.{p}.total", [K], "Foraging")
    add("mining.nucleus", "num", "leveling.completions.NUCLEUS_RUNS", [K, N], "Mining", zero=True)
    add("mining.fossils", "size", "glacite_player_data.fossils_donated", [S, K, N], "Mining")
    add("mining.commissions", "tutorial", "objectives.tutorial", [S, N], "Mining", key="commission_milestone_reward_skyblock_xp_tier_", minimum=True)
    add("garden.dna", "tutorial", "objectives.tutorial", [S], "Garden", key="dna_analysis_rewardskyblock_xp_", minimum=True)
    add("event.mining_fiesta", "num", "leveling.mining_fiesta_ores_mined", [K, N], "Events")
    add("event.fishing_festival", "num", "leveling.fishing_festival_sharks_killed", [K, N], "Events")
    add("event.spooky_brackets", "list", "leveling.completed_tasks", [N], "Events", keys=["SPOOKY_FESTIVAL_" + x for x in ("WOOD", "STONE", "IRON", "GOLD", "DIAMOND", "EMERALD")], zero=True)
    add("bank", "list", "leveling.completed_tasks", [N], "Quests", keys=["BANK_UPGRADE_" + x for x in ("GOLD", "DELUXE", "SUPER_DELUXE", "PREMIER", "LUXURIOUS", "PALATIAL")], zero=True)
    add("combat.mythological", "num", "player_stats.mythos.kills", [S, K, N], "Combat")
    add("farming.anita.level_cap", "num", "jacobs_contest.perks.farming_level_cap", [S, K, N], "Farming")
    add("farming.anita.drops", "num", "jacobs_contest.perks.double_drops", [K, N], "Farming")
    add("garden.level", "xp", "garden.garden_experience", [O, S, N], "Garden", shared=True)
    add("garden.visitors.unique", "num", "garden.commission_data.unique_npcs_served", [O, S], "Garden", shared=True)
    add("garden.visitors.offers", "num", "garden.commission_data.total_completed", [O, S], "Garden", shared=True)
    add("garden.plots", "size", "garden.unlocked_plots_ids", [O, S], "Garden", shared=True)
    add("garden.greenhouse", "total", "garden.garden_upgrades", [S], "Garden", keys=["GROWTH_SPEED", "PLOT_LIMIT", "YIELD"], shared=True)
    add("pets.taming_cap", "size", "pets_data.pet_care.pet_types_sacrificed", [S, K], "Pets")
    add("bank.personal", "offset", "profile.personal_bank_upgrade", [S, K, N], "Quests", key="0")
    add("crimson.reputation.mage", "num", "nether_island_player_data.mages_reputation", [S, K, H], "Crimson Isle")
    add("crimson.reputation.barbarian", "num", "nether_island_player_data.barbarians_reputation", [S, K, H], "Crimson Isle")
    add("quest.relays", "offset", "nether_island_player_data.abiphone.operator_chip.repaired_index", [K, N], "Quests", key="1")
    add("fishing.fish_family", "size", "foraging.fish_family", [S, K], "Fishing")
    add("rift.enigma_souls", "size", "rift.enigma.found_souls", [S], "Rift")
    add("foraging.tree_gifts", "total", "foraging.tree_gifts.milestone_tier_claimed", [S, K], "Foraging", keys=["FIG", "MANGROVE", "HELIX"])
    for u, oid in (("island_size", "shop.island_size"), ("minion_slots", "shop.minion_slots"), ("guests_count", "shop.guests_limit"), ("coins_allowance", "shop.coins_allowance")):
        add(oid, "upgrade", "community_upgrades.upgrade_states", [S, K, N], "Quests", key=u, zero=True, shared=True)
    for path, oid, ev in (("experimentation.serums_drank", "metaphysical_serum", [S, K, N]), ("player_data.reaper_peppers_eaten", "reaper_pepper", [S, K, N]), ("rift.castle.grubber_stacks", "mcgrubbers_burger", [S, N]),
                          ("garden_player_data.larva_consumed", "wriggling_larva", [S, K, N]), ("winter_player_data.refined_jyrre_uses", "refined_bottle_of_jyrre", [S, N]), ("events.easter.refined_dark_cacao_truffles", "refined_dark_cacao_truffle", [S, K, N]),
                          ("player_data.isopod_husks_eaten", "isopod_husk", [K]), ("player_data.bee_saliva_eaten", "bee_saliva", [K])):
        add("consumable." + oid, "num", path, ev, "Quests")
    # Totals for tasks whose single objectives cannot be told apart.
    task("pet_score", "num", "leveling.highest_pet_score", 3, [K, N], "Pets")
    task("powers", "size", "accessory_bag_storage.unlocked_powers", 15, [S, K, N], "Accessories")
    task("travel_scrolls", "prefix", "leveling.completed_tasks", 15, [N], "Quests", key="FAST_TRAVEL_")
    task("accessory_bag", "num", "accessory_bag_storage.highest_magical_power", 1, [S, K], "Accessories")
    for r in rules:
        r["status"] = "corroborated" if len(r["evidence"]) >= 2 else "partial"
    balances = [["Purse", "currencies.coin_purse", [S, K]], ["Bank", "banking.balance", [O, S, K]], ["Personal bank", "profile.bank_account", [S, K]], ["Motes", "currencies.motes_purse", [S, K]],
                ["Mithril Powder", "mining_core.powder_mithril", [S, K]], ["Gemstone Powder", "mining_core.powder_gemstone", [S, K]], ["Glacite Powder", "mining_core.powder_glacite", [S, K]], ["Copper", "garden_player_data.copper", [S, K]],
                ["Accessory Power", "accessory_bag_storage.highest_magical_power", [S, K]]]
    inventories = [["Inventory", "inventory.inv_contents"], ["Ender Chest", "inventory.ender_chest_contents"], ["Worn armor", "inventory.inv_armor"], ["Worn equipment", "inventory.equipment_contents"], ["Personal Vault", "inventory.personal_vault_contents"],
                   ["Accessory Bag", "inventory.bag_contents.talisman_bag"], ["Fishing Bag", "inventory.bag_contents.fishing_bag"], ["Quiver", "inventory.bag_contents.quiver"], ["Backpacks", "inventory.backpack_contents.*"], ["Armor sets", "loadout.armor.*.*"], ["Equipment sets", "loadout.equipment.*.*"]]
    return {"readers": READERS, "rules": rules, "balances": balances, "inventories": inventories}


def backend_fields(m):
    """Paths the backend may pass on, as member paths, shared profile paths, garden and museum. Longest common parents are kept short."""
    member, profile, garden = set(), set(), set()
    for r in m["rules"]:
        p = r["path"].split(":")[0]
        if p.startswith("garden."): garden.add(p.split(".")[1])
        elif p.startswith("museum."): pass
        elif p.startswith("community_upgrades"): profile.add("community_upgrades")
        else: member.add(".".join(p.split(".")[:2]))
    for _, p, *_ in m["balances"]: (profile if p.startswith("banking") else member).add(p if not p.startswith("banking") else "banking.balance")
    for _, p in m["inventories"]: member.add(".".join(p.split(".")[:2]))
    member |= {"leveling.experience", "leveling.completed_tasks", "accessory_bag_storage.selected_power", "accessory_bag_storage.tuning", "shards.owned", "dungeons.selected_dungeon_class", "currencies.essence", "player_data.visited_zones", "skill_tree.nodes"}
    member = {p for p in member if not p.startswith("player_stats.") or p in ("player_stats.kills", "player_stats.mythos")}
    # Whole subtrees whose second level is a key, for example collection.WHEAT.
    out = set()
    for p in member:
        head = p.split(".")[0]
        if head in ("collection", "trophy_fish", "objectives", "attributes"): out.add(head)
        elif p.startswith("mining_core"): out.add("mining_core")
        elif p.startswith("profile."): out.add(p)
        else: out.add(p)
    return {"member": sorted(out), "profile": sorted(profile), "garden": sorted(garden), "museum": ["items", "special"]}


def coverage(objectives, m):
    auto = collections.Counter()
    by = {r["obj"]: r["status"] for r in m["rules"] if "obj" in r}
    task_rules = {r["task"] for r in m["rules"] if "task" in r}
    rows = collections.defaultdict(collections.Counter)
    for o in objectives:
        if by.get(o["id"]): k = by[o["id"]]
        elif o["id"].startswith("accessory.") : k = "inventory"
        elif o.get("sumOf") or o["type"] == "derived": k = "derived"
        else: k = "none"
        rows[o["cat"]][k] += 1; auto[k] += 1
    return {"total": len(objectives), "all": dict(auto), "byArea": {k: dict(v) for k, v in sorted(rows.items())}, "taskTotals": sorted(task_rules)}
