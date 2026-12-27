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
