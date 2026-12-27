package dev.progressionmaster.engine;

import dev.progressionmaster.data.Category;
import java.util.EnumSet;
import java.util.Set;

/**
 * Recommendation modes. The weights say how much each factor counts before the player's own sliders are applied.
 */
public enum Focus {
	BALANCED("Balanced", 1, 1, 0.8, 1, 0.6),
	FAST_XP("Fastest SkyBlock XP", 2, 0.4, 1.6, 0.4, 0.4),
	CHEAP_XP("Cheapest SkyBlock XP", 1.2, 2.4, 0.6, 0.4, 0.2),
	STATS("Best permanent upgrades", 0.3, 0.8, 0.6, 0.6, 2.4),
	EQUIPMENT("Equipment improvement", 0.5, 1, 0.8, 0.8, 1.8, Category.ACCESSORIES, Category.PETS),
	MONEY("Money-making", 0.2, 1, 1, 2.2, 0.2),
	COMBAT("Combat", 1, 0.8, 0.8, 1.2, 1, Category.COMBAT, Category.BESTIARY),
	DUNGEONS("Dungeons", 1, 0.8, 0.8, 1.2, 0.8, Category.DUNGEONS),
	SLAYER("Slayer", 1, 0.8, 0.8, 1.2, 0.8, Category.SLAYERS),
	MINING("Mining", 1, 0.8, 0.8, 1.2, 0.8, Category.MINING),
	FARMING("Farming", 1, 0.8, 0.8, 1.2, 0.8, Category.FARMING),
	FISHING("Fishing", 1, 0.8, 0.8, 1.2, 0.8, Category.FISHING),
	FORAGING("Foraging", 1, 0.8, 0.8, 1.2, 0.8, Category.FORAGING),
	HUNTING("Hunting", 1, 0.8, 0.8, 1.2, 0.8, Category.HUNTING),
	CRIMSON("Crimson Isle", 1, 0.8, 0.8, 1.2, 0.8, Category.CRIMSON),
	RIFT("Rift", 1, 0.8, 0.8, 1.2, 0.8, Category.RIFT),
	COMPLETIONIST("Completionist", 0.4, 0.4, 2.2, 0.6, 0.2),
	GOALS("Custom goals", 0.6, 0.8, 0.8, 1.6, 0.4);

	private final String label;
	final double xp;
	final double cost;
	final double close;
	final double unlock;
	final double stats;
	private final Set<Category> only;

	Focus(String label, double xp, double cost, double close, double unlock, double stats, Category... only) {
		this.label = label;
		this.xp = xp;
		this.cost = cost;
		this.close = close;
		this.unlock = unlock;
		this.stats = stats;
		this.only = only.length == 0 ? EnumSet.noneOf(Category.class) : EnumSet.of(only[0], only);
	}

	public String label() {
		return label;
	}

	/** Categories this mode is limited to; empty for all. */
	public Set<Category> only() {
		return only;
	}
}
