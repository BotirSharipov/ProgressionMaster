package dev.progressionmaster.track;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.profile.Milestone;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Applies readings to a profile and decides when a new value may replace an old one. */
public final class Tracker {
	private static final long PAUSE = 5 * 60_000;

	private record Pace(double start, double last, long lastAt, long active) {
	}

	/** @param milestones tiers finished by this reading, for notifications */
	public record Change(boolean changed, List<Milestone> milestones, int xpGained) {
	}

	private final Dataset data;
	private final Map<String, Pace> paces = new HashMap<>();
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
		for (String d : r.donated) {
			// "fish#3": a rarity counts only when the lower ones are known, because each is earned separately.
			int hash = d.indexOf('#');
			Objective o = data.objective(d.substring(0, hash));
			int rarity = Integer.parseInt(d.substring(hash + 1));
			Tracked old = o == null ? null : p.value(o.id());
			if (o != null && rarity == (old == null ? 0 : (int) old.value()) + 1) {
				changed |= store(p, o, rarity, old == null, origin, now, reached);
			}
		}
		for (var e : r.tasks.entrySet()) {
			p.taskXp.put(e.getKey(), new ProfileData.TaskXp(e.getValue().earned(), e.getValue().max(), now));
			changed = true;
		}
		for (var e : r.balances.entrySet()) {
			Tracked old = p.balances.put(e.getKey(), new Tracked(e.getValue(), origin, now, false));
			changed |= old == null || old.value() != e.getValue();
			if (e.getKey().equals("Accessory Power")) {
				p.taskXp.put("accessory_bag", new ProfileData.TaskXp(e.getValue().intValue(), 0, now));
			}
		}
		if (!r.shards.isEmpty()) {
			changed |= !p.shards.entrySet().containsAll(r.shards.entrySet());
			p.shards.putAll(r.shards);
		}
		if (r.coop && !p.coop) {
			p.coop = true;
			changed = true;
		}
		if (r.skyblockXp >= 0 && r.skyblockXp != p.skyblockXp && !(origin == Origin.CHAT && r.skyblockXp < p.skyblockXp)) {
			p.skyblockXp = r.skyblockXp;
			changed = true;
		}
		if (r.skyblockXp >= 0) {
			p.skyblockXpAt = now;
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

	private boolean store(ProfileData p, Objective o, double value, boolean minimum, Origin origin, long now, List<Milestone> reached) {
		if (!Double.isFinite(value) || value < 0) {
			return false;
		}
		Tracked old = p.value(o.id());
		if (old != null && value < old.value()) {
			boolean mayFall = o.type() == Objective.Type.ITEM || o.type() == Objective.Type.PET;
			boolean weak = old.origin() == Origin.MANUAL || old.origin() == Origin.IMPORT || old.origin() == Origin.ITEMS || old.origin() == Origin.DERIVED;
			// Progress in SkyBlock does not shrink, so a lower number for a value the game showed before is a misreading.
			if (minimum || !mayFall && !weak) {
				return false;
			}
		}
		if (old != null && minimum && value == old.value()) {
			p.values.put(o.id(), new Tracked(old.value(), old.origin(), now, old.minimum()));
			return false;
		}
		p.values.put(o.id(), new Tracked(value, origin, now, minimum));
		if (old == null) {
			paces.remove(o.id());
			return true;
		}
		if (value > old.value()) {
			pace(p, o, old.value(), value, now);
			// Correcting a manual entry or a lower bound is not an achievement.
			if (origin != Origin.MANUAL && !old.minimum() && old.origin() != Origin.MANUAL) {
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
		return value != old.value() || old.minimum() != minimum;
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
		p.values.put(o.id(), new Tracked(Math.clamp(value, 0, Math.max(o.max(), value)), Origin.MANUAL, now, false));
	}

	/** Items seen in the inventory or storage prove ownership of accessories, but never their absence. */
	public boolean items(ProfileData p, String place, Set<String> ids, long now) {
		Set<String> old = p.storage.get(place);
		boolean changed = !ids.equals(old);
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
