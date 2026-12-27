package dev.progressionmaster.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Mirrors the JSON of an objective definition. */
final class RawObjective {
	@Nullable String id;
	@Nullable String name;
	@Nullable String cat;
	@Nullable String sub;
	@Nullable String type;
	@Nullable List<Tier> tiers;
	/** Evenly spaced tiers: [step, count, xp]. */
	int @Nullable [] linear;
	@Nullable String task;
	double @Nullable [] curve;
	@Nullable List<Requirement> req;
	@Nullable String icon;
	@Nullable String desc;
	@Nullable List<String> how;
	@Nullable String wiki;
	@Nullable String unit;
	@Nullable String src;
	@Nullable String scope;
	@Nullable List<String> exclude;
	@Nullable List<String> menu;
	@Nullable List<String> aliases;
	@Nullable String event;
	@Nullable String note;
	@Nullable List<String> item;
	@Nullable List<String> steps;
	@Nullable String status;
	boolean optional;
	@Nullable String sumOf;
	@Nullable List<String> impliedBy;
	@Nullable String stage;
	@Nullable Map<String, String> stages;
	@Nullable String rarity;
	Objective.@Nullable Slayer slayer;
	Objective.@Nullable Gear gear;

	List<Tier> expandTiers() {
		if (linear == null) {
			return tiers == null ? List.of() : tiers;
		}
		List<Tier> out = new ArrayList<>(linear[1]);
		for (int i = 1; i <= linear[1]; i++) {
			out.add(new Tier((double) linear[0] * i, linear[2], null, null, null, null));
		}
		return out;
	}
}
