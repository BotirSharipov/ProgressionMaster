package dev.progressionmaster.profile;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * An item the player has, with the upgrades that can be read from it.
 *
 * @param reforge    lower-case reforge id, or null
 * @param stars      dungeon stars including master stars
 * @param potato     hot potato and fuming potato books
 * @param recomb     rarity raised by a Recombobulator
 * @param enchants   enchantment id to level
 * @param gems       filled gemstone slots
 * @param extras     other applied upgrades by their field name
 */
public record OwnedItem(String id, int slot, @Nullable String reforge, int stars, int potato, boolean recomb, Map<String, Integer> enchants, int gems,
		Map<String, Integer> extras) {
	private static final List<String> EXTRAS = List.of("art_of_war_count", "artOfPeaceApplied", "farming_for_dummies_count", "ethermerge", "tuned_transmission", "wood_singularity_count", "polarvoid", "mana_disintegrator_count", "jalapeno_count",
			"divan_powder_coating", "levelable_overclocks", "stats_book");
	private static final List<String> PARTS = List.of("drill_part_engine", "drill_part_fuel_tank", "drill_part_upgrade_module", "talisman_enrichment", "power_ability_scroll");

	/** Reads SkyBlock's extra item data. Unknown fields are ignored. */
	public static @Nullable OwnedItem from(Map<String, Object> tag, int slot) {
		if (!(tag.get("id") instanceof String id) || id.isEmpty()) {
			return null;
		}
		Map<String, Integer> enchants = new TreeMap<>();
		if (tag.get("enchantments") instanceof Map<?, ?> m) {
			m.forEach((k, v) -> {
				if (v instanceof Number n) {
					enchants.put(String.valueOf(k), n.intValue());
				}
			});
		}
		int gems = 0;
		if (tag.get("gems") instanceof Map<?, ?> m) {
			for (var e : m.entrySet()) {
				String k = String.valueOf(e.getKey());
				// "JADE_0": quality, next to "unlocked_slots" and "COMBAT_0_gem": kind.
				if (!k.equals("unlocked_slots") && !k.endsWith("_gem") && (e.getValue() instanceof String || e.getValue() instanceof Map)) {
					gems++;
				}
			}
		}
		Map<String, Integer> extras = new TreeMap<>();
		for (String k : EXTRAS) {
			int v = number(tag.get(k));
			if (v > 0) {
				extras.put(k, v);
			}
		}
		for (String k : PARTS) {
			if (tag.get(k) instanceof String s && !s.isEmpty()) {
				extras.put(k + ":" + s, 1);
			}
		}
		if (tag.get("ability_scroll") instanceof List<?> l && !l.isEmpty()) {
			extras.put("ability_scroll", l.size());
		}
		int stars = Math.max(number(tag.get("upgrade_level")), number(tag.get("dungeon_item_level")));
		return new OwnedItem(id, slot, tag.get("modifier") instanceof String s && !s.isEmpty() ? s : null, stars, number(tag.get("hot_potato_count")), number(tag.get("rarity_upgrades")) > 0, enchants, gems, extras);
	}

	private static int number(@Nullable Object o) {
		if (o instanceof Number n) {
			return n.intValue();
		}
		// Old items store "5b".
		if (o instanceof String s && s.matches("\\d{1,3}b?")) {
			return Integer.parseInt(s.replace("b", ""));
		}
		return 0;
	}
}
