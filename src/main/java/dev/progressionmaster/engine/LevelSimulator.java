package dev.progressionmaster.engine;

import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Plays a plan through on paper: takes the best open tier, pretends it is finished, and looks at what that opens. All
 * changes live in maps of this object, so the profile and the evaluated progress stay as they are.
 */
final class LevelSimulator {
	/** Upper bound of finished tiers, so a goal far away cannot take long. */
	private static final int MAX_TIERS = 6000;

	/**
	 * @param covered    XP the steps give after task caps
	 * @param overBudget XP left out because it costs more than the budget
	 */
	record Result(List<Roadmap.Step> steps, int covered, Estimate cost, int overBudget) {
	}

	private record Candidate(Objective objective, int tier, double score, Estimate cost, int xp) {
	}

	private final Progress progress;
	private final ProfileData profile;
	private final Costs costs;
	private final Recommender recommender;
	private final Weights weights;
	private final Map<String, Integer> reached = new HashMap<>();
	private final Map<String, Integer> taskLeft = new HashMap<>();
	private final Map<String, List<Objective>> dependents = new HashMap<>();
	private final Set<String> queued = new HashSet<>();
	private final PriorityQueue<Candidate> open = new PriorityQueue<>(Comparator.comparingDouble(Candidate::score).reversed().thenComparing(c -> c.objective.id()));
	private final List<Objective> byLevel = new ArrayList<>();
	private int xp;

	LevelSimulator(Progress progress, ProfileData profile, Costs costs, Recommender recommender, Weights weights) {
		this.progress = progress;
		this.profile = profile;
		this.costs = costs;
		this.recommender = recommender;
		this.weights = weights;
		xp = progress.xp();
		progress.tasks().forEach((id, t) -> taskLeft.put(id, t.left()));
		for (Objective o : progress.data().objectives().values()) {
			// Tiers without XP still matter when something waits for them, so every objective is indexed.
			o.requirements().forEach(r -> index(r, o));
			for (Tier t : o.tiers()) {
				if (t.req() != null) {
					t.req().forEach(r -> index(r, o));
				}
			}
		}
	}

	private void index(Requirement r, Objective o) {
		if (r.obj() != null) {
			List<Objective> l = dependents.computeIfAbsent(r.obj(), k -> new ArrayList<>());
			if (l.isEmpty() || l.getLast() != o) {
				l.add(o);
			}
		} else if (r.any() != null) {
			r.any().forEach(x -> index(x, o));
		} else if (r.level() != null && (byLevel.isEmpty() || byLevel.getLast() != o)) {
			byLevel.add(o);
		}
	}

	private int reached(Objective o) {
		return reached.computeIfAbsent(o.id(), k -> progress.of(o).reached());
	}

	private boolean met(Requirement r) {
		if (r.obj() != null) {
			Objective o = progress.data().objective(r.obj());
			if (o == null) {
				return false;
			}
			int n = reached(o);
			Status s = progress.of(o);
			double at = Math.max(s.value(), n == 0 ? 0 : o.tiers().get(n - 1).at());
			return at >= r.at();
		}
		if (r.level() != null) {
			return xp / 100 >= r.level();
		}
		if (r.any() != null) {
			return r.any().stream().anyMatch(this::met);
		}
		if (r.mode() != null) {
			return profile.mode.id().equals(r.mode());
		}
		// A requirement in words cannot be checked. It is shown with the step instead of hiding the step.
		return true;
	}

	private void offer(Objective o) {
		if (queued.contains(o.id()) || o.optional() || o.sumOf() != null || o.type() == Objective.Type.DERIVED || o.task() == null) {
			return;
		}
		Status s = progress.of(o);
		if (s.state() == State.NOT_APPLICABLE || s.state() == State.EVENT_UNAVAILABLE || !s.known() && s.state() != State.LOCKED) {
			return;
		}
		int n = reached(o);
		while (n < o.tiers().size() && s.extra().contains(n + 1)) {
			n++;
		}
		reached.put(o.id(), n);
		if (n >= o.tiers().size() || taskLeft.getOrDefault(o.task(), 0) <= 0) {
			return;
		}
		Tier t = o.tiers().get(n);
		if (s.value() <= 0 && n == 0 && !o.requirements().stream().allMatch(this::met) || t.req() != null && !t.req().stream().allMatch(this::met)) {
			return;
		}
		Tracked value = n == s.reached() && s.tracked() != null ? s.tracked() : new Tracked(n == 0 ? 0 : o.tiers().get(n - 1).at(), Origin.DERIVED, 0, false);
		Recommendation r = recommender.score(new Status(o, State.IN_PROGRESS, value, n, List.of(), List.of()), Focus.BALANCED, weights);
		queued.add(o.id());
		open.add(new Candidate(o, n, t.xp() == 0 ? r.score() * 0.3 : r.score(), r.estimate(), t.xp()));
	}

	Result run(int target) {
		double budget = profile.spendable();
		int start = xp;
		Map<String, Roadmap.Step> steps = new LinkedHashMap<>();
		Estimate total = null;
		int over = 0;
		progress.data().objectives().values().forEach(this::offer);
		for (int i = 0; i < MAX_TIERS && xp < target && !open.isEmpty(); i++) {
			Candidate c = open.poll();
			Objective o = c.objective;
			queued.remove(o.id());
			int gain = Math.min(c.xp, taskLeft.getOrDefault(o.task(), 0));
			if (gain <= 0 && c.xp > 0) {
				continue;
			}
			if (budget >= 0 && c.cost.coins() > budget) {
				over += gain;
				continue;
			}
			if (budget >= 0) {
				budget -= c.cost.coins();
			}
			int level = xp / 100;
			xp += gain;
			taskLeft.merge(o.task(), -gain, Integer::sum);
			reached.put(o.id(), c.tier + 1);
			total = total == null ? c.cost : total.plus(c.cost);
			// Later tiers of the same objective extend its step; the first position is kept.
			steps.put(o.id(), new Roadmap.Step(o, o.tiers().get(c.tier).at(), null, 0, progress.of(o).state()));
			offer(o);
			dependents.getOrDefault(o.id(), List.of()).forEach(this::offer);
			if (xp / 100 > level) {
				byLevel.forEach(this::offer);
			}
		}
		return new Result(List.copyOf(prune(steps)), xp - start, total == null ? Estimate.UNKNOWN : total, over);
	}

	/** Steps without XP that nothing in the plan needed are noise. */
	private List<Roadmap.Step> prune(Map<String, Roadmap.Step> steps) {
		List<Roadmap.Step> out = new ArrayList<>();
		for (Roadmap.Step s : steps.values()) {
			Objective o = s.objective();
			int from = progress.of(o).reached();
			int to = o.tiersAt(s.target());
			boolean gives = false;
			for (int i = from; i < to; i++) {
				gives |= o.tiers().get(i).xp() > 0;
			}
			if (gives || dependents.getOrDefault(o.id(), List.of()).stream().anyMatch(d -> steps.containsKey(d.id()))) {
				out.add(s);
			}
		}
		return out;
	}
}
