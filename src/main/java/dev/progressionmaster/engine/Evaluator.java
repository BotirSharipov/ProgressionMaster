package dev.progressionmaster.engine;

import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.data.XpTask;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Turns stored values into states. Missing information always stays visible as unknown. */
public final class Evaluator {
	public enum Check {
		MET, UNMET, UNKNOWN
	}

	private final Dataset data;
	private final ProfileData profile;
	private final Map<String, EventClock.Window> events;
	private final Map<String, Status> done = new LinkedHashMap<>();
	private final Set<String> running = new HashSet<>();

	private Evaluator(Dataset data, ProfileData profile, Map<String, EventClock.Window> events) {
		this.data = data;
		this.profile = profile;
		this.events = events;
	}

	public static Progress evaluate(Dataset data, ProfileData profile, Map<String, EventClock.Window> events) {
		Evaluator e = new Evaluator(data, profile, events);
		for (Objective o : data.objectives().values()) {
			e.status(o);
		}
		return new Progress(data, e.done, e.tasks(), events, profile.skyblockXp);
	}

	private Status status(Objective o) {
		Status s = done.get(o.id());
		if (s != null) {
			return s;
		}
		if (!running.add(o.id())) {
			// The validator rejects circular data; this only guards against a stack overflow.
			return new Status(o, State.UNKNOWN, null, 0, List.of(), List.of());
		}
		s = compute(o);
		running.remove(o.id());
		done.put(o.id(), s);
		return s;
	}

	private Status compute(Objective o) {
		if (o.excludedModes().contains(profile.mode.id())) {
			return new Status(o, State.NOT_APPLICABLE, null, 0, List.of(), List.of());
		}
		Tracked t = tracked(o);
		int reached = t == null ? 0 : o.tiersAt(t.value());
		List<Requirement> blockers = new ArrayList<>();
		List<Requirement> unsure = new ArrayList<>();
		if (reached >= o.tiers().size()) {
			return new Status(o, State.COMPLETED, t, reached, blockers, unsure);
		}
		boolean started = t != null && t.value() > 0;
		// Progress proves that the entry requirements were met once.
		if (!started) {
			sort(o.requirements(), blockers, unsure);
		}
		Tier next = o.tiers().get(reached);
		if (next.req() != null) {
			sort(next.req(), blockers, unsure);
		}
		State state;
		if (!blockers.isEmpty()) {
			state = State.LOCKED;
		} else if (t == null) {
			state = o.verified() ? State.UNKNOWN : State.UNVERIFIED;
		} else if (o.event() != null && !eventActive(o.event())) {
			state = State.EVENT_UNAVAILABLE;
		} else {
			state = started ? State.IN_PROGRESS : State.AVAILABLE;
		}
		java.util.Set<Integer> more = new java.util.TreeSet<>();
		for (int i : profile.extraTiers.getOrDefault(o.id(), java.util.Set.of())) {
			if (i > reached && i <= o.tiers().size()) {
				more.add(i);
			}
		}
		return new Status(o, state, t, reached, List.copyOf(blockers), List.copyOf(unsure), more);
	}

	private boolean eventActive(String id) {
		EventClock.Window w = events.get(id);
		return w != null && w.active();
	}

	private void sort(List<Requirement> all, List<Requirement> blockers, List<Requirement> unsure) {
		for (Requirement r : all) {
			switch (check(r)) {
				case UNMET -> blockers.add(r);
				case UNKNOWN -> unsure.add(r);
				case MET -> {
				}
			}
		}
	}

	private @Nullable Tracked tracked(Objective o) {
		Tracked own = profile.value(o.id());
		if (o.sumOf() != null) {
			int sum = 0;
			boolean any = false;
			long at = 0;
			for (Objective c : data.objectives().values()) {
				if (c != o && c.id().startsWith(o.sumOf()) && c.sumOf() == null) {
					Status s = status(c);
					any |= s.known();
					sum += s.finished();
					at = s.tracked() == null ? at : Math.max(at, s.tracked().at());
				}
			}
			if (any && (own == null || sum > own.value())) {
				return new Tracked(sum, Origin.DERIVED, at, true);
			}
			return own;
		}
		if (own != null && own.value() >= o.max()) {
			return own;
		}
		for (String by : o.impliedBy()) {
			Objective higher = data.objective(by);
			Status s = higher == null ? null : status(higher);
			if (s != null && s.state() == State.COMPLETED && s.tracked() != null) {
				return new Tracked(o.max(), Origin.DERIVED, s.tracked().at(), false);
			}
		}
		if (own == null && o.type() == Objective.Type.DERIVED && !o.requirements().isEmpty()
				&& o.requirements().stream().allMatch(r -> check(r) == Check.MET)) {
			return new Tracked(o.max(), Origin.DERIVED, System.currentTimeMillis(), false);
		}
		return own;
	}

	Check check(Requirement r) {
		if (r.obj() != null) {
			Objective o = data.objective(r.obj());
			Status s = o == null ? null : status(o);
			if (s == null) {
				return Check.UNKNOWN;
			}
			if (s.tracked() != null) {
				return s.value() >= r.at() ? Check.MET : s.tracked().minimum() ? Check.UNKNOWN : Check.UNMET;
			}
			// Something that cannot be started is certainly not finished.
			return s.state() == State.LOCKED || s.state() == State.NOT_APPLICABLE ? Check.UNMET : Check.UNKNOWN;
		}
		if (r.level() != null) {
			return profile.skyblockXp < 0 ? Check.UNKNOWN : profile.skyblockXp / 100 >= r.level() ? Check.MET : Check.UNMET;
		}
		if (r.mode() != null) {
			return profile.mode.id().equals(r.mode()) ? Check.MET : Check.UNMET;
		}
		if (r.any() != null) {
			Check best = Check.UNMET;
			for (Requirement x : r.any()) {
				Check c = check(x);
				if (c == Check.MET) {
					return Check.MET;
				}
				best = c == Check.UNKNOWN ? Check.UNKNOWN : best;
			}
			return best;
		}
		return Check.UNKNOWN;
	}

	/** Checks a requirement against finished results, for items and money methods. */
	public static Check check(Requirement r, Progress p, ProfileData profile) {
		Evaluator e = new Evaluator(p.data(), profile, p.events());
		p.all().forEach(s -> e.done.put(s.objective().id(), s));
		return e.check(r);
	}

	private Map<String, Progress.TaskTotal> tasks() {
		Map<String, Progress.TaskTotal> out = new LinkedHashMap<>();
		for (XpTask t : data.tasks().values()) {
			int sum = 0;
			boolean complete = true;
			boolean applicable = false;
			for (Objective o : data.ofTask(t.id())) {
				Status s = status(o);
				if (s.state() == State.NOT_APPLICABLE) {
					continue;
				}
				applicable = true;
				sum += s.xpEarned();
				complete &= s.known();
			}
			if (!applicable) {
				continue;
			}
			ProfileData.TaskXp game = profile.taskXp.get(t.id());
			if (game != null) {
				// Progress made since the menu was open can only add to it. The game's maximum may be newer than ours.
				int max = Math.max(game.max() > 0 ? game.max() : t.cap(), game.earned());
				out.put(t.id(), new Progress.TaskTotal(t, Math.min(max, Math.max(game.earned(), sum)), max, true, true));
			} else {
				out.put(t.id(), new Progress.TaskTotal(t, Math.min(t.cap(), sum), t.cap(), false, complete));
			}
		}
		return out;
	}
}
