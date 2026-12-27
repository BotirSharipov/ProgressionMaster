package dev.progressionmaster.data;

import dev.progressionmaster.util.Roman;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Immutable definition of something a player can progress. Read from the dataset files. */
public final class Objective {
	public enum Type {
		COUNTER, TIERED, LEVEL, ITEM, DONATION, UNLOCK, BOSS, QUEST, PET, PERK, DERIVED
	}

	/** Who shares the progress of this objective. */
	public enum Scope {
		PLAYER, COOP, ACCOUNT, PROFILE
	}

	/** @param cost quest price per boss tier, or null when it is not paid in coins */
	public record Slayer(String boss, List<Integer> xp, @Nullable List<Integer> cost) {
	}

	/** Suggested equipment per tier, with the wiki page it comes from. */
	public record Gear(String page, Map<String, List<String>> tiers) {
	}

	private final String id;
	private final String name;
	private final Category category;
	private final String sub;
	private final Type type;
	private final List<Tier> tiers;
	private final @Nullable String task;
	private final double @Nullable [] curve;
	private final List<Requirement> requirements;
	private final String icon;
	private final @Nullable String description;
	private final List<String> how;
	private final @Nullable String wiki;
	private final String unit;
	private final String source;
	private final Scope scope;
	private final Set<String> excludedModes;
	private final List<String> menuNames;
	private final List<String> aliases;
	private final @Nullable String event;
	private final @Nullable String note;
	private final List<String> items;
	private final List<String> steps;
	private final boolean verified;
	private final boolean optional;
	private final @Nullable String sumOf;
	private final List<String> impliedBy;
	private final Map<String, String> stages;
	private final @Nullable String rarity;
	private final @Nullable Slayer slayer;
	private final @Nullable Gear gear;
	private final int totalXp;

	Objective(RawObjective r) {
		id = require(r.id, "id");
		name = require(r.name, "name");
		category = Category.of(require(r.cat, "cat"));
		sub = r.sub == null ? "" : r.sub;
		type = Type.valueOf(require(r.type, "type").toUpperCase(java.util.Locale.ROOT));
		tiers = List.copyOf(r.expandTiers());
		if (tiers.isEmpty()) {
			throw new IllegalArgumentException(id + " has no tiers");
		}
		task = r.task;
		curve = r.curve;
		requirements = copy(r.req);
		icon = r.icon == null ? "minecraft:paper" : r.icon;
		description = r.desc;
		how = copy(r.how);
		wiki = r.wiki;
		unit = r.unit == null ? "" : r.unit;
		source = r.src == null ? "wiki" : r.src;
		scope = r.scope == null ? Scope.PROFILE : Scope.valueOf(r.scope.toUpperCase(java.util.Locale.ROOT));
		excludedModes = r.exclude == null ? Set.of() : Set.copyOf(r.exclude);
		menuNames = copy(r.menu);
		aliases = copy(r.aliases);
		event = r.event;
		note = r.note;
		items = copy(r.item);
		steps = copy(r.steps);
		verified = r.status == null || r.status.equals("verified");
		optional = r.optional;
		sumOf = r.sumOf;
		impliedBy = copy(r.impliedBy);
		stages = r.stages != null ? Map.copyOf(r.stages) : r.stage != null ? Map.of("1", r.stage) : Map.of();
		rarity = r.rarity;
		slayer = r.slayer;
		gear = r.gear;
		totalXp = tiers.stream().mapToInt(Tier::xp).sum();
	}

	private static String require(@Nullable String v, String field) {
		if (v == null || v.isBlank()) {
			throw new IllegalArgumentException("Objective without " + field);
		}
		return v;
	}

	private static <T> List<T> copy(@Nullable List<T> l) {
		return l == null ? List.of() : List.copyOf(l);
	}

	public String id() {
		return id;
	}

	public String name() {
		return name;
	}

	public Category category() {
		return category;
	}

	public String sub() {
		return sub;
	}

	public Type type() {
		return type;
	}

	public List<Tier> tiers() {
		return tiers;
	}

	public @Nullable String task() {
		return task;
	}

	/** Total experience needed for each level; index 0 is level 1. */
	public double @Nullable [] curve() {
		return curve;
	}

	public List<Requirement> requirements() {
		return requirements;
	}

	public String icon() {
		return icon;
	}

	public @Nullable String description() {
		return description;
	}

	public List<String> how() {
		return how;
	}

	public @Nullable String wiki() {
		return wiki;
	}

	public String unit() {
		return unit;
	}

	public String source() {
		return source;
	}

	public Scope scope() {
		return scope;
	}

	public Set<String> excludedModes() {
		return excludedModes;
	}

	public List<String> menuNames() {
		return menuNames;
	}

	public List<String> aliases() {
		return aliases;
	}

	public @Nullable String event() {
		return event;
	}

	public @Nullable String note() {
		return note;
	}

	public List<String> items() {
		return items;
	}

	public List<String> steps() {
		return steps;
	}

	public boolean verified() {
		return verified;
	}

	/** Optional objectives count for completionists only, never for ordinary completion. */
	public boolean optional() {
		return optional;
	}

	/** Prefix of the objectives whose finished tiers add up to this one. */
	public @Nullable String sumOf() {
		return sumOf;
	}

	/** Completing any of these also completes this objective. */
	public List<String> impliedBy() {
		return impliedBy;
	}

	public @Nullable String rarity() {
		return rarity;
	}

	public @Nullable Slayer slayer() {
		return slayer;
	}

	public @Nullable Gear gear() {
		return gear;
	}

	public int totalXp() {
		return totalXp;
	}

	public double max() {
		return tiers.getLast().at();
	}

	/** Tiers are separate achievements that can be finished in any order, such as trophy rarities and crafted minions. */
	public boolean independentTiers() {
		return id.startsWith("minion.") || id.startsWith("fishing.trophy.") || id.startsWith("fishing.frog.");
	}

	/** The amount can legitimately go down: items can be sold and perks reset. */
	public boolean resettable() {
		return type == Type.ITEM && !id.startsWith("minion.") || type == Type.PET || type == Type.PERK;
	}

	/** Number of tiers reached at a value. */
	public int tiersAt(double value) {
		int lo = 0;
		int hi = tiers.size();
		while (lo < hi) {
			int mid = lo + hi >>> 1;
			if (tiers.get(mid).at() <= value) {
				lo = mid + 1;
			} else {
				hi = mid;
			}
		}
		return lo;
	}

	/** Official guide stage of a tier, or null when the guide does not mention it. */
	public @Nullable String stage(Tier tier) {
		double at = tier.at();
		return stages.get(at == Math.rint(at) ? Long.toString((long) at) : Double.toString(at));
	}

	public boolean single() {
		return tiers.size() == 1;
	}

	/** Short name of a tier such as "Tier IV", "Level 12" or its published label. */
	public String tierName(int index) {
		Tier t = tiers.get(index);
		if (t.label() != null) {
			return t.label();
		}
		return switch (type) {
			case LEVEL -> "Level " + (int) t.at();
			case UNLOCK, BOSS, QUEST, DONATION, DERIVED -> single() ? "Complete" : "Step " + (index + 1);
			default -> "Tier " + Roman.of(index + 1);
		};
	}

	@Override
	public String toString() {
		return id;
	}
}
