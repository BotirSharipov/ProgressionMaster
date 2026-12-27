package dev.progressionmaster.track;

import dev.progressionmaster.profile.GameMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** What one menu, message or display update says. Collected first, then applied to the profile in one step. */
public final class Reading {
	/** @param minimum the true value may be higher */
	public record Value(String objective, double value, boolean minimum) {
	}

	public record Xp(int earned, int max) {
	}

	public final List<Value> values = new ArrayList<>();
	public final Map<String, Xp> tasks = new HashMap<>();
	public final Map<String, Double> balances = new HashMap<>();
	public final Map<String, Integer> shards = new HashMap<>();
	/** Total SkyBlock XP, or -1. */
	public int skyblockXp = -1;
	/** XP within the current level, from the action bar; -1 when absent. */
	public int levelXp = -1;
	public int gainedXp;
	public @Nullable String profile;
	/** Permanent id of the active profile. */
	public @Nullable String profileId;
	public @Nullable GameMode mode;
	public boolean coop;
	public final Set<String> donated = new HashSet<>();

	public void set(String objective, double value) {
		values.add(new Value(objective, value, false));
	}

	public void atLeast(String objective, double value) {
		values.add(new Value(objective, value, true));
	}

	public boolean isEmpty() {
		return values.isEmpty() && tasks.isEmpty() && balances.isEmpty() && shards.isEmpty() && skyblockXp < 0 && levelXp < 0 && gainedXp == 0
				&& profile == null && profileId == null && mode == null && !coop && donated.isEmpty();
	}
}
