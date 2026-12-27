package dev.progressionmaster.engine;

import dev.progressionmaster.data.Ingredient;
import java.util.ArrayList;
import java.util.List;

/**
 * Price of something. Parts without a price are listed, never counted as free.
 *
 * @param coins     total of the parts that have a price
 * @param materials what has to be obtained
 * @param other     prices in currencies without a coin value
 * @param unpriced  names of the parts without a price
 */
public record Estimate(double coins, List<Ingredient> materials, List<String> other, List<String> unpriced) {
	/** Nothing is known about the price. */
	public static final Estimate UNKNOWN = new Estimate(0, List.of(), List.of(), List.of("Cost not published"));

	/** Every part has a coin price. */
	public boolean complete() {
		return unpriced.isEmpty() && other.isEmpty();
	}

	/** Usable as a lower bound. */
	public boolean partial() {
		return !complete() && coins > 0;
	}

	public Estimate plus(Estimate o) {
		List<Ingredient> m = new ArrayList<>(materials);
		for (Ingredient i : o.materials) {
			int at = -1;
			for (int k = 0; k < m.size(); k++) {
				if (m.get(k).id().equals(i.id())) {
					at = k;
				}
			}
			if (at < 0) {
				m.add(i);
			} else {
				m.set(at, new Ingredient(i.id(), m.get(at).amount() + i.amount()));
			}
		}
		List<String> ot = new ArrayList<>(other);
		ot.addAll(o.other);
		List<String> un = new ArrayList<>(unpriced);
		o.unpriced.stream().filter(x -> !un.contains(x)).forEach(un::add);
		return new Estimate(coins + o.coins, m, ot, un);
	}
}
