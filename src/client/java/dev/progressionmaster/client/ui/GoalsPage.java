package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Ingredient;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.GoalPlanner;
import dev.progressionmaster.engine.Roadmap;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.util.Fmt;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Personal goals, each broken down into ordered steps. */
final class GoalsPage implements Page {
	private static final int MAX_STEPS = 60;
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private String open = "";

	GoalsPage(MainScreen screen) {
		this.screen = screen;
		screen.field("goal", "Target level", "Level", 5, s -> {
		});
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		int bottom = y + h;
		ui.text("Reach SkyBlock Level", x + 1, y + 3, Theme.MUTED);
		int cx = x + 6 + ui.font.width("Reach SkyBlock Level");
		screen.drawField("goal", cx, y, 40);
		cx = ui.chip("goal:level", "Add", cx + 43, y, true, null, this::addLevel);
		int bx = cx + 6;
		cx = ui.chip("goal:area", "Finish an area", bx, y, false, "Every objective of one category", () -> {
			if (ready()) {
				screen.menu(bx, 120, 0, Arrays.stream(Category.values()).map(Category::label).toList(), -1, i -> {
					Goal g = new Goal();
					g.kind = Goal.Kind.CATEGORY;
					g.category = Category.values()[i].id();
					g.name = "Finish " + Category.values()[i].label();
					g.longTerm = true;
					screen.app.addGoal(g);
				});
			}
		});
		if (!screen.app.profile().bookmarks.isEmpty()) {
			ui.chip("goal:list", "From bookmarks", cx, y, false, "Turn your bookmarks into one goal", () -> {
				Goal g = new Goal();
				g.kind = Goal.Kind.LIST;
				g.objectives = new ArrayList<>(screen.app.profile().bookmarks);
				g.name = "Bookmarked objectives (" + g.objectives.size() + ")";
				screen.app.addGoal(g);
			});
		}
		y += 20;
		if (v.plans.isEmpty()) {
			ui.wrap("No goals yet. Enter a level above, or open any objective and choose \"Add goal\". The plan lists every prerequisite in the order you can do them.", x + 2, y + 4, w - 4, Theme.MUTED);
			return;
		}
		screen.scrollArea(scroll, x, y, w, bottom - y);
		int top = ui.beginScroll(scroll, x, y, w, bottom - y);
		int cy = top;
		int rw = w - 5;
		for (GoalPlanner.Plan p : v.plans) {
			cy = goal(v, p, x, cy, rw);
		}
		ui.endScroll(scroll, x, y, w, bottom - y, cy - top);
	}

	private boolean ready() {
		if (!screen.app.profiles.hasProfile()) {
			screen.notice("Name a profile in Settings first");
			return false;
		}
		return true;
	}

	private void addLevel() {
		double level = Text.number(screen.fieldText("goal"));
		if (Double.isNaN(level) || level < 1 || level > 700) {
			screen.notice("Enter a level between 1 and 700");
		} else if (ready()) {
			Goal g = new Goal();
			g.kind = Goal.Kind.LEVEL;
			g.target = Math.floor(level);
			g.name = "Reach SkyBlock Level " + (int) g.target;
			g.longTerm = true;
			screen.app.addGoal(g);
		}
	}

	private int goal(View v, GoalPlanner.Plan p, int x, int y, int w) {
		Ui ui = screen.ui;
		Goal g = p.goal();
		boolean opened = g.id.equals(open);
		boolean done = g.completed > 0;
		boolean hovered = ui.hit("goal:" + g.id, x, y, w, 42, g.name, b -> open = opened ? "" : g.id);
		ui.panel(x, y, w, 42, hovered || opened ? Theme.RAISED : Theme.PANEL);
		ui.text(ui.fit(g.name, w - 120), x + 9, y + 6, Theme.TEXT);
		ui.textRight(done ? "Reached" : Fmt.percent(p.fraction()), x + w - 58, y + 6, done ? Theme.DONE : Theme.ACCENT);
		ui.button("remove:" + g.id, "Remove", x + w - 50, y + 3, 44, 14, false, null, () -> screen.app.removeGoal(g));
		ui.bar(x + 9, y + 19, w - 18, 4, done ? 1 : p.fraction(), done ? Theme.DONE : Theme.ACCENT);
		String line = done ? "Finished " + Fmt.ago(System.currentTimeMillis() - g.completed)
				: p.left() + (p.left() == 1 ? " step left" : " steps left") + (p.blocked() > 0 ? ", " + p.blocked() + " blocked" : "") + ". " + Words.cost(p.cost()) + (p.hours() == null ? "" : ", " + Fmt.duration(p.hours()) + " for the timed steps")
						+ (p.next() == null ? "" : ". Next: " + p.next().label(v.progress.data()));
		ui.text(ui.fit(line, w - 18), x + 9, y + 29, Theme.MUTED);
		y += 45;
		if (!opened) {
			return y;
		}
		if (p.shortage() > 0) {
			y = ui.wrap(Fmt.whole(p.shortage()) + " XP of this goal is not covered by objectives that are open and synced. Sync more menus to complete the plan.", x + 12, y, w - 24, Theme.WARN) + 3;
		}
		if (p.overBudget() > 0) {
			y = ui.wrap("Steps worth " + Fmt.whole(p.overBudget()) + " XP were left out because they cost more than your budget.", x + 12, y, w - 24, Theme.MUTED) + 3;
		}
		int shown = 0;
		for (Roadmap.Step s : p.steps()) {
			if (s.done()) {
				continue;
			}
			if (shown++ >= MAX_STEPS) {
				ui.text("... and " + (p.left() - MAX_STEPS) + " more", x + 24, y, Theme.FAINT);
				y += 12;
				break;
			}
			if (ui.visible(y, 12)) {
				Objective o = s.objective();
				boolean over = o != null && ui.hit("step:" + g.id + o.id(), x + 10, y - 1, w - 20, 11, o.name(), b -> screen.select(o));
				ui.mark(s.state(), x + 13, y + 1, Theme.ACCENT);
				boolean isNext = s == p.next();
				ui.text(ui.fit(s.label(v.progress.data()) + (isNext ? "  (do this next)" : ""), w - 40), x + 24, y, over || isNext ? Theme.TEXT : Theme.MUTED);
			}
			y += 11;
		}
		List<Ingredient> m = p.cost().materials();
		if (!m.isEmpty()) {
			y += 3;
			StringBuilder text = new StringBuilder("Materials: ");
			for (int i = 0; i < Math.min(12, m.size()); i++) {
				text.append(i == 0 ? "" : ", ").append(Words.amount(m.get(i), v.progress.data().itemName(m.get(i).id())));
			}
			y = ui.wrap(text + (m.size() > 12 ? " and " + (m.size() - 12) + " more kinds" : ""), x + 13, y, w - 26, Theme.FAINT);
		}
		return y + 7;
	}
}
