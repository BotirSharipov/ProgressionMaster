"""Maps Hypixel item resources to vanilla icons (table shared with MuseumMaster)."""
import base64, re
LEGACY = {
    "GOLD": "golden", "WOOD": "wooden",
}
MATERIALS = {
    "SKULL_ITEM": "player_head", "CARROT_STICK": "carrot_on_a_stick", "FIREWORK": "firework_rocket",
    "RAW_FISH": "cod", "GOLD_BARDING": "golden_horse_armor", "LEAVES": "oak_leaves",
    "YELLOW_FLOWER": "dandelion", "BANNER": "white_banner", "RED_ROSE": "poppy", "SAPLING": "oak_sapling",
    "WATCH": "clock", "DIODE": "repeater", "DOUBLE_PLANT": "sunflower", "INK_SACK": "ink_sac",
    "STAINED_GLASS_PANE": "white_stained_glass_pane", "STAINED_GLASS": "white_stained_glass",
    "STAINED_CLAY": "white_terracotta", "WOOL": "white_wool", "CARPET": "white_carpet",
    "MONSTER_EGG": "pig_spawn_egg", "MONSTER_EGGS": "infested_stone", "FIREWORK_CHARGE": "firework_star",
    "EMPTY_MAP": "map", "MAP": "filled_map", "NETHER_STALK": "nether_wart", "SULPHUR": "gunpowder",
    "EXP_BOTTLE": "experience_bottle", "BOOK_AND_QUILL": "writable_book", "SPECKLED_MELON": "glistering_melon_slice",
    "MELON": "melon_slice", "MELON_BLOCK": "melon", "PORK": "porkchop", "RAW_BEEF": "beef", "RAW_CHICKEN": "chicken",
    "GRILLED_PORK": "cooked_porkchop", "SNOW_BALL": "snowball", "FIREBALL": "fire_charge", "EYE_OF_ENDER": "ender_eye",
    "NETHER_BRICK_ITEM": "nether_brick", "CLAY_BRICK": "brick", "CLAY_BALL": "clay_ball", "SEEDS": "wheat_seeds",
    "SUGAR_CANE": "sugar_cane", "LOG": "oak_log", "LOG_2": "acacia_log", "WOODEN_DOOR": "oak_door",
    "BED": "red_bed", "WEB": "cobweb", "REDSTONE_TORCH_ON": "redstone_torch", "WORKBENCH": "crafting_table",
    "COOKED_FISH": "cooked_cod", "LEASH": "lead", "BREWING_STAND_ITEM": "brewing_stand", "CAULDRON_ITEM": "cauldron",
    "FLOWER_POT_ITEM": "flower_pot", "PUMPKIN": "carved_pumpkin", "JACK_O_LANTERN": "jack_o_lantern",
    "LONG_GRASS": "short_grass", "WATER_LILY": "lily_pad", "ENDER_STONE": "end_stone", "SIGN": "oak_sign",
    "GOLD_RECORD": "music_disc_13", "GREEN_RECORD": "music_disc_cat", "COMMAND": "command_block",
    "ENCHANTMENT_TABLE": "enchanting_table", "SNOW": "snow", "MOB_SPAWNER": "spawner", "PISTON_BASE": "piston",
    "BOAT": "oak_boat", "STORAGE_MINECART": "chest_minecart", "MUSHROOM_SOUP": "mushroom_stew", "HUGE_MUSHROOM_1": "brown_mushroom_block",
    "WOOD_STAIRS": "oak_stairs", "FENCE": "oak_fence", "WOOD": "oak_planks", "TRAP_DOOR": "oak_trapdoor", "STEP": "smooth_stone_slab",
    "HUGE_MUSHROOM_2": "red_mushroom_block", "SMOOTH_BRICK": "stone_bricks", "IRON_FENCE": "iron_bars",
}
for _n, _r in {3: "blocks", 4: "chirp", 5: "far", 6: "mall", 7: "mellohi", 8: "stal", 9: "strad", 10: "ward", 11: "11", 12: "wait"}.items():
    MATERIALS["RECORD_%d" % _n] = "music_disc_" + _r
# When a resource pack model is unavailable PAPER would make unrelated items identical.
CATEGORY_FALLBACK = {
    "SWORD": "iron_sword", "LONGSWORD": "iron_sword", "BOW": "bow", "AXE": "iron_axe", "HOE": "iron_hoe",
    "PICKAXE": "iron_pickaxe", "DRILL": "prismarine_shard", "GAUNTLET": "iron_ingot", "FISHING_ROD": "fishing_rod",
    "FISHING_WEAPON": "fishing_rod", "WAND": "stick", "NECKLACE": "iron_chain", "CLOAK": "white_banner", "BELT": "lead",
    "GLOVES": "leather", "BRACELET": "leather", "DEPLOYABLE": "end_rod", "ACCESSORY": "amethyst_shard",
    "HELMET": "iron_helmet", "CHESTPLATE": "iron_chestplate", "LEGGINGS": "iron_leggings", "BOOTS": "iron_boots",
    "LASSO": "lead", "TRAP": "tripwire_hook", "FISHING_NET": "cobweb", "SHEARS": "shears", "SPADE": "iron_shovel",
    "VACUUM": "hopper", "WATERING_CAN": "bucket", "FISHING_ROD_PART": "tripwire_hook", "COSMETIC": "painting",
}
def icon(item):
    mat = item["material"]
    if mat in MATERIALS:
        base = MATERIALS[mat]
    else:
        head, _, tail = mat.partition("_")
        base = (LEGACY.get(head, head.lower()) + "_" + tail.lower()) if tail and head in LEGACY else mat.lower()
        base = base.replace("_spade", "_shovel")
    if mat == "SKULL_ITEM" and not item.get("skin"):  # legacy damage values select the vanilla mob head
        base = {0: "skeleton_skull", 1: "wither_skeleton_skull", 2: "zombie_head", 4: "creeper_head"}.get(item.get("durability", 0), base)
    if mat == "PAPER":
        base = CATEGORY_FALLBACK.get(item.get("category"), "paper")
    out = {"item": "minecraft:" + base}
    if item.get("item_model"):
        out["model"] = item["item_model"]
    if item.get("color") and mat.startswith("LEATHER"):
        r, g, b = (int(x) for x in item["color"].split(","))
        out["color"] = r << 16 | g << 8 | b
    skin = item.get("skin")
    if skin and skin.get("value") and mat == "SKULL_ITEM":
        try:
            raw = base64.b64decode(skin["value"] + "==").decode("utf8", "replace")
            m = re.search(r"textures\.minecraft\.net/texture/([0-9a-f]+)", raw)
            if m:
                out["skin"] = m.group(1)
        except ValueError:
            pass
    return out
