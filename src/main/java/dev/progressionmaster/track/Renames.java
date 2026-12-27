package dev.progressionmaster.track;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Version 1.0.0 left common accessories out, so lines such as Speed started at the ring. Their objectives are named
 * after the first item, which is now the talisman, and every tier moved up.
 */
public final class Renames {
	private record Moved(String id, int by) {
	}

	private Renames() {
	}

	/** @return whether anything was changed */
	public static boolean apply(ProfileData p, Dataset data) {
		boolean changed = false;
		for (String id : List.copyOf(p.values.keySet())) {
			Moved m = moved(id, data);
			if (m != null) {
				Tracked t = p.values.remove(id);
				// "None" was said about the later items only, so nothing is known about the first one.
				if (t.value() > 0) {
					p.values.putIfAbsent(m.id, new Tracked(t.value() + m.by, t.origin(), t.at(), t.minimum()));
				}
				changed = true;
			}
		}
		for (var set : List.of(p.pinned, p.bookmarks)) {
			for (String id : List.copyOf(set)) {
				Moved m = moved(id, data);
				if (m != null) {
					set.remove(id);
					set.add(m.id);
					changed = true;
				}
			}
		}
		for (Goal g : p.goals) {
			Moved m = g.objective == null ? null : moved(g.objective, data);
			if (m != null) {
				g.objective = m.id;
				g.target += m.by;
				changed = true;
			}
			List<String> list = new ArrayList<>();
			for (String id : g.objectives) {
				Moved n = moved(id, data);
				list.add(n == null ? id : n.id);
				changed |= n != null;
			}
			g.objectives = list;
		}
		return changed;
	}

	private static @Nullable Moved moved(String id, Dataset data) {
		if (!id.startsWith("accessory.") || data.objective(id) != null) {
			return null;
		}
		String item = id.substring("accessory.".length()).toUpperCase(java.util.Locale.ROOT);
		for (Objective o : data.ofItem(item)) {
			if (o.id().startsWith("accessory.")) {
				return new Moved(o.id(), o.items().indexOf(item));
			}
		}
		return null;
	}
}
