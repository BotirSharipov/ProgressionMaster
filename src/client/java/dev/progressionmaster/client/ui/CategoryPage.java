package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Advice;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.engine.Recommendation;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.util.Fmt;
import java.util.List;

/** Summary, next milestones and the full checklist of one area. */
final class CategoryPage implements Page {
	private final MainScreen screen;
	private final Category category;
	private final ObjectiveList list;

	CategoryPage(MainScreen screen, Category category) {
		this.screen = screen;
		this.category = category;
		list = new ObjectiveList(screen, category.id());
	}

	@Override
	public void opened() {
		list.reset();
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		List<Recommendation> next = v.ranked(dev.progressionmaster.engine.Focus.BALANCED).stream().filter(r -> r.status().objective().category() == category).limit(1).toList();
		String tip = tip(v);
		int bottom = y + h;
		y = summary(v, screen, category, x, y, w);
		if (tip != null && h > 210) {
			int end = ui.wrap(tip, x + 2, y, w - 4, Theme.MUTED);
			y = end + 4;
		}
		if (!next.isEmpty() && h > 250) {
			RecommendPage.card(v, screen, next.getFirst(), "next", x, y, w);
			y += RecommendPage.CARD + 6;
		}
		list.draw(v, v.progress.data().in(category), x, y, w, bottom - y);
	}

	/** Card with the totals of an area. @return where the next part starts */
	static int summary(View v, MainScreen screen, Category category, int x, int y, int w) {
		Ui ui = screen.ui;
		Progress.Totals t = v.progress.totals(category);
		int summary = 40;
		ui.card(x, y, w, summary);
		ui.g.item(Icons.of(category.icon()), x + 9, y + 7);
		ui.text(category.label(), x + 31, y + 7, Theme.TEXT);
		boolean none = t.unknown() == t.objectives();
		ui.text(ui.fit(none ? "Nothing synced yet" : Fmt.whole(t.completed()) + " of " + Fmt.whole(t.objectives()) + " complete" + (t.unknown() > 0 ? ", " + t.unknown() + " not synced" : ""), w - 130), x + 31, y + 17, Theme.MUTED);
		String xp = t.xp() == 0 ? "" : Fmt.whole(t.xpEarned()) + " of " + Fmt.whole(t.xp()) + " XP";
		ui.textRight(xp, x + w - 9, y + 17, Theme.FAINT);
		ui.textRight(Fmt.percent(t.fraction()), x + w - 9, y + 7, category.color());
		ui.bar(x + 9, y + 31, w - 18, 4, ui.animate("sum:" + category, t.fraction(), 0), category.color());
		return y + summary + 5;
	}

	/** The recommendation that fits the current progress, if there is one. */
	private String tip(View v) {
		if (category == Category.SKILLS && screen.selected() == null) {
			return "Select a skill for its leveling tip, milestones and requirements.";
		}
		Objective main = v.progress.data().objective("skill." + category.id());
		for (Advice.Tip a : v.progress.data().advice().advice()) {
			Objective o = v.progress.data().objective(a.obj());
			if (o == null || o != main && o.category() != category || category == Category.SKILLS) {
				continue;
			}
			Status s = v.progress.of(o);
			if (s.known() && s.value() >= a.from() && s.value() < a.to()) {
				return "Tip: " + a.text();
			}
		}
		return category == Category.ACCESSORIES ? v.progress.data().advice().advice().stream().filter(a -> a.obj().equals("accessory_bag")).map(a -> "Tip: " + a.text()).findFirst().orElse(null) : null;
	}
}
