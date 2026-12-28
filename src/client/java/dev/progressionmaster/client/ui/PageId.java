package dev.progressionmaster.client.ui;

import dev.progressionmaster.data.Category;
import org.jspecify.annotations.Nullable;

/** Every page, in sidebar order, under its heading. */
public enum PageId {
	OVERVIEW("Overview", "Plan", "minecraft:recovery_compass"), RECOMMEND("Recommendations", "Plan", "minecraft:spyglass"), GOALS("Goals", "Plan", "minecraft:target"),
	SCHEDULE("Daily and events", "Plan", "minecraft:clock"),
	LEVELS("SkyBlock Levels", "Progress", "minecraft:experience_bottle"), GUIDE("Progression Guide", "Progress", "minecraft:map"),
	SKILLS(Category.SKILLS, "Progress"), COLLECTIONS(Category.COLLECTIONS, "Progress"), MUSEUM(Category.MUSEUM, "Progress"), BESTIARY(Category.BESTIARY, "Progress"),
	MINIONS(Category.MINIONS, "Progress"), ACCESSORIES(Category.ACCESSORIES, "Progress"), PETS(Category.PETS, "Progress"), QUESTS(Category.QUESTS, "Progress"),
	COMBAT(Category.COMBAT, "Activities"), SLAYERS(Category.SLAYERS, "Activities"), DUNGEONS(Category.DUNGEONS, "Activities"), MINING(Category.MINING, "Activities"),
	FARMING(Category.FARMING, "Activities"), FISHING(Category.FISHING, "Activities"), FORAGING(Category.FORAGING, "Activities"), HUNTING(Category.HUNTING, "Activities"),
	CRIMSON(Category.CRIMSON, "Activities"), RIFT(Category.RIFT, "Activities"), EVENTS(Category.EVENTS, "Activities"),
	PLAYERS("Player check", "Tools", "minecraft:player_head"), EQUIPMENT("Equipment", "Tools", "minecraft:diamond_chestplate"), ECONOMY("Economy", "Tools", "minecraft:gold_ingot"), SYNC("Sync", "Tools", "minecraft:ender_eye"), SETTINGS("Settings", "Tools", "minecraft:comparator"),
	SEARCH("Search", "", "minecraft:spyglass");

	final String label;
	final String group;
	final String icon;
	final @Nullable Category category;

	PageId(String label, String group, String icon) {
		this.label = label;
		this.group = group;
		this.icon = icon;
		category = null;
	}

	PageId(Category c, String group) {
		label = c.label();
		this.group = group;
		icon = c.icon();
		category = c;
	}

	int accent() {
		return category == null ? Theme.ACCENT : category.color();
	}

	static PageId of(Category c) {
		for (PageId p : values()) {
			if (p.category == c) {
				return p;
			}
		}
		return OVERVIEW;
	}
}
