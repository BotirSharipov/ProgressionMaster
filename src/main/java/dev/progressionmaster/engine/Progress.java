package dev.progressionmaster.engine;

import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.XpTask;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable result of evaluating a whole profile. */
public final class Progress {
	/**
	 * Counts over the ordinary objectives of a category.
	 *
	 * @param tiers     tiers that exist
	 * @param tiersDone tiers known to be finished
	 * @param unknown   objectives without any information
	 */
	public record Totals(int objectives, int completed, int unknown, int tiers, int tiersDone, int xp, int xpEarned) {
		public double fraction() {
			return tiers == 0 ? 0 : (double) tiersDone / tiers;
		}
	}

	/**
	 * XP of one task.
	 *
	 * @param fromGame the numbers come from the in-game task menu instead of being added up
	 * @param complete every objective of the task is known, so {@code earned} is not just a lower bound
	 */
	public record TaskTotal(XpTask task, int earned, int max, boolean fromGame, boolean complete) {
		public int left() {
			return Math.max(0, max - earned);
		}
	}

	private final Dataset data;
	private final Map<String, Status> statuses;
	private final Map<Category, Totals> totals = new EnumMap<>(Category.class);
	private final Map<String, TaskTotal> tasks = new LinkedHashMap<>();
	private final Map<String, EventClock.Window> events;
	private final int identified;
	private final int cap;
	private final int reported;

	Progress(Dataset data, Map<String, Status> statuses, Map<String, TaskTotal> tasks, Map<String, EventClock.Window> events, int reported) {
		this.data = data;
		this.statuses = statuses;
		this.events = events;
		this.tasks.putAll(tasks);
		this.reported = reported;
		for (Category c : Category.values()) {
			totals.put(c, count(data.in(c)));
		}
		identified = tasks.values().stream().mapToInt(TaskTotal::earned).sum();
		cap = tasks.values().stream().mapToInt(TaskTotal::max).sum();
	}

	private Totals count(Collection<Objective> list) {
		int n = 0;
		int done = 0;
		int unknown = 0;
		int tiers = 0;
		int tiersDone = 0;
		int xp = 0;
		int earned = 0;
		for (Objective o : list) {
			Status s = statuses.get(o.id());
			if (o.optional() || s.state() == State.NOT_APPLICABLE) {
				continue;
			}
			n++;
			tiers += o.tiers().size();
			xp += o.totalXp();
			tiersDone += s.finished();
			earned += s.xpEarned();
			if (s.state() == State.COMPLETED) {
				done++;
			} else if (!s.known()) {
				unknown++;
			}
		}
		return new Totals(n, done, unknown, tiers, tiersDone, xp, earned);
	}

	public Dataset data() {
		return data;
	}

	public Status of(String id) {
		return statuses.get(id);
	}

	public Status of(Objective o) {
		return statuses.get(o.id());
	}

	public Collection<Status> all() {
		return statuses.values();
	}

	public Totals totals(Category c) {
		return totals.get(c);
	}

	public Totals overall() {
		return count(data.objectives().values());
	}

	public Map<String, TaskTotal> tasks() {
		return tasks;
	}

	public Map<String, EventClock.Window> events() {
		return events;
	}

	/** Total XP: the game's own number when it was seen, otherwise the sum the mod can account for. */
	public int xp() {
		return reported >= 0 ? Math.max(reported, 0) : identified;
	}

	public boolean xpReported() {
		return reported >= 0;
	}

	/** XP the mod can attribute to specific objectives. */
	public int identifiedXp() {
		return identified;
	}

	public int xpCap() {
		return cap;
	}

	public int level() {
		return xp() / 100;
	}
}
