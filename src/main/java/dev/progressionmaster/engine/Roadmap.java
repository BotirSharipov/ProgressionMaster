package dev.progressionmaster.engine;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Orders everything that has to happen before a target, prerequisites first. */
public final class Roadmap {
	/**
	 * @param objective what to work on; null for a step the mod can only describe
	 * @param target    value to reach
	 * @param depth     distance from the final target, 0 being the target itself
	 */
	public record Step(@Nullable Objective objective, double target, @Nullable String text, int depth, State state) {
		public boolean done() {
			return state == State.COMPLETED;
		}

		public boolean blocked() {
			return state == State.LOCKED || state == State.EVENT_UNAVAILABLE;
		}

		public String label(Dataset data) {
			return objective == null ? text == null ? "" : text : describe(data, Requirement.objective(objective.id(), target));
		}
	}

	private final Progress progress;
	private final Map<String, Step> steps = new LinkedHashMap<>();
	private final Set<String> open = new HashSet<>();

	private Roadmap(Progress progress) {
		this.progress = progress;
	}

	/** Steps that remain, in the order they can be done, ending with the target. Finished prerequisites are left out. */
	public static List<Step> to(Progress p, String objective, double target) {
		Roadmap r = new Roadmap(p);
		Objective o = p.data().objective(objective);
		if (o != null) {
			r.visit(o, target, 0);
		}
		return new ArrayList<>(r.steps.values());
	}

	private void visit(Objective o, double target, int depth) {
		Status s = progress.of(o);
		boolean reached = s.known() && s.value() >= target;
		if (reached && depth > 0) {
			return;
		}
		if (!open.add(o.id())) {
			return;
		}
		if (!reached) {
			if (!s.known() || s.value() <= 0) {
				o.requirements().forEach(r -> visit(r, depth + 1));
			}
			for (int i = s.reached(); i < o.tiersAt(target); i++) {
				List<Requirement> req = o.tiers().get(i).req();
				if (req != null) {
					req.forEach(r -> visit(r, depth + 1));
				}
			}
		}
		open.remove(o.id());
		Step old = steps.get(o.id());
		State state = reached ? State.COMPLETED : s.state();
		if (old == null || old.target < target) {
			// Keep the earlier position: other steps may already depend on it.
			steps.put(o.id(), new Step(o, target, null, depth, state));
		}
	}

	private void visit(Requirement r, int depth) {
		if (r.obj() != null) {
			Objective o = progress.data().objective(r.obj());
			if (o != null) {
				visit(o, r.at(), depth);
			}
		} else if (r.any() != null) {
			Requirement easiest = closest(r.any());
			if (easiest != null) {
				visit(easiest, depth);
			}
		} else if (r.level() != null) {
			if (!progress.xpReported() || progress.level() < r.level()) {
				String t = "Reach SkyBlock Level " + r.level();
				steps.putIfAbsent(t, new Step(null, r.level(), t, depth, progress.xpReported() ? State.IN_PROGRESS : State.UNKNOWN));
			}
		} else if (r.text() != null) {
			steps.putIfAbsent(r.text(), new Step(null, 0, r.text(), depth, State.UNKNOWN));
		}
	}

	/** The alternative with the least work left; null when one is already satisfied. */
	private @Nullable Requirement closest(List<Requirement> options) {
		Requirement best = null;
		double least = Double.MAX_VALUE;
		for (Requirement o : options) {
			double left = 1.5;
			if (o.obj() != null) {
				Status s = progress.of(o.obj());
				if (s == null || s.state() == State.NOT_APPLICABLE) {
					continue;
				}
				if (s.known() && s.value() >= o.at()) {
					return null;
				}
				left = s.known() ? 1 - s.value() / o.at() : 1;
			} else if (o.mode() != null) {
				continue;
			}
			if (left < least) {
				least = left;
				best = o;
			}
		}
		return best;
	}

	/** Readable text for a requirement, such as "Mining 12" or "Wheat VII or Garden 5". */
	public static String describe(Dataset data, Requirement r) {
		if (r.obj() != null) {
			Objective o = data.objective(r.obj());
			if (o == null) {
				return r.obj();
			}
			int n = o.tiersAt(r.at());
			return switch (o.type()) {
				case LEVEL -> o.name() + " " + (int) r.at();
				case UNLOCK, BOSS, QUEST, DONATION, DERIVED -> o.name();
				case COUNTER -> n > 0 && o.tiers().get(n - 1).at() == r.at() && o.id().startsWith("collection.")
						? o.name() + " " + dev.progressionmaster.util.Roman.of(n) + " (" + dev.progressionmaster.util.Fmt.whole(r.at()) + ")"
						: (dev.progressionmaster.util.Fmt.whole(r.at()) + " " + o.name()).strip();
				default -> n > 0 ? o.name() + ": " + o.tierName(n - 1) : o.name();
			};
		}
		if (r.any() != null) {
			return String.join(" or ", r.any().stream().map(x -> describe(data, x)).toList());
		}
		if (r.level() != null) {
			return "SkyBlock Level " + r.level();
		}
		if (r.mode() != null) {
			return Character.toUpperCase(r.mode().charAt(0)) + r.mode().substring(1) + " profile";
		}
		return r.text() == null ? "" : r.text();
	}
}
