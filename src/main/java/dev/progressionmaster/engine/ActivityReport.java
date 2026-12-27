package dev.progressionmaster.engine;

import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Where one activity stands and what holds it back.
 *
 * @param core       the levels that matter most, weakest first
 * @param bottleneck what to work on first, or null when nothing is known to hold the activity back
 * @param why        reason in words
 * @param unknown    objectives without information; the picture is incomplete when this is large
 */
public record ActivityReport(Focus focus, double fraction, List<Status> core, @Nullable Status bottleneck, String why, int unknown, int total) {
	private static final Map<Focus, List<String>> CORE = Map.of(Focus.COMBAT, List.of("skill.combat", "bestiary.milestones", "slayer.zombie", "slayer.wolf", "slayer.enderman"), Focus.DUNGEONS,
			List.of("dungeon.catacombs", "dungeon.class.healer", "dungeon.class.mage", "dungeon.class.berserk", "dungeon.class.archer", "dungeon.class.tank"), Focus.SLAYER,
			List.of("slayer.zombie", "slayer.spider", "slayer.wolf", "slayer.enderman", "slayer.blaze", "slayer.vampire"), Focus.MINING, List.of("skill.mining", "mining.hotm", "mining.commissions", "mining.powder.mithril", "mining.powder.gemstone"),
			Focus.FARMING, List.of("skill.farming", "garden.level", "garden.plots", "farming.anita.level_cap"), Focus.FISHING, List.of("skill.fishing", "fishing.fish_family"), Focus.FORAGING,
			List.of("skill.foraging", "foraging.hotf", "foraging.tree_gifts"), Focus.HUNTING, List.of("skill.hunting"), Focus.RIFT, List.of("rift.enigma_souls"));

	public static @Nullable ActivityReport of(Focus focus, Progress p) {
		if (!CORE.containsKey(focus)) {
			return null;
		}
		List<Status> core = new ArrayList<>();
		for (String id : CORE.get(focus)) {
			Status s = p.of(id);
			if (s != null && s.state() != State.NOT_APPLICABLE) {
				core.add(s);
			}
		}
		core.sort(java.util.Comparator.comparingDouble(Status::fraction));
		int unknown = 0;
		int total = 0;
		double done = 0;
		// What the locked parts of this activity wait for.
		Map<String, Integer> waiting = new HashMap<>();
		for (Category c : focus.only()) {
			Progress.Totals t = p.totals(c);
			unknown += t.unknown();
			total += t.objectives();
			done += t.fraction() * t.objectives();
			for (Objective o : p.data().in(c)) {
				Status s = p.of(o);
				if (s.state() == State.LOCKED && !o.optional()) {
					s.blockers().forEach(r -> count(r, waiting));
				}
			}
		}
		Status best = null;
		int most = 0;
		for (var e : waiting.entrySet()) {
			Status s = first(p, e.getKey());
			if (s != null && (e.getValue() > most || e.getValue() == most && best != null && s.objective().id().compareTo(best.objective().id()) < 0)) {
				best = s;
				most = e.getValue();
			}
		}
		String why;
		if (best != null) {
			why = most + (most == 1 ? " locked objective waits" : " locked objectives wait") + " for " + best.objective().name();
		} else {
			best = core.stream().filter(s -> s.known() && s.state().open()).findFirst().orElse(null);
			why = best != null ? best.objective().name() + " is furthest behind" : unknown > 0 ? "Not enough is synchronised to say" : "Nothing holds this back";
		}
		return new ActivityReport(focus, total == 0 ? 0 : done / total, List.copyOf(core), best, why, unknown, total);
	}

	private static void count(Requirement r, Map<String, Integer> out) {
		if (r.obj() != null) {
			out.merge(r.obj(), 1, Integer::sum);
		} else if (r.any() != null) {
			r.any().forEach(x -> count(x, out));
		}
	}

	/** Something locked itself cannot be started, so follow it to the first step that is open. */
	private static @Nullable Status first(Progress p, String id) {
		for (Roadmap.Step s : Roadmap.to(p, id, 1)) {
			if (s.objective() != null && s.state().open()) {
				return p.of(s.objective());
			}
		}
		Status s = p.of(id);
		return s != null && s.state().open() ? s : null;
	}
}
