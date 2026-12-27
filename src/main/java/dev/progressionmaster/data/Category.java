package dev.progressionmaster.data;

import java.util.Locale;

/** Progression areas. The id matches the objective files and the accent is a plain RGB colour. */
public enum Category {
	SKILLS("Skills", 0x6FB7FF, "minecraft:enchanting_table"),
	COMBAT("Combat", 0xE8635A, "minecraft:iron_sword"),
	SLAYERS("Slayers", 0xC94F7C, "minecraft:rotten_flesh"),
	DUNGEONS("Dungeons", 0xA97BEA, "minecraft:wither_skeleton_skull"),
	MINING("Mining", 0x5CC8C2, "minecraft:iron_pickaxe"),
	FARMING("Farming", 0xE3B94A, "minecraft:wheat"),
	FISHING("Fishing", 0x4E9BE6, "minecraft:fishing_rod"),
	FORAGING("Foraging", 0x74B65A, "minecraft:oak_sapling"),
	HUNTING("Hunting", 0xD98A4B, "minecraft:lead"),
	ACCESSORIES("Accessories", 0xE58FD0, "minecraft:amethyst_shard"),
	PETS("Pets", 0xF0A868, "minecraft:bone"),
	COLLECTIONS("Collections", 0xC9B27C, "minecraft:painting"),
	MINIONS("Minions", 0x9FB3C8, "minecraft:armor_stand"),
	MUSEUM("Museum", 0x7D8CF0, "minecraft:gold_block"),
	BESTIARY("Bestiary", 0xD16B6B, "minecraft:zombie_head"),
	CRIMSON("Crimson Isle", 0xF07A3E, "minecraft:magma_cream"),
	RIFT("The Rift", 0xB45CF0, "minecraft:mycelium"),
	QUESTS("Quests", 0x8FD17F, "minecraft:writable_book"),
	EVENTS("Events", 0xF2CE5B, "minecraft:clock");

	private final String label;
	private final int color;
	private final String icon;

	Category(String label, int color, String icon) {
		this.label = label;
		this.color = color;
		this.icon = icon;
	}

	public String label() {
		return label;
	}

	public int color() {
		return 0xFF000000 | color;
	}

	public String icon() {
		return icon;
	}

	public String id() {
		return name().toLowerCase(Locale.ROOT);
	}

	public static Category of(String id) {
		return valueOf(id.toUpperCase(Locale.ROOT));
	}
}
