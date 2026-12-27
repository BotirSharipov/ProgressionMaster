package dev.progressionmaster.engine;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A suggested next step.
 *
 * @param target     value to reach
 * @param tier       index of the tier that is reached
 * @param score      0 to 100
 * @param parts      how the score came together, largest first
 * @param estimate   cost of the step; unknown parts are listed in it
 * @param hours      time from the player's own recorded pace, or null
 * @param unlocks    how many objectives wait for this step
 * @param affordable null when the budget or the cost is unknown
 * @param missing    other currencies that are still missing, in words; null when balances are not known
 * @param benefits   what finishing the step gives
 */
public record Recommendation(Status status, double target, int tier, double score, List<Part> parts, Estimate estimate,
		@Nullable Double hours, int unlocks, @Nullable Boolean affordable, @Nullable List<String> missing, List<String> benefits) {
	/**
	 * @param value  normalised factor from 0 to 1
	 * @param points contribution to the score
	 * @param why    plain explanation
	 */
	public record Part(String name, double value, double points, String why) {
	}

	public int xp() {
		int sum = 0;
		for (int i = status.reached(); i <= tier; i++) {
			sum += status.objective().tiers().get(i).xp();
		}
		return sum;
	}
}
