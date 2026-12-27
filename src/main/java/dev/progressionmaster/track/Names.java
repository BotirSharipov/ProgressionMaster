package dev.progressionmaster.track;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.XpTask;
import dev.progressionmaster.util.Roman;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Looks up objectives and tasks by the names the game shows. Ambiguous names never resolve. */
final class Names {
	/** A display name split into its text and trailing level, for example "Wheat IX". {@code level} is -1 without one. */
	record Leveled(String base, int level) {
	}

	private final Dataset data;
	private final Map<String, List<Objective>> byName = new HashMap<>();
	private final Map<String, XpTask> tasks = new HashMap<>();

	Names(Dataset data) {
		this.data = data;
		for (Objective o : data.objectives().values()) {
			add(o.name(), o);
			o.menuNames().forEach(n -> add(n, o));
		}
		for (XpTask t : data.tasks().values()) {
			tasks.putIfAbsent(Text.key(t.name()), t);
			if (t.menu() != null) {
				t.menu().forEach(n -> tasks.putIfAbsent(Text.key(n), t));
			}
		}
	}

	private void add(String name, Objective o) {
		List<Objective> l = byName.computeIfAbsent(Text.key(name), k -> new ArrayList<>(1));
		if (!l.contains(o)) {
			l.add(o);
		}
	}

	@Nullable XpTask task(String name) {
		return tasks.get(Text.key(name));
	}

	/** The only objective with this name whose id starts with one of the prefixes. */
	@Nullable Objective find(String name, String... prefixes) {
		Objective found = null;
		for (Objective o : byName.getOrDefault(Text.key(name), List.of())) {
			for (String p : prefixes) {
				if (o.id().startsWith(p)) {
					if (found != null && found != o) {
						return null;
					}
					found = o;
				}
			}
		}
		return found;
	}

	/** The only objective of a task with this name. */
	@Nullable Objective inTask(String name, @Nullable XpTask task) {
		Objective found = null;
		for (Objective o : byName.getOrDefault(Text.key(name), List.of())) {
			if (o.task() != null && (task == null || o.task().equals(task.id()))) {
				if (found != null) {
					return null;
				}
				found = o;
			}
		}
		return found;
	}

	Dataset data() {
		return data;
	}

	static Leveled split(String name) {
		String s = Text.clean(name);
		int space = s.lastIndexOf(' ');
		if (space > 0) {
			int level = Roman.parse(s.substring(space + 1));
			if (level >= 0) {
				return new Leveled(s.substring(0, space).strip(), level);
			}
		}
		return new Leveled(s, -1);
	}
}
