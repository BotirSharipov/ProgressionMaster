package dev.progressionmaster.engine;

import dev.progressionmaster.data.Category;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Orders Bestiary families by how little is left until their next tier. */
public final class BestiaryRanking {
	public enum Order {
		EASIEST("Easiest"), CLOSEST("Closest");

		private final String label;

		Order(String label) {
			this.label = label;
		}

		public String label() {
			return label;
		}
	}

	/** Every kill ladder has at least this many tiers, so their sizes can be compared here. */
	private static final int YARDSTICK = 5;

	/**
	 * @param left   kills until the next tier, NaN when the kills are unknown. Kills since the last reading are not seen, so
	 *               fewer may be needed
	 * @param effort {@code left} relative to the size of the family's ladder. Hypixel gives mobs that are hard to farm
	 *               shorter ladders, which makes this a hint about effort, not a measured time
	 */
	public record Entry(Status status, double left, double effort) {
		public boolean known() {
			return status.known();
		}

		/** Number of the tier that comes next. */
		public int tier() {
			return status.reached() + 1;
		}
	}

	private BestiaryRanking() {
	}

	/** Unfinished families: those open now, then locked or out of season ones, then those nobody has read yet. */
	public static List<Entry> of(Progress progress, Order order) {
		List<Entry> out = new ArrayList<>();
		for (var o : progress.data().in(Category.BESTIARY)) {
			Status s = progress.of(o);
			if (o.sumOf() != null || s.state() == State.NOT_APPLICABLE || s.next() == null) {
				continue;
			}
			double left = s.known() ? s.next().at() - s.value() : Double.NaN;
			out.add(new Entry(s, left, left / o.tiers().get(Math.min(YARDSTICK, o.tiers().size()) - 1).at()));
		}
		Comparator<Entry> by = order == Order.CLOSEST ? Comparator.comparingDouble(Entry::left).thenComparingDouble(Entry::effort)
				: Comparator.comparingDouble(Entry::effort).thenComparingDouble(Entry::left);
		out.sort(Comparator.comparingInt(BestiaryRanking::group).thenComparing(by).thenComparing(e -> e.status().objective().id()));
		return List.copyOf(out);
	}

	/** The first families that can be worked on now. */
	public static List<Entry> open(List<Entry> ranked, int limit) {
		return ranked.stream().filter(e -> group(e) == 0).limit(limit).toList();
	}

	private static int group(Entry e) {
		return !e.known() ? 2 : e.status().state().open() ? 0 : 1;
	}
}
