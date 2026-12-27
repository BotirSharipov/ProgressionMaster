package dev.progressionmaster.client.ui;

import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.calendar.Resets;
import dev.progressionmaster.calendar.SkyBlockTime;
import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Recurring;
import dev.progressionmaster.price.ElectionService;
import dev.progressionmaster.util.Fmt;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Event calendar and repeatable tasks. */
final class SchedulePage implements Page {
	private final MainScreen screen;
	private final Ui.Scroll events = new Ui.Scroll();
	private final Ui.Scroll tasks = new Ui.Scroll();

	SchedulePage(MainScreen screen) {
		this.screen = screen;
	}

	static String when(EventClock.Window e, long now) {
		return switch (e.phase()) {
			case ACTIVE -> e.to() == 0 ? "running" : "running, " + Fmt.duration((e.to() - now) / 3.6e6) + " left";
			case UPCOMING -> "starts in " + Fmt.duration((e.from() - now) / 3.6e6);
			case INACTIVE -> "needs the " + e.event().perk() + " perk";
			case UNKNOWN -> e.event().perk() != null ? "depends on the mayor" : "no fixed date";
		};
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		long now = System.currentTimeMillis();
		int bottom = y + h;
		ElectionService.Mayor m = screen.app.election.mayor();
		ui.text(SkyBlockTime.at(now, screen.app.data.epoch()).toString(), x + 1, y, Theme.TEXT);
		ui.text(ui.fit(m == null ? "Mayor not known yet" : "Mayor " + m.name() + (m.minister() == null ? "" : ", minister " + m.minister()) + ": " + String.join(", ", m.perks()), w - 2), x + 1, y + 11, Theme.MUTED);
		y += 25;
		boolean wide = w >= 330;
		int cw = wide ? (w - 7) / 2 : w;
		int ch = wide ? bottom - y : (bottom - y - 6) / 2;
		events(x, y, cw, ch, now);
		tasks(wide ? x + cw + 7 : x, wide ? y : y + ch + 6, cw, ch, now);
	}

	private void events(int x, int y, int w, int h, long now) {
		Ui ui = screen.ui;
		ui.text("Events", x + 1, y, Theme.TEXT);
		List<EventClock.Window> l = new ArrayList<>(screen.app.events().values());
		l.sort(Comparator.comparing((EventClock.Window e) -> e.phase()).thenComparingLong(EventClock.Window::from));
		int top = begin(events, x, y + 13, w, h - 13);
		int cy = top;
		for (EventClock.Window e : l) {
			int color = Category.of(e.event().cat()).color();
			ui.panel(x, cy, w - 5, 29, Theme.PANEL);
			ui.g.fill(x, cy + 4, x + 2, cy + 25, e.active() ? color : Theme.LINE);
			boolean hovered = ui.hit("event:" + e.event().id(), x, cy, w - 5, 29, e.event().name(), b -> screen.show(PageId.of(Category.of(e.event().cat()))));
			ui.text(ui.fit(e.event().name(), w - 20), x + 8, cy + 4, e.active() || hovered ? Theme.TEXT : Theme.MUTED);
			ui.text(ui.fit(when(e, now), w - 20), x + 8, cy + 15, e.active() ? Theme.DONE : Theme.FAINT);
			if (hovered) {
				ui.tooltip(e.event().tip());
			}
			cy += 32;
		}
		ui.endScroll(events, x, y + 13, w, h - 13, cy - top);
	}

	private int begin(Ui.Scroll s, int x, int y, int w, int h) {
		screen.scrollArea(s, x, y, w, h);
		return screen.ui.beginScroll(s, x, y, w, h);
	}

	private void tasks(int x, int y, int w, int h, long now) {
		Ui ui = screen.ui;
		ui.text("Repeatable tasks", x + 1, y, Theme.TEXT);
		ui.textRight("daily reset in " + Fmt.duration((Resets.nextDay(now) - now) / 3.6e6), x + w - 6, y, Theme.FAINT);
		int top = begin(tasks, x, y + 13, w, h - 13);
		int cy = top;
		for (Recurring r : screen.app.data.recurring()) {
			List<Long> done = screen.app.profile().recurring.get(r.id());
			int used = Resets.used(r, done, now);
			boolean full = used >= r.count();
			if (ui.visible(cy, 20)) {
				ui.panel(x, cy, w - 5, 19, Theme.PANEL);
				ui.g.fill(x + 7, cy + 7, x + 10, cy + 12, Category.of(r.cat()).color());
				int bx = x + w - 41;
				String right = full ? "in " + Fmt.duration((Resets.availableAt(r, done, now) - now) / 3.6e6) : r.count() > 1 ? used + " of " + Fmt.whole(r.count()) : "open";
				ui.textRight(right, bx - 4, cy + 6, full ? Theme.FAINT : Theme.MUTED);
				ui.text(ui.fit(r.name(), bx - x - 24 - ui.font.width(right)), x + 15, cy + 6, full ? Theme.FAINT : Theme.TEXT);
				if (ui.hover(x, cy, w - 45, 19) && r.note() != null) {
					ui.tooltip(r.note());
				}
				ui.button("undo:" + r.id(), "-", bx, cy + 3, 14, 13, false, "Undo", () -> screen.app.markRecurring(r, false));
				boolean bulk = r.count() > 20;
				ui.button("done:" + r.id(), full ? "ok" : "+", bx + 16, cy + 3, 17, 13, full, full ? null : "Mark one as done", () -> {
					if (!screen.app.profiles.hasProfile()) {
						screen.notice("Name a profile in Settings first");
						return;
					}
					for (int i = 0; !full && i < (bulk ? r.count() : 1); i++) {
						screen.app.markRecurring(r, true);
					}
				});
			}
			cy += 21;
		}
		ui.endScroll(tasks, x, y + 13, w, h - 13, cy - top);
	}
}
