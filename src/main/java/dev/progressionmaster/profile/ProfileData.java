package dev.progressionmaster.profile;

import dev.progressionmaster.sync.SyncReport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Everything known about one SkyBlock profile. Owned by the client thread. */
public final class ProfileData {
	public static final int SCHEMA = 3;
	private static final int MAX_MILESTONES = 200;
	private static final int MAX_HISTORY = 400;

	/** XP of a task exactly as the in-game menu reported it. */
	public record TaskXp(int earned, int max, long at) {
	}

	/** Gain rate observed while playing, used for time estimates. */
	public record Rate(double perHour, double hours, long at) {
	}

	public int schemaVersion = SCHEMA;
	public String key = "";
	public String name = "";
	/** Permanent SkyBlock profile id, or null until the server or an import names it. */
	public @Nullable String profileId;
	/** The id was attached to data that existed under the same name before; see {@link ProfileManager}. */
	public boolean adopted;
	public GameMode mode = GameMode.CLASSIC;
	public boolean modeConfirmed;
	public boolean coop;
	public Map<String, Tracked> values = new HashMap<>();
	public Map<String, TaskXp> taskXp = new HashMap<>();
	/** Total SkyBlock XP reported by the game, or -1. */
	public int skyblockXp = -1;
	public long skyblockXpAt;
	/** Finished tier numbers beyond the unbroken run, for objectives whose tiers come in any order. */
	public Map<String, Set<Integer>> extraTiers = new HashMap<>();
	/** Balances such as powder and essence. Never mixed with lifetime totals. */
	public Map<String, Tracked> balances = new HashMap<>();
	/** Item ids seen per place. */
	public Map<String, Set<String>> storage = new LinkedHashMap<>();
	/** Items with their upgrades per place. */
	public Map<String, List<OwnedItem>> gear = new LinkedHashMap<>();
	/** When each place was last seen. */
	public Map<String, Long> placesAt = new HashMap<>();
	public @Nullable SyncReport sync;
	/** Spend only this share of purse and bank when no budget was entered; 0 means the player decides alone. */
	public double budgetShare;
	public Map<String, Integer> shards = new HashMap<>();
	/** When the shard counts were last seen. */
	public long shardsAt;
	public List<Goal> goals = new ArrayList<>();
	public Set<String> pinned = new LinkedHashSet<>();
	public Set<String> bookmarks = new LinkedHashSet<>();
	/** Recurring task id to the times it was completed in the current period. */
	public Map<String, List<Long>> recurring = new HashMap<>();
	public Map<String, Rate> rates = new HashMap<>();
	/** Coins per hour entered by the player for each money method. */
	public Map<String, Double> moneyRates = new HashMap<>();
	public double budget = -1;
	public @Nullable String dungeonClass;
	public List<Milestone> milestones = new ArrayList<>();
	public List<Snapshot> history = new ArrayList<>();

	public @Nullable Tracked value(String objective) {
		return values.get(objective);
	}

	/** Coins the player is willing to spend, or a negative number when that is not known. */
	public double spendable() {
		if (budget >= 0 || budgetShare <= 0) {
			return budget;
		}
		Tracked purse = balances.get("Purse");
		Tracked bank = balances.get("Bank");
		Tracked own = balances.get("Personal bank");
		if (purse == null && bank == null && own == null) {
			return -1;
		}
		return budgetShare * ((purse == null ? 0 : purse.value()) + (bank == null ? 0 : bank.value()) + (own == null ? 0 : own.value()));
	}

	public boolean owns(String item) {
		return storage.values().stream().anyMatch(s -> s.contains(item));
	}

	public void addMilestone(Milestone m) {
		milestones.addFirst(m);
		while (milestones.size() > MAX_MILESTONES) {
			milestones.removeLast();
		}
	}

	public void addSnapshot(Snapshot s) {
		if (!history.isEmpty() && history.getLast().day() == s.day()) {
			history.removeLast();
		}
		history.add(s);
		while (history.size() > MAX_HISTORY) {
			history.removeFirst();
		}
	}

	/**
	 * Applies the mode read from the tab list. Seeing no symbol is weak evidence, so it never replaces a mode that was
	 * confirmed before or chosen by the player.
	 */
	public boolean detectMode(GameMode seen) {
		if (seen == GameMode.CLASSIC && modeConfirmed) {
			return false;
		}
		boolean changed = mode != seen;
		mode = seen;
		modeConfirmed |= seen != GameMode.CLASSIC;
		return changed;
	}

	/** Copy for background work. Values are immutable, so copying the containers is enough. */
	public ProfileData copy() {
		ProfileData c = new ProfileData();
		c.key = key;
		c.name = name;
		c.profileId = profileId;
		c.mode = mode;
		c.coop = coop;
		c.values = new HashMap<>(values);
		c.taskXp = new HashMap<>(taskXp);
		c.skyblockXp = skyblockXp;
		c.skyblockXpAt = skyblockXpAt;
		c.balances = new HashMap<>(balances);
		c.storage = new LinkedHashMap<>(storage);
		c.shards = new HashMap<>(shards);
		c.goals = new ArrayList<>(goals.stream().map(Goal::copy).toList());
		c.rates = new HashMap<>(rates);
		extraTiers.forEach((k, v) -> c.extraTiers.put(k, Set.copyOf(v)));
		c.gear = new LinkedHashMap<>(gear);
		c.budgetShare = budgetShare;
		c.sync = sync;
		c.budget = budget;
		c.dungeonClass = dungeonClass;
		return c;
	}

	/** Gson leaves a field null when the file says so; restore usable defaults and drop broken entries. */
	public ProfileData repaired() {
		ProfileData d = new ProfileData();
		values = values == null ? d.values : values;
		values.values().removeIf(t -> t == null || t.origin() == null || !Double.isFinite(t.value()));
		taskXp = taskXp == null ? d.taskXp : taskXp;
		balances = balances == null ? d.balances : balances;
		storage = storage == null ? d.storage : storage;
		storage.values().removeIf(java.util.Objects::isNull);
		extraTiers = extraTiers == null ? d.extraTiers : extraTiers;
		extraTiers.values().removeIf(java.util.Objects::isNull);
		gear = gear == null ? d.gear : gear;
		placesAt = placesAt == null ? d.placesAt : placesAt;
		gear.values().removeIf(java.util.Objects::isNull);
		shards = shards == null ? d.shards : shards;
		goals = goals == null ? d.goals : goals;
		goals.removeIf(g -> g == null || g.id == null || g.kind == null);
		goals.forEach(g -> g.objectives = g.objectives == null ? new ArrayList<>() : g.objectives);
		pinned = pinned == null ? d.pinned : pinned;
		bookmarks = bookmarks == null ? d.bookmarks : bookmarks;
		recurring = recurring == null ? d.recurring : recurring;
		rates = rates == null ? d.rates : rates;
		moneyRates = moneyRates == null ? d.moneyRates : moneyRates;
		milestones = milestones == null ? d.milestones : milestones;
		history = history == null ? d.history : history;
		mode = mode == null ? GameMode.CLASSIC : mode;
		name = name == null ? "" : name;
		key = key == null ? "" : key;
		budgetShare = Double.isFinite(budgetShare) ? Math.clamp(budgetShare, 0, 1) : 0;
		sync = sync == null ? null : sync.repaired();
		return this;
	}
}
