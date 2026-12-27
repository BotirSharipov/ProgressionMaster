package dev.progressionmaster.engine;

import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.profile.Tracked;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Evaluated progress of one objective.
 *
 * @param tracked  the value and where it came from; null when nothing is known
 * @param reached  number of finished tiers, meaningful only when {@code tracked} is set
 * @param blockers requirements that are known to be missing
 * @param unsure   requirements the mod cannot confirm
 * @param extra    finished tiers after a gap, for objectives whose tiers come in any order
 */
public record Status(Objective objective, State state, @Nullable Tracked tracked, int reached, List<Requirement> blockers,
		List<Requirement> unsure, java.util.Set<Integer> extra) {
	public Status(Objective objective, State state, @Nullable Tracked tracked, int reached, List<Requirement> blockers, List<Requirement> unsure) {
		this(objective, state, tracked, reached, blockers, unsure, java.util.Set.of());
	}

	/** Finished tiers, including ones done out of order. */
	public int finished() {
		return reached + extra.size();
	}

	public boolean known() {
		return tracked != null;
	}

	public double value() {
		return tracked == null ? 0 : tracked.value();
	}

	public @Nullable Tier next() {
		return reached < objective.tiers().size() ? objective.tiers().get(reached) : null;
	}

	/** Progress over the whole objective, by tiers, with partial credit for the current one. */
	public double fraction() {
		int n = objective.tiers().size();
		return reached >= n ? 1 : (finished() + tierFraction()) / n;
	}

	/** Progress from the last finished tier to the next. */
	public double tierFraction() {
		Tier next = next();
		if (next == null) {
			return 1;
		}
		double from = reached == 0 ? 0 : objective.tiers().get(reached - 1).at();
		return Math.clamp((value() - from) / (next.at() - from), 0, 1);
	}

	public int xpEarned() {
		int sum = 0;
		for (int i = 0; i < reached; i++) {
			sum += objective.tiers().get(i).xp();
		}
		for (int i : extra) {
			sum += objective.tiers().get(i - 1).xp();
		}
		return sum;
	}

	public int xpLeft() {
		return objective.totalXp() - xpEarned();
	}

	/** Experience left until the next level for objectives that have an experience curve; NaN otherwise. */
	public double experienceToNext() {
		double[] curve = objective.curve();
		if (curve == null || tracked == null || reached >= curve.length || next() == null) {
			return Double.NaN;
		}
		double from = reached == 0 ? 0 : curve[reached - 1];
		return (curve[reached] - from) * (1 - tierFraction());
	}
}
