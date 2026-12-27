package dev.progressionmaster.engine;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Ingredient;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.data.UpgradeData;
import dev.progressionmaster.profile.OwnedItem;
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
	public record Slot(String slot, @Nullable ItemInfo owned, double ownedScore, boolean seen, List<Option> next, @Nullable Option goal, @Nullable Improvement improvement) {
	}

	/**
	 * One way to improve the item the player already has.
	 *
	 * @param gain  score added for the activity; 0 when the effect is not a plain stat
	 * @param exact the stats are published numbers; otherwise only the existence of the upgrade is known
	 */
	public record Upgrade(String name, String detail, double gain, Estimate cost, boolean exact) {
	}

	/**
	 * @param item      the item with its applied upgrades; null when only its id was seen
	 * @param extra     score of the applied upgrades that can be calculated
	 * @param upgrades  what is still missing, best value first
	 * @param verdict   whether upgrading or replacing looks better, in words
	 */
	public record Improvement(@Nullable OwnedItem item, double extra, List<Upgrade> upgrades, String verdict) {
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
		return new Slot(label, owned, best, !profile.storage.isEmpty(), next, goal, owned == null ? null : improve(a, owned, best, next));
	}

	private @Nullable OwnedItem instance(String id) {
		OwnedItem best = null;
		for (List<OwnedItem> l : profile.gear.values()) {
			for (OwnedItem i : l) {
				// With several copies the most upgraded one is the one in use.
				if (i.id().equals(id) && (best == null || invested(i) > invested(best))) {
					best = i;
				}
			}
		}
		return best;
	}

	private static int invested(OwnedItem i) {
		return i.stars() * 3 + i.potato() + (i.recomb() ? 10 : 0) + i.enchants().values().stream().mapToInt(Integer::intValue).sum() + i.gems() * 3;
	}

	private static double score(Activity a, Map<String, Double> stats) {
		double sum = 0;
		for (var e : stats.entrySet()) {
			sum += e.getValue() * a.weights.getOrDefault(e.getKey(), 0.0);
		}
		return sum;
	}

	private static final List<String> RARITIES = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE");

	private static String rarity(ItemInfo i, boolean recomb) {
		int n = RARITIES.indexOf(i.rarity() == null ? "COMMON" : i.rarity());
		return n < 0 ? "COMMON" : RARITIES.get(Math.min(RARITIES.size() - 1, n + (recomb ? 1 : 0)));
	}

	private static boolean fits(UpgradeData.Reforge r, ItemInfo i) {
		String c = i.category() == null ? "" : i.category();
		for (String t : r.types()) {
			boolean ok = switch (t) {
				case "ARMOR" -> ARMOR.contains(c);
				case "EQUIPMENT" -> EXTRA.contains(c);
				case "SWORD" -> c.equals("SWORD") || c.equals("LONGSWORD");
				case "PICKAXE" -> c.equals("PICKAXE") || c.equals("DRILL") || c.equals("GAUNTLET");
				case "ROD" -> c.startsWith("FISHING_ROD") || c.equals("FISHING_WEAPON");
				default -> t.equals(c);
			};
			if (ok) {
				return true;
			}
		}
		return false;
	}

	/** Lists what can still be applied to an owned item. Stats come from published tables; anything else is marked. */
	private Improvement improve(Activity a, ItemInfo info, double base, List<Option> replacements) {
		OwnedItem own = instance(info.id());
		if (own == null) {
			return new Improvement(null, 0, List.of(), "Its enchantments and reforge have not been read yet. Open the place it is stored in, or synchronise.");
		}
		UpgradeData u = data.upgrades();
		String cat = info.category() == null ? "" : info.category();
		boolean armor = ARMOR.contains(cat);
		boolean weapon = List.of("SWORD", "LONGSWORD", "BOW", "FISHING_WEAPON", "WAND").contains(cat);
		String rarity = rarity(info, own.recomb());
		List<Upgrade> out = new ArrayList<>();
		double extra = 0;

		UpgradeData.Reforge now = own.reforge() == null ? null : u.reforges().stream().filter(r -> r.id().equals(own.reforge())).findFirst().orElse(null);
		double reforge = now == null ? 0 : score(a, now.stats().getOrDefault(rarity, Map.of()));
		extra += reforge;
		UpgradeData.Reforge better = null;
		double most = reforge;
		for (UpgradeData.Reforge r : u.reforges()) {
			double s = fits(r, info) ? score(a, r.stats().getOrDefault(rarity, Map.of())) : 0;
			if (s > most) {
				most = s;
				better = r;
			}
		}
		if (better != null) {
			Estimate cost = Estimate.UNKNOWN;
			String how = "Basic reforge, rolled at random by the Blacksmith";
			if (better.stone() != null) {
				Double fee = better.cost() == null ? null : better.cost().get(rarity);
				cost = costs.items(List.of(new Ingredient(better.stone(), 1), new Ingredient("SKYBLOCK_COIN", fee == null ? 0 : (int) Math.round(fee))));
				how = "Apply " + better.stoneName() + " in a Reforge Anvil";
			}
			out.add(new Upgrade("Reforge to " + better.name(), how + (now != null ? ", replaces " + now.name() : "") + (now != null && now.ability() != null ? ", whose ability is not counted here" : ""), most - reforge, cost, true));
		}

		double book = weapon ? score(a, u.bookWeapon()) : armor ? score(a, u.bookArmor()) : 0;
		extra += book * own.potato();
		if (book > 0 && own.potato() < 10) {
			int n = 10 - own.potato();
			out.add(new Upgrade("Hot Potato Books", n + " of 10 still fit", n * book, costs.items(List.of(new Ingredient("HOT_POTATO_BOOK", n))), true));
		} else if (book > 0 && own.potato() < 15) {
			int n = 15 - own.potato();
			out.add(new Upgrade("Fuming Potato Books", n + " of 5 still fit", n * book, costs.items(List.of(new Ingredient("FUMING_POTATO_BOOK", n))), true));
		}

		double star = info.dungeon() && a.dungeonOnly ? u.starDungeon() : u.star();
		int max = info.stars().size();
		extra += base * star * Math.min(own.stars(), max);
		if (own.stars() < max) {
			List<Ingredient> need = info.stars().get(own.stars());
			out.add(new Upgrade("Star " + (own.stars() + 1) + " of " + max, "Adds " + Math.round(star * 100) + "% of the item's stats" + (star == u.starDungeon() ? " in the Catacombs" : ""), base * star, costs.items(need), true));
		} else if (info.dungeon() && max >= 5 && own.stars() < 10 && a.dungeonOnly) {
			String id = List.of("FIRST", "SECOND", "THIRD", "FOURTH", "FIFTH").get(Math.clamp(own.stars() - 5, 0, 4)) + "_MASTER_STAR";
			out.add(new Upgrade("Master Star " + (own.stars() - 4), "Works in Master Mode only", 0, costs.items(List.of(new Ingredient(id, 1))), false));
		}

		if (!own.recomb()) {
			double next = now == null ? 0 : score(a, now.stats().getOrDefault(rarity(info, true), Map.of())) - reforge;
			out.add(new Upgrade("Recombobulator 3000", "Raises the rarity once" + (now == null ? "" : ", which strengthens " + now.name()), Math.max(0, next), costs.items(List.of(new Ingredient("RECOMBOBULATOR_3000", 1))), true));
		}
		if (own.gems() < info.gemSlots()) {
			out.add(new Upgrade((info.gemSlots() - own.gems()) + " empty gemstone slot" + (info.gemSlots() - own.gems() == 1 ? "" : "s"), "Best stone for this activity: " + gem(a), 0, Estimate.UNKNOWN, false));
		}
		enchants(cat, own, out);

		out.sort(Comparator.comparingDouble((Upgrade x) -> worth(x.gain, x.cost)).reversed());
		Option replace = replacements.isEmpty() ? null : replacements.getFirst();
		Upgrade first = out.stream().filter(x -> x.gain > 0).findFirst().orElse(null);
		String verdict;
		if (first == null && replace == null) {
			verdict = "Nothing better was found by stats.";
		} else if (replace == null) {
			verdict = "No stronger item is open to you by stats, so improve this one. " + first.name + " adds the most for its price" + (first.cost.complete() ? "." : ", as far as prices are known.");
		} else if (first != null && worth(first.gain, first.cost) >= worth(replace.score - base, replace.cost)) {
			verdict = "Improve it first: " + first.name + " adds more for its price than switching to " + replace.item.name() + ".";
		} else {
			boolean dear = profile.spendable() >= 0 && replace.cost.coins() > profile.spendable();
			verdict = replace.item.name() + " adds more for its price than improving this one." + (dear ? " It is above your budget, so save up first." : "");
		}
		return new Improvement(own, extra, List.copyOf(out), verdict);
	}

	private String gem(Activity a) {
		return data.upgrades().gems().entrySet().stream().max(Comparator.comparingDouble(e -> e.getValue().fine().getOrDefault("LEGENDARY", 0.0) * a.weights.getOrDefault(e.getValue().stat(), 0.0)))
				.filter(e -> a.weights.containsKey(e.getValue().stat())).map(e -> e.getKey().charAt(0) + e.getKey().substring(1).toLowerCase(java.util.Locale.ROOT)).orElse("depends on the slot");
	}

	private void enchants(String cat, OwnedItem own, List<Upgrade> out) {
		UpgradeData u = data.upgrades();
		List<String> fitting = u.enchants().getOrDefault(cat, u.enchants().getOrDefault(cat.replace('_', ' '), List.of()));
		if (fitting.isEmpty()) {
			return;
		}
		boolean ultimate = own.enchants().keySet().stream().anyMatch(e -> e.startsWith("ultimate_"));
		if (!ultimate && fitting.stream().anyMatch(e -> e.startsWith("ultimate_"))) {
			out.add(new Upgrade("Ultimate enchantment", "None applied. Fits: " + String.join(", ", fitting.stream().filter(e -> e.startsWith("ultimate_")).limit(6).map(GearAdvisor::enchant).toList()), 0, Estimate.UNKNOWN, false));
		}
		List<String> missing = new ArrayList<>();
		List<Ingredient> books = new ArrayList<>();
		for (String e : fitting) {
			int top = u.maxEnchant().getOrDefault(e, 0);
			int have = own.enchants().getOrDefault(e, 0);
			boolean blocked = u.exclusive().stream().anyMatch(g -> g.contains(e) && g.stream().anyMatch(x -> !x.equals(e) && own.enchants().containsKey(x)));
			if (e.startsWith("ultimate_") && have == 0 || blocked || have >= top) {
				continue;
			}
			missing.add(enchant(e) + (have > 0 ? " " + have + " to " + top : " " + top));
			books.add(new Ingredient("ENCHANTMENT_" + e.toUpperCase(java.util.Locale.ROOT) + "_" + top, 1));
		}
		if (!missing.isEmpty()) {
			out.add(new Upgrade(missing.size() + " enchantments can be added or raised", String.join(", ", missing.subList(0, Math.min(8, missing.size()))) + (missing.size() > 8 ? " and more" : "") + ". Some exclude each other.", 0, costs.items(books), false));
		}
	}

	private static String enchant(String id) {
		String s = id.replace("ultimate_", "").replace('_', ' ');
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private static double worth(double gain, Estimate cost) {
		return gain / Math.log(10 + (cost.complete() ? cost.coins() : Math.max(cost.coins(), 500_000_000.0)));
	}

	/** Gain per coin on a log scale; items without a price rank by gain alone, below priced ones of equal gain. */
	private static double value(Option o, double owned) {
		double gain = o.score - owned;
		return worth(gain, o.cost);
	}
}
