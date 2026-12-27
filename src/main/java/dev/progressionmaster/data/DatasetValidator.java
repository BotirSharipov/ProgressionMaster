package dev.progressionmaster.data;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Structural checks run on every dataset before it is used. */
public final class DatasetValidator {
	private static final Set<String> MODES = Set.of("classic", "ironman", "stranded", "bingo");

	private DatasetValidator() {
	}

	public static List<String> validate(Dataset d) {
		List<String> problems = new ArrayList<>();
		if (d.objectives().size() != d.manifest().objectives()) {
			problems.add("The manifest announces " + d.manifest().objectives() + " objectives, found " + d.objectives().size());
		}
		Set<String> events = new HashSet<>();
		d.events().forEach(e -> events.add(e.id()));
		for (Objective o : d.objectives().values()) {
			double last = Double.NEGATIVE_INFINITY;
			for (Tier t : o.tiers()) {
				if (!(t.at() > last) || t.xp() < 0) {
					problems.add(o.id() + " has unordered tiers or negative XP");
				}
				last = t.at();
			}
			if (o.task() != null && !d.tasks().containsKey(o.task())) {
				problems.add(o.id() + " uses unknown task " + o.task());
			}
			if (o.event() != null && !events.contains(o.event())) {
				problems.add(o.id() + " uses unknown event " + o.event());
			}
			if (!MODES.containsAll(o.excludedModes())) {
				problems.add(o.id() + " excludes an unknown mode");
			}
			if (o.curve() != null && o.curve().length < o.tiers().size()) {
				problems.add(o.id() + " has fewer experience steps than levels");
			}
			for (String by : o.impliedBy()) {
				if (d.objective(by) == null) {
					problems.add(o.id() + " is implied by unknown " + by);
				}
			}
			all(o, r -> check(d, o.id(), r, problems));
		}
		d.items().forEach((id, i) -> {
			i.useRequirements().forEach(r -> check(d, "Item " + id, r, problems));
			if (i.craftRequirement() != null) {
				check(d, "Item " + id, i.craftRequirement(), problems);
			}
		});
		for (GuideStage s : d.guide()) {
			for (GuideStage.Entry e : s.entries()) {
				e.refs().stream().filter(r -> d.objective(r.obj()) == null).forEach(r -> problems.add("Guide uses unknown " + r.obj()));
			}
		}
		for (ApiMap.Rule r : d.api().rules()) {
			if (r.obj() != null ? d.objective(r.obj()) == null : r.task() == null || !d.tasks().containsKey(r.task())) {
				problems.add("API mapping for unknown " + r.obj() + r.task());
			}
		}
		problems.addAll(cycles(d));
		return problems;
	}

	private static void all(Objective o, Consumer<Requirement> out) {
		o.requirements().forEach(out);
		for (Tier t : o.tiers()) {
			if (t.req() != null) {
				t.req().forEach(out);
			}
		}
	}

	private static void check(Dataset d, String owner, Requirement r, List<String> problems) {
		if (r.obj() != null) {
			Objective o = d.objective(r.obj());
			if (o == null) {
				problems.add(owner + " requires unknown " + r.obj());
			} else if (r.at() > o.max()) {
				problems.add(owner + " requires " + r.obj() + " at " + r.at() + ", above its maximum " + o.max());
			}
		} else if (r.any() != null) {
			if (r.any().isEmpty()) {
				problems.add(owner + " has an empty list of alternatives");
			}
			r.any().forEach(x -> check(d, owner, x, problems));
		} else if (r.level() == null && r.mode() == null && r.text() == null) {
			problems.add(owner + " has an empty requirement");
		}
	}

	/**
	 * Finds objectives that can never start because they wait for each other. Dependencies are followed per tier, since
	 * a skill may unlock an area whose quests raise the same skill further.
	 */
	static List<String> cycles(Dataset d) {
		Map<String, Integer> state = new HashMap<>();
		List<String> problems = new ArrayList<>();
		for (Objective o : d.objectives().values()) {
			visit(d, o, 0, state, new ArrayDeque<>(), problems);
			for (int i = 1; i < o.tiers().size(); i++) {
				if (o.tiers().get(i).req() != null) {
					visit(d, o, i, state, new ArrayDeque<>(), problems);
				}
			}
		}
		return problems;
	}

	private static void visit(Dataset d, Objective o, int tier, Map<String, Integer> state, Deque<String> path, List<String> problems) {
		String node = o.id() + "#" + tier;
		Integer s = state.get(node);
		if (s != null) {
			if (s == 1) {
				problems.add("Circular dependency: " + String.join(" > ", path) + " > " + node);
			}
			return;
		}
		state.put(node, 1);
		path.addLast(node);
		List<Requirement> reqs = new ArrayList<>(o.requirements());
		for (int i = 0; i <= tier; i++) {
			List<Requirement> r = o.tiers().get(i).req();
			if (r != null) {
				reqs.addAll(r);
			}
		}
		// Alternatives cannot block on their own, so only mandatory requirements are followed.
		for (Requirement r : reqs) {
			Objective next = r.obj() == null ? null : d.objective(r.obj());
			if (next != null) {
				visit(d, next, Math.max(0, next.tiersAt(r.at()) - 1), state, path, problems);
			}
		}
		path.removeLast();
		state.put(node, 2);
	}
}
