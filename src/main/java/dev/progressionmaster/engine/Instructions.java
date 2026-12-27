package dev.progressionmaster.engine;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Objective;
import java.util.ArrayList;
import java.util.List;

/** Collects everything the dataset says about how the next tier is obtained. */
public final class Instructions {
	private static final int MAX = 8;

	private Instructions() {
	}

	/** @param reached finished tiers; decides which item of an upgrade line is described */
	public static List<String> of(Dataset d, Objective o, int reached) {
		List<String> lines = new ArrayList<>();
		if (!o.items().isEmpty()) {
			boolean line = o.type() == Objective.Type.ITEM;
			for (String id : line ? List.of(o.items().get(Math.min(reached, o.items().size() - 1))) : o.items()) {
				ItemInfo i = d.item(id);
				if (i != null) {
					String name = !line && o.items().size() > 1 ? i.name() + ": " : "";
					item(d, i).stream().limit(3).forEach(s -> lines.add(name + s));
				}
				if (lines.size() >= MAX) {
					break;
				}
			}
		}
		o.how().stream().filter(s -> !lines.contains(s)).forEach(lines::add);
		return lines.stream().distinct().limit(MAX).toList();
	}

	public static List<String> item(Dataset d, ItemInfo i) {
		List<String> lines = new ArrayList<>();
		if (i.obtain() != null) {
			lines.add(i.obtain());
		}
		i.how().stream().limit(2).forEach(lines::add);
		if (i.recipe() != null) {
			String what = String.join(", ", i.recipe().inputs().stream().limit(4).map(m -> dev.progressionmaster.util.Fmt.whole(m.amount()) + "x " + d.itemName(m.id())).toList());
			lines.add(i.recipe().verb() + (what.isEmpty() ? "" : " with " + what + (i.recipe().inputs().size() > 4 ? " and more" : "")) + (i.craftRequirement() == null ? "" : ". Needs " + Roadmap.describe(d, i.craftRequirement())));
		}
		return lines;
	}
}
