package dev.progressionmaster.client;

import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.engine.ActivityReport;
import dev.progressionmaster.engine.BestiaryRanking;
import dev.progressionmaster.engine.Costs;
import dev.progressionmaster.engine.Focus;
import dev.progressionmaster.engine.GoalPlanner;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.engine.Recommendation;
import dev.progressionmaster.engine.Recommender;
import dev.progressionmaster.engine.Evaluator;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.engine.Weights;
import dev.progressionmaster.price.PriceBook;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.ProfileData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Everything the interface shows, computed together on a worker thread from a copy of the profile. Read-only once
 * published, except for the lazily filled ranking cache that only the client thread touches.
 */
public final class View {
	private static final int LISTED = 60;
	public final int revision;
	public final ProfileData profile;
	public final Progress progress;
	public final Costs costs;
	public final List<GoalPlanner.Plan> plans;
	private final Recommender recommender;
	private final Weights weights;
	private final Map<Focus, List<Recommendation>> ranked = new HashMap<>();
	private final Map<Focus, List<Status>> waiting = new HashMap<>();
	private final Map<BestiaryRanking.Order, List<BestiaryRanking.Entry>> bestiary = new HashMap<>();
	private final Map<Focus, ActivityReport> activities = new HashMap<>();

	View(int revision, Dataset data, ProfileData profile, Map<String, EventClock.Window> events, PriceBook prices, Weights weights, Focus focus) {
		this.revision = revision;
		this.profile = profile;
		this.weights = weights;
		progress = Evaluator.evaluate(data, profile, events);
		costs = new Costs(data, prices, profile.mode);
		recommender = new Recommender(progress, profile, costs);
		ranked.put(focus, recommender.rank(focus, weights, LISTED));
		ranked.computeIfAbsent(Focus.BALANCED, f -> recommender.rank(f, weights, LISTED));
		List<GoalPlanner.Plan> l = new ArrayList<>();
		for (Goal g : profile.goals) {
			l.add(GoalPlanner.plan(g, progress, profile, costs, recommender, weights));
		}
		plans = List.copyOf(l);
	}

	/** Standing of an activity; null for modes that are not about one. */
	public @Nullable ActivityReport activity(Focus f) {
		if (!activities.containsKey(f)) {
			activities.put(f, ActivityReport.of(f, progress));
		}
		return activities.get(f);
	}

	public List<BestiaryRanking.Entry> bestiary(BestiaryRanking.Order order) {
		return bestiary.computeIfAbsent(order, k -> BestiaryRanking.of(progress, k));
	}

	public List<Status> waiting(Focus f) {
		return waiting.computeIfAbsent(f, k -> recommender.waiting(k, 15));
	}

	public List<Recommendation> ranked(Focus f) {
		return ranked.computeIfAbsent(f, k -> recommender.rank(k, weights, LISTED));
	}
}
