package dev.progressionmaster.client.ui;

import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.calendar.Resets;
import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Recurring;
import dev.progressionmaster.engine.GoalPlanner;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.engine.Recommendation;
import dev.progressionmaster.profile.Milestone;
import dev.progressionmaster.profile.Snapshot;
import dev.progressionmaster.util.Fmt;
import java.util.List;

/** Dashboard: where you stand, what to do next and what is running. */
final class OverviewPage implements Page {
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();

	OverviewPage(MainScreen screen) {
		this.screen = screen;
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		screen.scrollArea(scroll, x, y, w, h);
		int top = ui.beginScroll(scroll, x, y, w, h);
		w -= 5;
		int cy = sync(v, x, level(v, x, top, w), w);
		boolean wide = w >= 380;
		int left = wide ? (w - 7) * 3 / 5 : w;
		int next = next(v, x, cy, left);
		int sideX = wide ? x + left + 7 : x;
		int sideW = wide ? w - left - 7 : w;
		int side = wide ? cy : next;
		side = goals(v, sideX, side, sideW);
		side = today(v, sideX, side, sideW);
		side = recent(v, sideX, side, sideW);
		cy = categories(v, x, Math.max(next, side), w);
		ui.endScroll(scroll, x, y, w + 5, h, cy - top);
	}

	private int level(View v, int x, int y, int w) {
		Ui ui = screen.ui;
		Progress p = v.progress;
		int h = 62;
		ui.card(x, y, w, h);
		boolean any = p.xpReported() || p.identifiedXp() > 0;
		String level = any ? Integer.toString(p.level()) : "?";
		ui.big(level, x + 12, y + 11, 3, Theme.ACCENT);
		int nx = x + 20 + ui.font.width(level) * 3;
		ui.text("SkyBlock Level", nx, y + 11, Theme.TEXT);
		int in = p.xp() % 100;
		String line = !any ? "Open SkyBlock Leveling in game, or enter it under SkyBlock Levels" : in + " of 100 XP to level " + (p.level() + 1) + (p.xpReported() ? "" : ", added up from what is synced");
		int room = x + w - nx - 100;
		ui.text(ui.fit(line, Math.max(80, room)), nx, y + 22, Theme.MUTED);
		if (any) {
			ui.rail(nx, y + 34, Math.max(60, Math.min(room, 220)), 5, 10, ui.animate("level", in / 10.0, 0), Theme.ACCENT);
		}
		Progress.Totals t = p.overall();
		ui.text(ui.fit(Fmt.percent(t.fraction()) + " of all tracked tiers, " + Fmt.whole(p.identifiedXp()) + " of " + Fmt.whole(p.xpCap()) + " XP accounted for"
				+ (t.unknown() > 0 ? ", " + Fmt.whole(t.unknown()) + " objectives not synced" : ""), w - 24), x + 12, y + 47, Theme.FAINT);
		history(v, x + w - 88, y + 10, 76, 28);
		return y + h + 7;
	}

	/** What is known, where it came from, and the button to refresh it. */
	private int sync(View v, int x, int y, int w) {
		Ui ui = screen.ui;
		var app = screen.app;
		ui.card(x, y, w, 30);
		Progress.Totals t = v.progress.overall();
		boolean failed = app.sync.phase() == dev.progressionmaster.sync.ProfileSyncService.Phase.FAILED;
		boolean busy = app.sync.running();
		int bw = 78;
		ui.button("sync:home", busy ? "Working..." : "Sync profile", x + w - bw - 7, y + 7, bw, 16, !busy, app.config().syncUrl.isBlank() ? "Shows which menus to open" : "Import your profile now", () -> SyncPage.start(screen));
		int bar = w < 340 ? 0 : Math.min(110, w / 4);
		int room = w - bw - bar - 34;
		double known = t.objectives() == 0 ? 0 : 1 - (double) t.unknown() / t.objectives();
		ui.text(ui.fit(Fmt.whole(t.objectives() - t.unknown()) + " of " + Fmt.whole(t.objectives()) + " objectives synchronised", room), x + 9, y + 6, Theme.TEXT);
		boolean over = ui.hit("sync:status", x + 9, y + 16, room, 10, "Synchronisation details", b -> screen.show(PageId.SYNC));
		ui.text(ui.fit(SyncPage.status(app), room), x + 9, y + 17, failed ? Theme.WARN : over ? Theme.TEXT : Theme.MUTED);
		if (bar > 0) {
			ui.bar(x + w - bw - bar - 16, y + 13, bar, 4, known, Theme.ACCENT);
		}
		return y + 37;
	}

	/** XP over the recorded days. Needs two days to say anything. */
	private void history(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		List<Snapshot> l = screen.app.profile().history;
		int gained = screen.app.sessionXp();
		if (l.size() < 2) {
			if (gained > 0) {
				ui.textRight("+" + gained + " XP", x + w, y, Theme.DONE);
				ui.textRight("this session", x + w, y + 10, Theme.FAINT);
			}
			return;
		}
		List<Snapshot> s = l.subList(Math.max(0, l.size() - w / 3), l.size());
		int min = s.stream().mapToInt(Snapshot::xp).min().orElse(0);
		int max = Math.max(min + 1, s.stream().mapToInt(Snapshot::xp).max().orElse(1));
		int step = Math.max(2, w / s.size());
		for (int i = 0; i < s.size(); i++) {
			int bar = 2 + (int) ((h - 12.0) * (s.get(i).xp() - min) / (max - min));
			ui.g.fill(x + i * step, y + h - 10 - bar, x + (i + 1) * step - 1, y + h - 10, i == s.size() - 1 ? Theme.ACCENT : Theme.mix(Theme.PANEL, Theme.ACCENT, 0.4));
		}
		ui.textRight("+" + Fmt.whole(max - min) + " XP, " + s.size() + " days", x + w, y + h - 6, Theme.FAINT);
	}

	private int title(String s, int x, int y, int w, String more, PageId target) {
		Ui ui = screen.ui;
		ui.text(s, x + 1, y + 2, Theme.TEXT);
		int mw = ui.font.width(more);
		boolean hovered = ui.hit("more:" + s, x + w - mw - 4, y, mw + 4, 12, more, b -> screen.show(target));
		ui.textRight(more, x + w - 1, y + 2, hovered ? Theme.TEXT : Theme.FAINT);
		return y + 14;
	}

	private int next(View v, int x, int y, int w) {
		Ui ui = screen.ui;
		y = title("Do next", x, y, w, "All recommendations", PageId.RECOMMEND);
		List<Recommendation> l = v.ranked(screen.app.config().focus);
		if (l.isEmpty()) {
			ui.card(x, y, w, 74);
			ui.wrap("Nothing is synced yet. On SkyBlock, open these menus once and your progress appears here:", x + 9, y + 8, w - 18, Theme.TEXT);
			ui.wrap("SkyBlock Leveling > Ways to Level Up, Your Skills, Collections, Bestiary, Museum, Pets, Accessory Bag.", x + 9, y + 32, w - 18, Theme.MUTED);
			return y + 81;
		}
		for (Recommendation r : l.subList(0, Math.min(6, l.size()))) {
			RecommendPage.card(v, screen, r, "home", x, y, w);
			y += RecommendPage.CARD + 3;
		}
		return y + 4;
	}

	private int goals(View v, int x, int y, int w) {
		Ui ui = screen.ui;
		y = title("Goals", x, y, w, "Plan", PageId.GOALS);
		List<GoalPlanner.Plan> l = v.plans.stream().filter(p -> p.goal().completed == 0).limit(3).toList();
		if (l.isEmpty()) {
			ui.card(x, y, w, 30);
			ui.wrap("Pick any objective and choose \"Add goal\" to get a step-by-step plan.", x + 8, y + 6, w - 16, Theme.MUTED);
			return y + 37;
		}
		for (GoalPlanner.Plan p : l) {
			boolean hovered = ui.hit("goal:" + p.goal().id, x, y, w, 26, p.goal().name, b -> screen.show(PageId.GOALS));
			ui.panel(x, y, w, 26, hovered ? Theme.RAISED : Theme.PANEL);
			ui.text(ui.fit(p.goal().name, w - 50), x + 8, y + 5, Theme.TEXT);
			ui.textRight(Fmt.percent(p.fraction()), x + w - 8, y + 5, Theme.MUTED);
			ui.bar(x + 8, y + 18, w - 16, 3, p.fraction(), Theme.ACCENT);
			y += 29;
		}
		return y + 4;
	}

	private int today(View v, int x, int y, int w) {
		Ui ui = screen.ui;
		y = title("Running now", x, y, w, "Calendar", PageId.SCHEDULE);
		long now = System.currentTimeMillis();
		int start = y;
		y += 5;
		for (EventClock.Window e : v.progress.events().values()) {
			if (e.active()) {
				ui.g.fill(x + 8, y + 1, x + 11, y + 6, Category.of(e.event().cat()).color());
				ui.text(ui.fit(e.event().name(), w - 80), x + 15, y, Theme.TEXT);
				ui.textRight(e.to() == 0 ? "all term" : Fmt.duration((e.to() - now) / 3.6e6) + " left", x + w - 8, y, Theme.FAINT);
				y += 11;
			}
		}
		long open = screen.app.data.recurring().stream().filter(Recurring::daily).filter(r -> Resets.used(r, screen.app.profile().recurring.get(r.id()), now) < r.count()).count();
		ui.text(open + " daily tasks open, reset in " + Fmt.duration((Resets.nextDay(now) - now) / 3.6e6), x + 8, y, Theme.MUTED);
		y += 13;
		ui.frame(x, start, w, y - start, Theme.LINE);
		return y + 7;
	}

	private int recent(View v, int x, int y, int w) {
		List<Milestone> l = screen.app.profile().milestones;
		if (l.isEmpty()) {
			return y;
		}
		Ui ui = screen.ui;
		ui.text("Recently completed", x + 1, y + 2, Theme.TEXT);
		y += 14;
		long now = System.currentTimeMillis();
		for (Milestone m : l.subList(0, Math.min(4, l.size()))) {
			ui.mark(dev.progressionmaster.engine.State.COMPLETED, x + 2, y + 1, Theme.DONE);
			String ago = Fmt.ago(now - m.at());
			ui.text(ui.fit(m.text(), w - 18 - ui.font.width(ago)), x + 11, y, Theme.MUTED);
			ui.textRight(ago, x + w - 1, y, Theme.FAINT);
			y += 11;
		}
		return y + 6;
	}

	private int categories(View v, int x, int y, int w) {
		screen.ui.text("Progress by area", x + 1, y + 2, Theme.TEXT);
		return areas(screen.ui, v, x, y + 14, w, "Not synced", c -> screen.show(PageId.of(c)));
	}

	/** Tiles with the progress of every area. */
	static int areas(Ui ui, View v, int x, int y, int w, String unknown, java.util.function.Consumer<Category> open) {
		int columns = Math.max(2, w / 128);
		int cw = (w - (columns - 1) * 4) / columns;
		int i = 0;
		for (Category c : Category.values()) {
			Progress.Totals t = v.progress.totals(c);
			int cx = x + i % columns * (cw + 4);
			int cy = y + i / columns * 32;
			boolean hovered = ui.hit("cat:" + c, cx, cy, cw, 29, c.label(), b -> open.accept(c));
			ui.panel(cx, cy, cw, 29, hovered ? Theme.RAISED : Theme.PANEL);
			ui.g.item(Icons.of(c.icon()), cx + 5, cy + 5);
			ui.text(c.label(), cx + 26, cy + 5, Theme.TEXT);
			boolean none = t.tiersDone() == 0 && t.unknown() == t.objectives();
			String s = none ? unknown : Fmt.percent(t.fraction());
			ui.text(s, cx + 26, cy + 15, Theme.FAINT);
			if (!none) {
				int bx = cx + 28 + ui.font.width("99.9%");
				ui.bar(bx, cy + 18, cx + cw - 7 - bx, 3, t.fraction(), c.color());
			}
			i++;
		}
		return y + ((i + columns - 1) / columns) * 32 + 4;
	}
}
