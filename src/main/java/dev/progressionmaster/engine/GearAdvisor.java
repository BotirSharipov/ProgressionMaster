package dev.progressionmaster.engine;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.profile.ProfileData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Compares equipment by its published base stats. Abilities, set bonuses, enchantments and reforges are not part of
 * those numbers, so the order is a guide and is labelled that way in the interface.
 */
public final class GearAdvisor {
	private static final List<String> ARMOR = List.of("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS");
	private static final List<String> EXTRA = List.of("NECKLACE", "CLOAK", "BELT", "GLOVES", "BRACELET");

	/** What an activity values. The numbers convert each stat to a comparable score. */
	public enum Activity {
		MELEE("Melee", List.of("SWORD", "LONGSWORD"), Map.of("damage", 1.0, "strength", 1.0, "critical_damage", 1.0, "critical_chance", 1.0, "attack_speed", 1.0,
				"ferocity", 2.0, "health", 0.05, "defense", 0.05), false),
		MAGE("Mage", List.of("SWORD", "WAND"), Map.of("intelligence", 1.0, "ability_damage_percent", 5.0, "damage", 0.3, "health", 0.05, "defense", 0.05), false),
		RANGED("Ranged", List.of("BOW"), Map.of("damage", 1.0, "strength", 1.0, "critical_damage", 1.0, "critical_chance", 1.0, "ferocity", 2.0, "health", 0.05), false),
		SURVIVAL("Survivability", List.of(), Map.of("health", 1.0, "defense", 1.5, "true_defense", 10.0, "vitality", 3.0), false),
		DUNGEONS("Dungeon gear", List.of("SWORD", "LONGSWORD", "BOW"), Map.of("damage", 1.0, "strength", 1.0, "critical_damage", 1.0, "intelligence", 0.6, "health", 0.1, "defense", 0.1), true),
		MINING("Mining", List.of("PICKAXE", "DRILL", "GAUNTLET"), Map.of("mining_speed", 0.5, "mining_fortune", 2.0, "pristine", 40.0, "gemstone_fortune", 1.0,
				"breaking_power", 20.0), false),
		FARMING("Farming", List.of("FARMING_TOOL", "AXE"), Map.of("farming_fortune", 1.0, "bonus_pest_chance", 0.5, "walk_speed", 0.1), false),
		FISHING("Fishing", List.of("FISHING_ROD"), Map.of("fishing_speed", 1.0, "sea_creature_chance", 10.0, "treasure_chance", 8.0, "trophy_fish_chance", 2.0), false),
		FORAGING("Foraging", List.of("AXE"), Map.of("sweep", 4.0, "foraging_fortune", 1.0, "foraging_wisdom", 2.0), false),
		HUNTING("Hunting", List.of("LASSO", "FISHING_NET", "TRAP"), Map.of("hunting_fortune", 1.0, "hunter_fortune", 1.0, "pull", 5.0, "hunting_wisdom", 1.0), false);

		private final String label;
		private final List<String> tools;
		private final Map<String, Double> weights;
		private final boolean dungeonOnly;

		Activity(String label, List<String> tools, Map<String, Double> weights, boolean dungeonOnly) {
			this.label = label;
			this.tools = tools;
			this.weights = weights;
			this.dungeonOnly = dungeonOnly;
		}

		public String label() {
			return label;
		}

		/** Stats this activity counts, for the explanation in the interface. */
		public Set<String> stats() {
			return weights.keySet();
		}

		public double score(ItemInfo i) {
			double sum = 0;
			for (var e : weights.entrySet()) {
				sum += i.stat(e.getKey()) * e.getValue();
			}
			return sum;
		}
	}

	/** @param missing requirements that are not met or not confirmed; empty when the item is usable */
	public record Option(ItemInfo item, double score, Estimate cost, List<Requirement> missing, boolean usable, boolean unsure) {
	}

	/**
	 * @param owned best item of this kind the mod has seen, or null
	 * @param seen  whether any place that can hold it was looked at; otherwise "nothing owned" is not certain
	 * @param next  better items the player can use, cheapest gain first
	 * @param goal  strongest item with a missing requirement
	 */
	public record Slot(String slot, @Nullable ItemInfo owned, double ownedScore, boolean seen, List<Option> next, @Nullable Option goal) {
	}

	private final Dataset data;
	private final Progress progress;
	private final ProfileData profile;
	private final Costs costs;

	public GearAdvisor(Progress progress, ProfileData profile, Costs costs) {
		this.data = progress.data();
		this.progress = progress;
		this.profile = profile;
		this.costs = costs;
	}

	public List<Slot> advise(Activity a) {
		List<Slot> out = new ArrayList<>();
		if (!a.tools.isEmpty()) {
			out.add(slot(a, a == Activity.FISHING ? "Rod" : a == Activity.MINING || a == Activity.FARMING || a == Activity.FORAGING || a == Activity.HUNTING ? "Tool" : "Weapon", a.tools));
		}
		for (String s : ARMOR) {
			out.add(slot(a, name(s), List.of(s)));
		}
		for (String s : EXTRA) {
			if (s.equals("BRACELET")) {
				continue;
			}
			out.add(slot(a, name(s), s.equals("GLOVES") ? List.of("GLOVES", "BRACELET") : List.of(s)));
		}
		out.removeIf(s -> s.owned == null && s.next.isEmpty() && s.goal == null);
		return out;
	}

	private static String name(String s) {
		return s.charAt(0) + s.substring(1).toLowerCase(java.util.Locale.ROOT);
	}

	private Slot slot(Activity a, String label, List<String> kinds) {
		List<ItemInfo> all = new ArrayList<>();
		ItemInfo owned = null;
		double best = 0;
		for (ItemInfo i : data.items().values()) {
			if (i.category() == null || !kinds.contains(i.category()) || i.rift() || a.dungeonOnly && !i.dungeon()) {
				continue;
			}
			double s = a.score(i);
			if (s <= 0) {
				continue;
			}
			all.add(i);
			if (profile.owns(i.id()) && s > best) {
				owned = i;
				best = s;
			}
		}
		List<Option> usable = new ArrayList<>();
		Option goal = null;
		for (ItemInfo i : all) {
			double s = a.score(i);
			if (s <= best) {
				continue;
			}
			List<Requirement> missing = new ArrayList<>();
			boolean unmet = false;
			boolean unsure = false;
			for (Requirement r : i.useRequirements()) {
				Evaluator.Check c = Evaluator.check(r, progress, profile);
				if (c != Evaluator.Check.MET) {
					missing.add(r);
					unmet |= c == Evaluator.Check.UNMET;
					unsure |= c == Evaluator.Check.UNKNOWN;
				}
			}
			Option o = new Option(i, s, costs.upgrade(i.id(), null), missing, !unmet, unsure);
			if (!unmet) {
				usable.add(o);
			} else if (goal == null || s > goal.score) {
				goal = o;
			}
		}
		double base = best;
		// Smallest meaningful step first for beginners, but always with the strongest usable item in the list.
		usable.sort(Comparator.comparingDouble((Option o) -> value(o, base)).reversed());
		List<Option> next = new ArrayList<>(usable.subList(0, Math.min(4, usable.size())));
		usable.stream().max(Comparator.comparingDouble(Option::score)).filter(o -> !next.contains(o)).ifPresent(o -> {
			if (next.size() == 4) {
				next.removeLast();
			}
			next.add(o);
		});
		return new Slot(label, owned, best, !profile.storage.isEmpty(), next, goal);
	}

	/** Gain per coin on a log scale; items without a price rank by gain alone, below priced ones of equal gain. */
	private static double value(Option o, double owned) {
		double gain = o.score - owned;
		return o.cost.complete() ? gain / Math.log(10 + o.cost.coins()) : gain / Math.log(10 + 500_000_000.0);
	}
}
