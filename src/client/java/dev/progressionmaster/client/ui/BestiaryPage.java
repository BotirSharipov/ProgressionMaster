package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.BestiaryRanking;
import dev.progressionmaster.engine.Roadmap;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.util.Fmt;
import java.util.List;

/** Families that are nearest to their next tier, with the full checklist one click away. */
final class BestiaryPage implements Page {
	private static final int ROW = ObjectiveList.ROW;
	private final MainScreen screen;
	private final ObjectiveList list;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private boolean all;

	BestiaryPage(MainScreen screen) {
		this.screen = screen;
		list = new ObjectiveList(screen, Category.BESTIARY.id());
	}

	@Override
	public void opened() {
		all = false;
		scroll.reset();
		list.reset();
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		int bottom = y + h;
		y = CategoryPage.summary(v, screen, Category.BESTIARY, x, y, w);
		int cx = x;
		var config = screen.app.config();
		for (BestiaryRanking.Order o : BestiaryRanking.Order.values()) {
			String tip = o == BestiaryRanking.Order.CLOSEST ? "Fewest kills left" : "Kills left, weighed by how hard the mob is to farm. An estimate based on Hypixel's tier sizes.";
			cx = ui.chip("bestiary:" + o, o.label(), cx, y, !all && config.bestiaryOrder == o, tip, () -> {
				all = false;
				config.bestiaryOrder = o;
				screen.app.saveConfig();
				scroll.reset();
			});
		}
		ui.chip("bestiary:all", "All families", cx, y, all, "Every family, with filters", () -> {
			all = true;
			list.reset();
		});
		y += 19;
		if (all) {
			list.draw(v, v.progress.data().in(Category.BESTIARY), x, y, w, bottom - y);
			return;
		}
		List<BestiaryRanking.Entry> rows = v.bestiary(config.bestiaryOrder);
		if (rows.stream().noneMatch(BestiaryRanking.Entry::known)) {
			y = ui.wrap("No kills read yet. Open your Bestiary menus in SkyBlock once, or import your profile on the Sync page. Level-ups in chat are followed from then on.", x + 4, y + 4, w - 8, Theme.MUTED) + 6;
		}
		if (rows.isEmpty()) {
			return;
		}
		screen.scrollArea(scroll, x, y, w, bottom - y);
		int top = ui.beginScroll(scroll, x, y, w, bottom - y);
		int first = Math.max(0, (y - top) / ROW);
		int last = Math.min(rows.size(), first + (bottom - y) / ROW + 2);
		for (int i = first; i < last; i++) {
			row(v, rows.get(i), x, top + i * ROW, w - 5);
		}
		ui.endScroll(scroll, x, y, w, bottom - y, rows.size() * ROW);
	}

	private void row(View v, BestiaryRanking.Entry e, int x, int y, int w) {
		Ui ui = screen.ui;
		Status s = e.status();
		Objective o = s.objective();
		int accent = o.category().color();
		String left = e.known() ? "up to " + kills(e.left()) : s.state().label();
		boolean hovered = ui.hit("bestiary:" + o.id(), x, y, w, ROW - 2, o.name() + ", " + left, b -> screen.select(o));
		boolean active = screen.selected() == o;
		ui.panel(x, y, w, ROW - 2, active ? Theme.HOVER : hovered ? Theme.RAISED : Theme.PANEL);
		if (active) {
			ui.g.fill(x, y + 3, x + 2, y + ROW - 5, accent);
		}
		ui.g.item(Icons.of(o.icon()), x + 5, y + 3);
		boolean open = s.state().open();
		int right = x + w - 8;
		ui.textRight(left, right, y + 3, open ? Theme.TEXT : Theme.FAINT);
		int value = ui.font.width(left);
		if (e.known()) {
			int rail = Math.max(50, value);
			ui.bar(right - rail, y + 14, rail, 3, s.tierFraction(), open ? accent : Theme.FAINT);
			value = rail;
		}
		int tx = x + 26;
		int tw = right - value - 8 - tx;
		ui.text(ui.fit(o.name() + (e.known() ? " " + s.reached() + " > " + e.tier() : ""), tw), tx, y + 3, open ? Theme.TEXT : Theme.MUTED);
		ui.text(ui.fit(o.sub() + reason(v, s), tw), tx, y + 12, Theme.FAINT);
	}

	private static String reason(View v, Status s) {
		if (!s.blockers().isEmpty()) {
			return ", needs " + String.join(", ", s.blockers().stream().map(r -> Roadmap.describe(v.progress.data(), r)).toList());
		}
		return s.state() == State.EVENT_UNAVAILABLE ? ", event not running" : "";
	}

	static String kills(double n) {
		return Fmt.compact(Math.ceil(n)) + (Math.ceil(n) == 1 ? " kill" : " kills");
	}
}
