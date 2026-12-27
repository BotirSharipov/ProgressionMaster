package dev.progressionmaster.track;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.profile.Milestone;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import dev.progressionmaster.profile.OwnedItem;
import dev.progressionmaster.sync.SyncReport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Applies readings to a profile and decides when a new value may replace an old one. */
public final class Tracker {
	private static final long PAUSE = 5 * 60_000;
	private static final long CONFIRM_AFTER = 60_000;

	private record Pace(double start, double last, long lastAt, long active) {
	}

	private record Correction(double value, long at) {
	}

	/** @param milestones tiers finished by this reading, for notifications */
	public record Change(boolean changed, List<Milestone> milestones, int xpGained) {
	}

	private final Dataset data;
	private final Map<String, Pace> paces = new HashMap<>();
	private final Map<String, Correction> corrections = new HashMap<>();
	private final List<SyncReport.Conflict> conflicts = new ArrayList<>();
	private int sessionXp;

	public Tracker(Dataset data) {
		this.data = data;
	}

	/** SkyBlock XP earned since the game started or the profile changed. */
	public int sessionXp() {
		return sessionXp;
	}

	public void resetSession() {
		sessionXp = 0;
		paces.clear();
		corrections.clear();
		conflicts.clear();
	}

	public Change apply(ProfileData p, Reading r, Origin origin, long now) {
		boolean changed = false;
		List<Milestone> reached = new ArrayList<>();
		for (Reading.Value v : r.values) {
			Objective o = data.objective(v.objective());
			if (o != null) {
				changed |= store(p, o, v.value(), v.minimum(), origin, now, reached);
			}
		}
		for (var e : r.tiers.entrySet()) {
			Objective o = data.objective(e.getKey());
			if (o != null) {
				changed |= tiers(p, o, e.getValue(), origin, now, reached);
			}
		}
		for (var e : r.tasks.entrySet()) {
			ProfileData.TaskXp old = p.taskXp.get(e.getKey());
			// An import may lag behind the menu; XP of a task never falls, except for accessories that were taken out.
			if (old == null || origin != Origin.API || now >= old.at() && (e.getValue().earned() >= old.earned() || e.getKey().equals("accessory_bag"))) {
				int max = e.getValue().max() > 0 || old == null ? e.getValue().max() : old.max();
				p.taskXp.put(e.getKey(), new ProfileData.TaskXp(e.getValue().earned(), max, now));
				changed = true;
			}
		}
		for (var e : r.balances.entrySet()) {
			Tracked old = p.balances.get(e.getKey());
			// Balances go up and down, so the most recent observation is the right one.
			if (old != null && old.at() > now) {
				continue;
			}
			p.balances.put(e.getKey(), new Tracked(e.getValue(), origin, now, false));
			changed |= old == null || old.value() != e.getValue();
			if (e.getKey().equals("Accessory Power")) {
				p.taskXp.put("accessory_bag", new ProfileData.TaskXp(e.getValue().intValue(), 0, now));
			}
		}
		if (!r.shards.isEmpty() && now >= p.shardsAt) {
			p.shardsAt = now;
			changed |= !p.shards.entrySet().containsAll(r.shards.entrySet());
			p.shards.putAll(r.shards);
		}
		if (r.coop && !p.coop) {
			p.coop = true;
			changed = true;
		}
		if (r.skyblockXp >= 0 && r.skyblockXp != p.skyblockXp && !(r.skyblockXp < p.skyblockXp && (origin == Origin.CHAT || origin == Origin.API && p.skyblockXpAt >= now))) {
			p.skyblockXp = r.skyblockXp;
			changed = true;
		}
		if (r.skyblockXp >= 0) {
			p.skyblockXpAt = Math.max(p.skyblockXpAt, now);
		}
		if (r.gainedXp > 0 && p.skyblockXp >= 0 && r.levelXp >= 0) {
			int before = p.skyblockXp;
			int level = before / 100;
			int next = level * 100 + r.levelXp;
			// The bar only shows progress inside the level, so a smaller number means a level was gained.
			if (next < before) {
				next += 100;
			}
			// The same bar text is sent for several ticks and must count once.
			if (next > before && next - before <= Math.max(100, r.gainedXp)) {
				p.skyblockXp = next;
				p.skyblockXpAt = now;
				sessionXp += next - before;
				return new Change(true, reached, next - before);
			}
		}
		return new Change(changed, reached, 0);
	}

	/** Tiers finished in any order: the unbroken run is the value, the rest is kept beside it. Negative numbers add one tier. */
	private boolean tiers(ProfileData p, Objective o, Set<Integer> seen, Origin origin, long now, List<Milestone> reached) {
		Tracked old = p.value(o.id());
		Set<Integer> had = new java.util.TreeSet<>(p.extraTiers.getOrDefault(o.id(), Set.of()));
		int run = old == null ? 0 : o.tiersAt(old.value());
		for (int i = 1; i <= run; i++) {
			had.add(i);
		}
		boolean single = seen.stream().anyMatch(i -> i < 0);
		Set<Integer> all = new java.util.TreeSet<>();
		seen.forEach(i -> all.add(Math.abs(i)));
		// Crafted tiers and caught rarities are permanent. Only a manual entry can have been too high.
		if (old == null || old.origin() != Origin.MANUAL || single || origin == Origin.API) {
			all.addAll(had);
		}
		int now1 = 0;
		while (all.contains(now1 + 1)) {
			now1++;
		}
		Set<Integer> extra = new java.util.TreeSet<>(all);
		int upTo = now1;
		extra.removeIf(i -> i <= upTo || i > o.tiers().size());
		boolean changed = !extra.equals(p.extraTiers.getOrDefault(o.id(), Set.of()));
		if (extra.isEmpty()) {
			p.extraTiers.remove(o.id());
		} else {
			p.extraTiers.put(o.id(), extra);
		}
		if (single && now1 == 0 && old == null) {
			// One rare catch does not say that the common one is missing, so the value stays unknown.
			return changed;
		}
		// One catch says nothing about the other rarities, so the run is only a lower bound then.
		return store(p, o, now1, single && (old == null || old.minimum()), origin, now, reached) | changed;
	}

	/** Whether the value came from the game itself rather than from the player or a deduction. */
	private static boolean firm(Origin o) {
		return o == Origin.MENU || o == Origin.CHAT || o == Origin.DISPLAY || o == Origin.API;
	}

	/**
	 * Decides between a stored and a new value.
	 * <ul>
	 * <li>Resettable things (items, pets, perks): the later observation wins.
	 * <li>Permanent progress: higher wins. A lower value from the game replaces only entries that were guesses, or a firm
	 * one after the menu has shown it twice.
	 * <li>An import never replaces a manual entry with something lower, and never counts as new progress.
	 * </ul>
	 */
	private boolean store(ProfileData p, Objective o, double value, boolean minimum, Origin origin, long now, List<Milestone> reached) {
		if (!Double.isFinite(value) || value < 0) {
			return false;
		}
		Tracked old = p.value(o.id());
		if (old != null && value == old.value()) {
			boolean better = old.minimum() && !minimum || !firm(old.origin()) && firm(origin) && !minimum;
			p.values.put(o.id(), new Tracked(value, better ? origin : old.origin(), Math.max(old.at(), now), old.minimum() && minimum));
			corrections.remove(o.id());
			return old.minimum() && !minimum;
		}
		if (old != null && value < old.value()) {
			if (minimum) {
				return false;
			}
			if (origin == Origin.API) {
				boolean replace = o.resettable() ? now > old.at() && old.origin() != Origin.MANUAL : !firm(old.origin()) && old.origin() != Origin.MANUAL;
				if (!replace) {
					if (now > old.at() || old.origin() == Origin.MANUAL) {
						conflicts.add(new SyncReport.Conflict(o.id(), old.value(), old.origin().label(), value, now));
					}
					return false;
				}
			} else if (o.resettable()) {
				if (now < old.at()) {
					return false;
				}
			} else if (firm(old.origin()) && !confirmed(o.id(), value, origin, now)) {
				return false;
			}
		}
		if (old != null && value > old.value() && o.resettable() && now < old.at() && origin != Origin.MANUAL) {
			// The item may have been sold since that older observation.
			return false;
		}
		corrections.remove(o.id());
		p.values.put(o.id(), new Tracked(value, origin, now, minimum));
		if (old == null || origin == Origin.API) {
			paces.remove(o.id());
			return true;
		}
		if (value > old.value()) {
			pace(p, o, old.value(), value, now);
			// Correcting a manual entry, an import or a lower bound is not an achievement.
			if (origin != Origin.MANUAL && !old.minimum() && old.origin() != Origin.MANUAL && !(old.origin() == Origin.API && origin == Origin.MENU)) {
				int from = o.tiersAt(old.value());
				int to = o.tiersAt(value);
				if (to > from && !o.optional()) {
					int xp = 0;
					for (Tier t : o.tiers().subList(from, to)) {
						xp += t.xp();
					}
					reached.add(new Milestone(now, o.id(), o.single() ? o.name() : o.name() + ": " + o.tierName(to - 1), xp));
				}
			}
		}
		return true;
	}

	/** A lower value counts as a real correction once a menu has shown it again at least a minute later. */
	private boolean confirmed(String id, double value, Origin origin, long now) {
		if (origin != Origin.MENU) {
			return false;
		}
		Correction c = corrections.get(id);
		if (c != null && value >= c.value() && now - c.at() >= CONFIRM_AFTER) {
			return true;
		}
		if (c == null || value < c.value()) {
			corrections.put(id, new Correction(value, now));
		}
		return false;
	}

	/** Takes over the imported side of a disagreement because the player asked for it. */
	public void accept(ProfileData p, SyncReport.Conflict c) {
		Objective o = data.objective(c.objective());
		if (o != null) {
			p.values.put(o.id(), new Tracked(c.other(), Origin.API, c.at(), false));
			p.extraTiers.remove(o.id());
			corrections.remove(o.id());
		}
	}

	/** Disagreements found since the last call. */
	public List<SyncReport.Conflict> takeConflicts() {
		List<SyncReport.Conflict> out = List.copyOf(conflicts);
		conflicts.clear();
		return out;
	}

	/** Stores imported items. A place seen in game after the import was made keeps its newer contents. */
	public void gear(ProfileData p, Map<String, List<OwnedItem>> gear, long now) {
		gear.forEach((place, items) -> {
			if (p.placesAt.getOrDefault(place, 0L) > now) {
				return;
			}
			p.placesAt.put(place, now);
			p.gear.put(place, List.copyOf(items));
			Set<String> ids = new HashSet<>();
			items.forEach(i -> ids.add(i.id()));
			p.storage.put(place, ids);
		});
	}

	/** Measures gain per hour of active play. Gaps longer than five minutes count as a break. */
	private void pace(ProfileData p, Objective o, double before, double now, long at) {
		Pace c = paces.get(o.id());
		if (c == null || at - c.lastAt > PAUSE) {
			c = new Pace(c == null ? before : c.start, before, at, c == null ? 0 : c.active);
			// Without an earlier point nearby there is no duration to divide by.
			paces.put(o.id(), new Pace(c.active == 0 ? now : c.start + (now - before), now, at, c.active));
			return;
		}
		Pace n = new Pace(c.start, now, at, c.active + at - c.lastAt);
		paces.put(o.id(), n);
		double hours = n.active / 3_600_000.0;
		if (hours >= 0.05) {
			p.rates.put(o.id(), new ProfileData.Rate((now - n.start) / hours, hours, at));
		}
	}

	/** Manual entry always wins until the game shows something newer. */
	public void setManually(ProfileData p, Objective o, double value, long now) {
		p.values.put(o.id(), new Tracked(Math.max(0, value), Origin.MANUAL, now, false));
		p.extraTiers.remove(o.id());
		corrections.remove(o.id());
	}

	/** Stores the items of a place together with their upgrades. */
	public boolean seen(ProfileData p, String place, List<OwnedItem> items, long now) {
		Set<String> ids = new HashSet<>();
		items.forEach(i -> ids.add(i.id()));
		boolean changed = items(p, place, ids, now) | !items.equals(p.gear.get(place));
		p.gear.put(place, List.copyOf(items));
		return changed;
	}

	/** Items seen in the inventory or storage prove ownership of accessories, but never their absence. */
	public boolean items(ProfileData p, String place, Set<String> ids, long now) {
		Set<String> old = p.storage.get(place);
		boolean changed = !ids.equals(old);
		p.placesAt.put(place, now);
		if (changed) {
			p.storage.put(place, new HashSet<>(ids));
		}
		for (String id : ids) {
			for (Objective o : data.ofItem(id)) {
				if (o.id().startsWith("accessory.")) {
					double tier = o.items().indexOf(id) + 1.0;
					Tracked t = p.value(o.id());
					if (t == null || t.value() < tier) {
						p.values.put(o.id(), new Tracked(tier, Origin.ITEMS, now, true));
						changed = true;
					}
				}
			}
		}
		return changed;
	}
}
