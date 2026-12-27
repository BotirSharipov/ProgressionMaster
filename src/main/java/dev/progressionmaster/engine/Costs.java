package dev.progressionmaster.engine;

import dev.progressionmaster.data.Cost;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Ingredient;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.price.PriceBook;
import dev.progressionmaster.profile.GameMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Prices items and tiers. On profiles without a market only NPC prices count, so most things list materials instead. */
public final class Costs {
	private static final Set<String> COINS = Set.of("SKYBLOCK_COIN", "coins");
	private final Dataset data;
	private final PriceBook prices;
	private final boolean market;
	private final Map<String, Double> cache = new HashMap<>();
	private final Set<String> visiting = new HashSet<>();

	public Costs(Dataset data, PriceBook prices, GameMode mode) {
		this.data = data;
		this.prices = prices;
		this.market = mode.market();
	}

	/** Cheapest known way to get one item in coins, or null. */
	public @Nullable Double price(String id) {
		if (COINS.contains(id)) {
			return 1.0;
		}
		if (cache.containsKey(id)) {
			return cache.get(id);
		}
		if (!visiting.add(id)) {
			return null;
		}
		ItemInfo item = data.item(id);
		Double best = item == null ? null : item.npcPrice();
		if (market) {
			best = min(best, prices.bazaar().get(id));
			best = min(best, prices.lowestBin().get(id));
		}
		if (item != null && item.recipe() != null) {
			best = min(best, craft(item.recipe()));
		}
		visiting.remove(id);
		// A result found while an ancestor is still open may miss that ancestor, so only top-level results are final.
		if (visiting.isEmpty() || best != null) {
			cache.put(id, best);
		}
		return best;
	}

	private @Nullable Double craft(ItemInfo.Recipe r) {
		double sum = 0;
		for (Ingredient i : r.inputs()) {
			Double p = price(i.id());
			if (p == null) {
				return null;
			}
			sum += p * i.amount();
		}
		return sum / Math.max(1, r.count());
	}

	private static @Nullable Double min(@Nullable Double a, @Nullable Double b) {
		return a == null ? b : b == null ? a : Double.valueOf(Math.min(a, b));
	}

	public Estimate items(List<Ingredient> list) {
		double coins = 0;
		List<String> missing = new ArrayList<>();
		for (Ingredient i : list) {
			Double p = price(i.id());
			if (p == null) {
				missing.add(data.itemName(i.id()));
			} else {
				coins += p * i.amount();
			}
		}
		return new Estimate(coins, List.copyOf(list), List.of(), missing);
	}

	/** Materials to craft an item that replaces {@code owned}, or its price when it has no recipe. */
	public Estimate upgrade(String id, @Nullable String owned) {
		ItemInfo item = data.item(id);
		Estimate buy = items(List.of(new Ingredient(id, 1)));
		if (item == null || item.recipe() == null) {
			return buy;
		}
		// Only one copy of the previous tier is already there; recipes may need several.
		List<Ingredient> inputs = item.recipe().inputs().stream().map(i -> i.id().equals(owned) ? new Ingredient(i.id(), i.amount() - 1) : i).filter(i -> i.amount() > 0).toList();
		if (inputs.isEmpty()) {
			return buy;
		}
		Estimate craft = items(inputs);
		return !craft.unpriced().isEmpty() && buy.complete() || buy.complete() && buy.coins() < craft.coins() ? buy : craft;
	}

	/**
	 * Compares prices in other currencies, such as "4,000 Copper", with what the player has.
	 *
	 * @return missing amounts in words; empty when everything is covered; null when a balance is not known
	 */
	public static @Nullable List<String> shortOf(Estimate e, dev.progressionmaster.profile.ProfileData p) {
		Map<String, Double> need = new java.util.LinkedHashMap<>();
		for (String o : e.other()) {
			int space = o.indexOf(' ');
			double n = space < 0 ? Double.NaN : dev.progressionmaster.util.Text.number(o.substring(0, space));
			if (Double.isNaN(n)) {
				return null;
			}
			need.merge(o.substring(space + 1), n, Double::sum);
		}
		for (Ingredient i : e.materials()) {
			if (i.id().startsWith("ESSENCE_")) {
				String s = i.id().substring(8).toLowerCase(java.util.Locale.ROOT);
				need.merge(Character.toUpperCase(s.charAt(0)) + s.substring(1) + " Essence", (double) i.amount(), Double::sum);
			}
		}
		List<String> missing = new ArrayList<>();
		for (var n : need.entrySet()) {
			dev.progressionmaster.profile.Tracked have = p.balances.get(n.getKey());
			if (have == null) {
				return null;
			}
			if (have.value() < n.getValue()) {
				missing.add(dev.progressionmaster.util.Fmt.whole(Math.ceil(n.getValue() - have.value())) + " " + n.getKey());
			}
		}
		return missing;
	}

	/** Cost of one tier of an objective. */
	public Estimate tier(Objective o, int index) {
		Tier t = o.tiers().get(index);
		Cost c = t.cost();
		if (c != null) {
			Estimate e = new Estimate(c.coins() == null ? 0 : c.coins(), List.of(), c.other() == null ? List.of() : List.of(c.other()), List.of());
			if (c.items() != null) {
				e = e.plus(items(c.items()));
			}
			if (c.item() != null) {
				Cost before = index == 0 ? null : o.tiers().get(index - 1).cost();
				e = e.plus(upgrade(c.item(), before == null ? null : before.item()));
			}
			return e;
		}
		if (o.type() == Objective.Type.ITEM && index < o.items().size()) {
			return upgrade(o.items().get(index), index == 0 ? null : o.items().get(index - 1));
		}
		if (o.type() == Objective.Type.DONATION) {
			return items(o.items().stream().map(i -> new Ingredient(i, 1)).toList());
		}
		return Estimate.UNKNOWN;
	}

	/** Cost of all tiers from {@code from} up to the one that reaches {@code at}. */
	public Estimate between(Objective o, int from, double at) {
		Estimate sum = null;
		int to = Math.max(from + 1, o.tiersAt(at));
		for (int i = from; i < Math.min(to, o.tiers().size()); i++) {
			Estimate e = tier(o, i);
			if (e == Estimate.UNKNOWN) {
				return e;
			}
			sum = sum == null ? e : sum.plus(e);
		}
		return sum == null ? Estimate.UNKNOWN : sum;
	}
}
