package dev.progressionmaster.engine;

import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.ProfileData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Breaks goals into ordered steps. */
public final class GoalPlanner {
	/**
	 * @param steps    remaining and finished steps in a workable order
	 * @param next     first step that can be done now
	 * @param cost     price of the remaining steps that have one
	 * @param hours    time for the steps with a recorded pace; null when there are none
	 * @param untimed  remaining steps without a time estimate
	 * @param shortage XP that no known objective covers, for level goals
	 */
	public record Plan(Goal goal, List<Roadmap.Step> steps, double fraction, Roadmap.@Nullable Step next, Estimate cost, @Nullable Double hours,
			int untimed, int shortage) {
		public long left() {
			return steps.stream().filter(s -> !s.done()).count();
		}

		public long blocked() {
			return steps.stream().filter(Roadmap.Step::blocked).count();
		}

		public boolean complete() {
			return fraction >= 1;
		}
	}

	private GoalPlanner() {
	}

	static List<Roadmap.Step> steps(Progress p, Goal g) {
		Map<String, Roadmap.Step> out = new LinkedHashMap<>();
		switch (g.kind) {
			case OBJECTIVE -> add(out, p, g.objective, g.target);
			case LIST -> g.objectives.forEach(id -> add(out, p, id, Double.MAX_VALUE));
			case CATEGORY -> {
				if (g.category != null) {
					for (Objective o : p.data().in(Category.of(g.category))) {
						if (!o.optional() && (g.section == null || g.section.equals(o.sub())) && p.of(o).state() != State.NOT_APPLICABLE) {
							// Prerequisites from other categories would drown a whole-category goal, so only list its own objectives.
							out.put(o.id(), new Roadmap.Step(o, o.max(), null, 0, p.of(o).state()));
						}
					}
				}
			}
			case LEVEL -> {
			}
		}
		return new ArrayList<>(out.values());
	}

	private static void add(Map<String, Roadmap.Step> out, Progress p, @Nullable String id, double target) {
		Objective o = id == null ? null : p.data().objective(id);
		if (o == null) {
			return;
		}
		for (Roadmap.Step s : Roadmap.to(p, id, Math.min(target, o.max()))) {
			String key = s.objective() == null ? s.text() : s.objective().id();
			Roadmap.Step old = out.get(key);
			if (old == null || old.target() < s.target()) {
				out.put(key, s);
			}
		}
	}

	public static Plan plan(Goal g, Progress p, ProfileData profile, Costs costs, Recommender recommender, Weights weights) {
		if (g.kind == Goal.Kind.LEVEL) {
			return level(g, p, profile, recommender, weights);
		}
		List<Roadmap.Step> steps = steps(p, g);
		double done = 0;
		Estimate cost = null;
		Double hours = null;
		int untimed = 0;
		Roadmap.Step next = null;
		for (Roadmap.Step s : steps) {
			if (s.done()) {
				done++;
				continue;
			}
			if (s.objective() == null) {
				untimed++;
				continue;
			}
			Status st = p.of(s.objective());
			double from = st.value();
			done += st.known() && s.target() > 0 ? Math.clamp(from / s.target(), 0, 1) : 0;
			Estimate e = costs.between(s.objective(), st.reached(), s.target());
			cost = cost == null ? e : cost.plus(e);
			ProfileData.Rate r = profile.rates.get(s.objective().id());
			if (r != null && r.perHour() > 0 && r.hours() >= 0.05) {
				hours = (hours == null ? 0 : hours) + (s.target() - from) / r.perHour();
			} else {
				untimed++;
			}
			if (next == null && st.state().open()) {
				next = s;
			}
		}
		return new Plan(g, steps, steps.isEmpty() ? 0 : done / steps.size(), next, cost == null ? Estimate.UNKNOWN : cost, hours, untimed, 0);
	}

	/** Picks the best ranked XP objectives until the level is covered. */
	private static Plan level(Goal g, Progress p, ProfileData profile, Recommender recommender, Weights weights) {
		int need = (int) g.target * 100 - p.xp();
		double fraction = g.target <= 0 ? 1 : Math.clamp(p.xp() / (g.target * 100), 0, 1);
		List<Roadmap.Step> steps = new ArrayList<>();
		Estimate cost = null;
		int left = need;
		for (Recommendation r : left <= 0 ? List.<Recommendation>of() : recommender.rank(Focus.BALANCED, weights, 400)) {
			if (left <= 0) {
				break;
			}
			if (r.xp() > 0) {
				steps.add(new Roadmap.Step(r.status().objective(), r.target(), null, 0, r.status().state()));
				cost = cost == null ? r.estimate() : cost.plus(r.estimate());
				left -= r.xp();
			}
		}
		return new Plan(g, steps, fraction, steps.isEmpty() ? null : steps.getFirst(), cost == null ? Estimate.UNKNOWN : cost, null, steps.size(), Math.max(0, left));
	}
}
