package dev.progressionmaster.engine;

import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.util.Fmt;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Rule-based ranking. Every open objective gets five factors between 0 and 1. The score is their weighted average, so
 * each recommendation can show exactly why it ranks where it does.
 */
public final class Recommender {
	/** Used when a factor has no data: below average, so unknown never looks free or instant. */
	private static final double UNKNOWN = 0.3;
	private static final Pattern STAT = Pattern.compile("^\\+?[\\d.,]+%? ?[^\\d]*(?:Health|Defense|Strength|Speed|Intelligence|Fortune|Crit|Magic Find|Pet Luck|Wisdom|"
			+ "Ability Damage|True Defense|Ferocity|Sweep|Pristine|Sea Creature|Vitality|Mending|Pet Growth|Breeze|bonus)", Pattern.CASE_INSENSITIVE);
	private static final Set<Category> STAT_SOURCES = Set.of(Category.ACCESSORIES);

	private final Progress progress;
	private final ProfileData profile;
	private final Costs costs;
	private final Map<String, Integer> waiting = new HashMap<>();
	private final Map<String, Set<Double>> goalTargets;

	public Recommender(Progress progress, ProfileData profile, Costs costs) {
		this.progress = progress;
		this.profile = profile;
		this.costs = costs;
		for (Status s : progress.all()) {
			if (s.state() == State.LOCKED && !s.objective().optional()) {
				s.blockers().forEach(this::count);
			}
		}
		goalTargets = goals(progress, profile);
	}

	private void count(Requirement r) {
		if (r.obj() != null) {
			waiting.merge(r.obj(), 1, Integer::sum);
		} else if (r.any() != null) {
			r.any().forEach(this::count);
		}
	}

	private static Map<String, Set<Double>> goals(Progress p, ProfileData profile) {
		Map<String, Set<Double>> out = new HashMap<>();
		for (Goal g : profile.goals) {
			if (g.completed == 0 && g.kind != Goal.Kind.LEVEL) {
				for (Roadmap.Step s : GoalPlanner.steps(p, g)) {
					if (s.objective() != null && !s.done()) {
						out.computeIfAbsent(s.objective().id(), k -> new HashSet<>()).add(s.target());
					}
				}
			}
		}
		return out;
	}

	/** @param limit most recommendations to return */
	public List<Recommendation> rank(Focus focus, Weights weights, int limit) {
		List<Recommendation> all = new ArrayList<>();
		for (Status s : progress.all()) {
			Objective o = s.objective();
			if (!s.state().open() || !focus.only().isEmpty() && !focus.only().contains(o.category())
					|| o.optional() && focus != Focus.COMPLETIONIST || o.sumOf() != null
					|| o.type() == Objective.Type.DERIVED && s.known()) {
				continue;
			}
			if (focus == Focus.GOALS && !goalTargets.containsKey(o.id())) {
				continue;
			}
			all.add(score(s, focus, weights));
		}
		all.sort(Comparator.comparingDouble(Recommendation::score).reversed().thenComparing(r -> r.status().objective().id()));
		return focus.only().isEmpty() ? varied(all, limit) : all.subList(0, Math.min(limit, all.size()));
	}

	/** Avoids filling the list with near-identical entries such as thirty Bestiary families. */
	private static List<Recommendation> varied(List<Recommendation> sorted, int limit) {
		List<Recommendation> out = new ArrayList<>();
		List<Recommendation> rest = new ArrayList<>();
		Map<Category, Integer> used = new EnumMap<>(Category.class);
		int perCategory = Math.max(2, limit / 6);
		for (Recommendation r : sorted) {
			if (out.size() >= limit) {
				break;
			}
			if (used.merge(r.status().objective().category(), 1, Integer::sum) <= perCategory) {
				out.add(r);
			} else if (rest.size() < limit) {
				rest.add(r);
			}
		}
		for (Recommendation r : rest) {
			if (out.size() >= limit) {
				break;
			}
			out.add(r);
		}
		out.sort(Comparator.comparingDouble(Recommendation::score).reversed());
		return out;
	}

	private Recommendation score(Status s, Focus f, Weights w) {
		Objective o = s.objective();
		int tier = targetTier(s);
		Tier t = o.tiers().get(tier);
		int xp = 0;
		for (int i = s.reached(); i <= tier; i++) {
			xp += o.tiers().get(i).xp();
		}
		Estimate cost = costs.between(o, s.reached(), t.at());
		Double hours = hours(s, t.at());
		int unlocks = waiting.getOrDefault(o.id(), 0);
		int stats = stats(o, s.reached(), tier);
		Boolean affordable = profile.budget < 0 || !cost.complete() ? null : cost.coins() <= profile.budget;

		List<Recommendation.Part> parts = new ArrayList<>();
		// XP: 100 is a full level. The logarithm keeps one large reward from hiding everything else.
		double xpValue = Math.min(1, Math.log1p(xp) / Math.log1p(150));
		part(parts, "SkyBlock XP", xpValue, f.xp * w.xp(), xp > 0 ? "+" + xp + " SkyBlock XP" : "No SkyBlock XP");

		double costValue;
		String costWhy;
		if (cost.complete()) {
			costValue = affordable != null && !affordable ? 0.05 : 1 / (1 + cost.coins() / 2_000_000);
			costWhy = cost.coins() == 0 ? "Costs nothing" : "About " + Fmt.compact(cost.coins()) + " coins" + (affordable != null && !affordable ? ", above your budget" : "");
		} else {
			costValue = cost.partial() ? Math.min(UNKNOWN, 1 / (1 + cost.coins() / 2_000_000)) : UNKNOWN;
			costWhy = cost.partial() ? "At least " + Fmt.compact(cost.coins()) + " coins, part of the cost is unknown" : "Cost unknown";
		}
		part(parts, "Cost", costValue, f.cost * w.cost(), costWhy);

		double closeValue;
		String closeWhy;
		if (hours != null) {
			closeValue = 1 / (1 + hours / 2);
			closeWhy = "About " + Fmt.duration(hours) + " at your recorded pace";
		} else {
			// Without a recorded pace, distance is the only honest hint about time.
			closeValue = o.single() ? UNKNOWN : UNKNOWN + (1 - UNKNOWN) * s.tierFraction() * s.tierFraction();
			closeWhy = o.single() ? "Time unknown" : Fmt.percent(s.tierFraction()) + " of the way there";
		}
		part(parts, "Close to done", closeValue, f.close * w.close(), closeWhy);

		double unlockValue = Math.min(1, unlocks / 8.0);
		String unlockWhy = unlocks > 0 ? unlocks + (unlocks == 1 ? " objective waits" : " objectives wait") + " for this" : "Nothing waits for this";
		if (goalTargets.containsKey(o.id())) {
			unlockValue = 1;
			unlockWhy = "Part of your goals";
		} else if (o.event() != null) {
			EventClock.Window e = progress.events().get(o.event());
			if (e != null && e.active()) {
				unlockValue = Math.max(unlockValue, 0.7);
				unlockWhy = e.event().name() + " is running now";
			}
		}
		part(parts, "Opens content", unlockValue, f.unlock * w.unlock(), unlockWhy);
		part(parts, "Permanent stats", Math.min(1, stats / 3.0), f.stats * w.stats(), stats > 0 ? "Gives permanent stats" : "No permanent stats");

		double total = parts.stream().mapToDouble(Recommendation.Part::points).sum();
		double weight = f.xp * w.xp() + f.cost * w.cost() + f.close * w.close() + f.unlock * w.unlock() + f.stats * w.stats();
		double scale = weight == 0 ? 0 : 100 / weight;
		List<Recommendation.Part> scaled = parts.stream().map(p -> new Recommendation.Part(p.name(), p.value(), p.points() * scale, p.why()))
				.sorted(Comparator.comparingDouble(Recommendation.Part::points).reversed()).toList();
		double score = total * scale;
		if (s.tracked() != null && s.tracked().stale(System.currentTimeMillis())) {
			score *= 0.95;
		}
		return new Recommendation(s, t.at(), tier, score, scaled, cost, hours, unlocks, affordable);
	}

	private static void part(List<Recommendation.Part> out, String name, double value, double weight, String why) {
		out.add(new Recommendation.Part(name, value, value * weight, why));
	}

	/** Normally the next tier. Goals aim further when they need more. */
	private int targetTier(Status s) {
		return s.reached();
	}

	private @Nullable Double hours(Status s, double target) {
		ProfileData.Rate r = profile.rates.get(s.objective().id());
		return r == null || r.hours() < 0.05 || r.perHour() <= 0 ? null : Double.valueOf((target - s.value()) / r.perHour());
	}

	private static int stats(Objective o, int from, int to) {
		int n = STAT_SOURCES.contains(o.category()) && o.type() == Objective.Type.ITEM || o.id().startsWith("consumable.") ? 2 : 0;
		if (o.id().startsWith("attribute.")) {
			n = 2;
		}
		for (int i = from; i <= to; i++) {
			List<String> rewards = o.tiers().get(i).rewards();
			if (rewards != null) {
				n += (int) rewards.stream().filter(r -> STAT.matcher(r).find()).count();
			}
		}
		return n;
	}
}
