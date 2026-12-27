package dev.progressionmaster.engine;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.ShardData;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.price.PriceBook;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Finds the cheapest way to obtain attribute shards by comparing market prices with fusion. All outputs are guaranteed
 * amounts; perks that sometimes double a fusion are deliberately not counted.
 */
public final class ShardPlanner {
	/** @param fusion null when buying is cheapest */
	public record Best(double cost, ShardData.@Nullable Fusion fusion) {
	}

	/**
	 * One line of a fusion tree.
	 *
	 * @param amount how many shards are needed
	 * @param made   how many the fusions produce; at least {@code amount}
	 */
	public record Line(ShardData.Shard shard, int amount, int made, int fusions, int depth, @Nullable Double cost, boolean buy) {
	}

	private final Dataset data;
	private final Map<String, Best> best = new HashMap<>();

	public ShardPlanner(Dataset data, PriceBook prices, boolean market) {
		this.data = data;
		ShardData sd = data.shards();
		if (market) {
			for (ShardData.Shard s : sd.shards().values()) {
				Double p = prices.bazaar().get(s.internalId());
				if (p != null) {
					best.put(s.id(), new Best(p, null));
				}
			}
		}
		// Costs only ever fall and every fusion step adds cost, so repeating until nothing changes reaches the minimum.
		for (int round = 0; round < 40; round++) {
			boolean changed = false;
			for (var e : sd.fusions().entrySet()) {
				Best now = best.get(e.getKey());
				double least = now == null ? Double.MAX_VALUE : now.cost;
				ShardData.Fusion pick = null;
				for (ShardData.Fusion f : e.getValue()) {
					Best a = best.get(f.first());
					Best b = best.get(f.second());
					if (a == null || b == null) {
						continue;
					}
					double c = (a.cost * sd.shards().get(f.first()).fuseAmount() + b.cost * sd.shards().get(f.second()).fuseAmount()) / f.output();
					if (c < least * 0.999999) {
						least = c;
						pick = f;
					}
				}
				if (pick != null) {
					best.put(e.getKey(), new Best(least, pick));
					changed = true;
				}
			}
			if (!changed) {
				break;
			}
		}
	}

	public @Nullable Best best(String shard) {
		return best.get(shard);
	}

	/** Shards needed to raise an attribute from {@code reached} levels to {@code target}. */
	public static int needed(Objective attribute, int reached, int target) {
		int sum = 0;
		for (int i = reached; i < Math.min(target, attribute.tiers().size()); i++) {
			Tier t = attribute.tiers().get(i);
			if (t.cost() != null && t.cost().items() != null) {
				sum += (int) t.cost().items().getFirst().amount();
			}
		}
		return sum;
	}

	public List<Line> plan(String shard, int amount) {
		List<Line> out = new ArrayList<>();
		walk(shard, amount, 0, out, new ArrayList<>());
		return out;
	}

	private void walk(String id, int amount, int depth, List<Line> out, List<String> path) {
		ShardData.Shard s = data.shards().shards().get(id);
		if (s == null || amount <= 0 || out.size() > 200) {
			return;
		}
		Best b = best.get(id);
		if (b == null || b.fusion == null || path.contains(id) || depth > 12) {
			out.add(new Line(s, amount, amount, 0, depth, b == null ? null : Double.valueOf(b.cost * amount), true));
			return;
		}
		int fusions = Math.ceilDiv(amount, b.fusion.output());
		out.add(new Line(s, amount, fusions * b.fusion.output(), fusions, depth, b.cost * amount, false));
		path.add(id);
		walk(b.fusion.first(), fusions * data.shards().shards().get(b.fusion.first()).fuseAmount(), depth + 1, out, path);
		walk(b.fusion.second(), fusions * data.shards().shards().get(b.fusion.second()).fuseAmount(), depth + 1, out, path);
		path.removeLast();
	}
}
