package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.GuideStage;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.engine.Roadmap;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.util.Fmt;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The official SkyBlock Guide with its seven stages. Half of a stage unlocks the next one. */
final class GuidePage implements Page {
	private record Count(int done, int known, int total) {
		double fraction() {
			return total == 0 ? 0 : (double) done / total;
		}
	}

	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private final Set<String> open = new HashSet<>();
	private int stage = -1;

	GuidePage(MainScreen screen) {
		this.screen = screen;
	}

	private static Count count(View v, List<GuideStage.Ref> refs) {
		int done = 0;
		int known = 0;
		for (GuideStage.Ref r : refs) {
			Status s = v.progress.of(r.obj());
			known += s.known() ? 1 : 0;
			done += s.known() && s.value() >= r.at() ? 1 : 0;
		}
		return new Count(done, known, refs.size());
	}

	private static Count count(View v, GuideStage g) {
		int done = 0;
		int known = 0;
		int total = 0;
		for (GuideStage.Entry e : g.entries()) {
			Count c = count(v, e.refs());
			done += c.done;
			known += c.known;
			total += c.total;
		}
		return new Count(done, known, total);
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		List<GuideStage> all = v.progress.data().guide();
		if (stage < 0) {
			stage = 0;
			while (stage < all.size() - 1 && count(v, all.get(stage)).fraction() >= 0.5) {
				stage++;
			}
		}
		int bottom = y + h;
		int sw = (w - (all.size() - 1) * 3) / all.size();
		for (int i = 0; i < all.size(); i++) {
			GuideStage g = all.get(i);
			Count c = count(v, g);
			int sx = x + i * (sw + 3);
			int index = i;
			boolean active = i == stage;
			boolean hovered = ui.hit("stage:" + i, sx, y, sw, 27, g.name(), b -> {
				stage = index;
				scroll.reset();
			});
			ui.panel(sx, y, sw, 27, active ? Theme.HOVER : hovered ? Theme.RAISED : Theme.PANEL);
			ui.textCenter(ui.fit(g.name(), sw - 4), sx + sw / 2, y + 4, active ? Theme.TEXT : Theme.MUTED);
			ui.textCenter(Fmt.percent(c.fraction()).replaceFirst("\\.\\d", ""), sx + sw / 2, y + 14, Theme.FAINT);
			ui.bar(sx + 5, y + 23, sw - 10, 2, c.fraction(), c.fraction() >= 0.5 ? Theme.DONE : Theme.ACCENT);
		}
		y += 32;
		GuideStage g = all.get(stage);
		Count c = count(v, g);
		ui.text(ui.fit(g.phase() + ": " + c.done + " of " + c.total + " linked tasks done" + (c.known < c.total ? ", " + (c.total - c.known) + " not synced" : ""), w), x + 1, y, Theme.TEXT);
		ui.text(ui.fit("From the official SkyBlock Guide. Completing half of a stage unlocks the next.", w), x + 1, y + 10, Theme.FAINT);
		y += 24;
		screen.scrollArea(scroll, x, y, w, bottom - y);
		int top = ui.beginScroll(scroll, x, y, w, bottom - y);
		int cy = top;
		int rw = w - 5;
		for (int i = 0; i < g.entries().size(); i++) {
			GuideStage.Entry e = g.entries().get(i);
			Count ec = count(v, e.refs());
			String key = g.id() + i;
			boolean opened = open.contains(key);
			boolean done = ec.total > 0 && ec.done == ec.total;
			if (ui.visible(cy, 22)) {
				boolean hovered = ui.hit("entry:" + key, x, cy, rw, 21, e.name(), b -> {
					if (e.refs().size() == 1) {
						screen.select(v.progress.data().objective(e.refs().getFirst().obj()));
					} else if (!open.remove(key)) {
						open.add(key);
					}
				});
				ui.panel(x, cy, rw, 21, hovered ? Theme.RAISED : Theme.PANEL);
				ui.mark(done ? State.COMPLETED : ec.total == 0 || ec.known == 0 ? State.UNKNOWN : ec.done > 0 ? State.IN_PROGRESS : State.AVAILABLE, x + 7, cy + 8, Theme.ACCENT);
				ui.text(ui.fit(e.name(), rw - 150), x + 18, cy + 3, Theme.TEXT);
				ui.text(ui.fit(e.text() != null ? e.text() : e.kind(), rw - 100), x + 18, cy + 12, Theme.FAINT);
				ui.textRight((ec.total > 0 ? ec.done + "/" + ec.total + "  " : "") + "+" + Fmt.whole(e.xp()) + " XP", x + rw - 7, cy + 7, done ? Theme.DONE : Theme.MUTED);
			}
			cy += 23;
			if (opened) {
				for (GuideStage.Ref r : e.refs()) {
					if (ui.visible(cy, 12)) {
						Status s = v.progress.of(r.obj());
						Objective o = s.objective();
						boolean met = s.known() && s.value() >= r.at();
						boolean hovered = ui.hit("ref:" + key + r.obj(), x + 14, cy, rw - 20, 11, o.name(), b -> screen.select(o));
						ui.mark(met ? State.COMPLETED : s.known() ? State.AVAILABLE : State.UNKNOWN, x + 18, cy + 3, Theme.ACCENT);
						ui.text(ui.fit(Roadmap.describe(v.progress.data(), Requirement.objective(r.obj(), r.at())), rw - 50), x + 28, cy + 1, hovered ? Theme.TEXT : met ? Theme.FAINT : Theme.MUTED);
					}
					cy += 11;
				}
				if (e.other() != null) {
					cy = ui.wrap("Also listed: " + String.join(", ", e.other()), x + 18, cy + 2, rw - 30, Theme.FAINT);
				}
				cy += 5;
			}
		}
		ui.endScroll(scroll, x, y, w, bottom - y, cy - top);
	}
}
