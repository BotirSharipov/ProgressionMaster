package dev.progressionmaster.data;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * How fields of an imported profile become progress. Plain data from the dataset, so a renamed field needs no code.
 *
 * @param balances    [name, path] of currencies
 * @param inventories [place, path] of encoded item lists; {@code *} stands for any key
 */
public record ApiMap(List<Rule> rules, List<List<String>> balances, List<List<String>> inventories) {
	/**
	 * @param obj     objective to fill, or null when {@code task} is set
	 * @param op      how to read the field, see {@code ProgressionDataMapper}
	 * @param section area shown in the synchronisation report
	 * @param xp      XP per unit, for task totals
	 * @param zero    the surrounding map leaves out zero values, so a missing key there means zero
	 * @param shared  all co-op members count
	 * @param minimum the real value may be higher
	 * @param status  "corroborated" by two or more independent readers, or "partial"
	 */
	public record Rule(@Nullable String obj, @Nullable String task, String op, String path, String section, int xp, @Nullable String key,
			@Nullable List<String> keys, @Nullable Map<String, Integer> weights, boolean zero, boolean shared, boolean minimum, String status) {
	}
}
