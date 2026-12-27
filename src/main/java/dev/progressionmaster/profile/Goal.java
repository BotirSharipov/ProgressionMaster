package dev.progressionmaster.profile;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A target chosen by the player. */
public final class Goal {
	public enum Kind {
		/** Reach {@link #target} on one objective. */
		OBJECTIVE,
		/** Reach a SkyBlock level. */
		LEVEL,
		/** Finish every objective in a category, optionally only one section of it. */
		CATEGORY,
		/** A hand-picked list. */
		LIST
	}

	public String id = "";
	public String name = "";
	public Kind kind = Kind.OBJECTIVE;
	public @Nullable String objective;
	public double target;
	public @Nullable String category;
	public @Nullable String section;
	public List<String> objectives = new ArrayList<>();
	public boolean longTerm;
	public long created;
	public long completed;

	/** Independent copy for background work. */
	public Goal copy() {
		Goal g = new Goal();
		g.id = id;
		g.name = name;
		g.kind = kind;
		g.objective = objective;
		g.target = target;
		g.category = category;
		g.section = section;
		g.objectives = new ArrayList<>(objectives);
		g.longTerm = longTerm;
		g.created = created;
		g.completed = completed;
		return g;
	}
}
