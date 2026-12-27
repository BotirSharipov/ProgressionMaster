package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.util.Fmt;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** SkyBlock XP by task, and every objective that still gives XP. */
final class LevelsPage implements Page {
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private final ObjectiveList missing;
	private boolean missingTab;
	private boolean byLeft;

	LevelsPage(MainScreen screen) {
		this.screen = screen;
		missing = new ObjectiveList(screen, "missing");
		missing.sort = ObjectiveList.Sort.XP;
		missing.xpOnly = true;
		screen.field("level", "SkyBlock Level", "Level", 6, s -> {
		});
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		Progress p = v.progress;
		int bottom = y + h;
		ui.card(x, y, w, 44);
		boolean any = p.xpReported() || p.identifiedXp() > 0;
		ui.big(any ? Integer.toString(p.level()) : "?", x + 10, y + 9, 2, Theme.ACCENT);
		int tx = x + 18 + 2 * ui.font.width(any ? Integer.toString(p.level()) : "?");
		ui.text(ui.fit(any ? Fmt.whole(p.xp()) + " SkyBlock XP in total" : "Level not synced", w - tx + x - 110), tx, y + 9, Theme.TEXT);
		ui.text(ui.fit(Fmt.whole(p.xpCap() - p.identifiedXp()) + " XP left in " + p.tasks().size() + " tasks", w - tx + x - 110), tx, y + 20, Theme.MUTED);
		if (screen.app.sessionXp() > 0) {
			ui.text("+" + screen.app.sessionXp() + " this session", tx, y + 31, Theme.DONE);
		} else {
			Dataset.LevelReward next = p.data().levelRewards().stream().filter(r -> r.level() > p.level()).findFirst().orElse(null);
			if (any && next != null) {
				ui.text(ui.fit("Level " + next.level() + ": " + next.text(), w - tx + x - 110), tx, y + 31, Theme.FAINT);
			}
		}
		screen.drawField("level", x + w - 98, y + 8, 48);
		ui.button("level:set", "Set", x + w - 46, y + 8, 38, 14, false, "Enter your level by hand, for example 142 or 142.35", () -> {
			double value = Text.number(screen.fieldText("level"));
			if (Double.isNaN(value) || value < 0 || value > 1000 || !screen.app.profiles.hasProfile()) {
				screen.notice(screen.app.profiles.hasProfile() ? "Enter a level such as 142.35" : "Name a profile in Settings first");
			} else {
				screen.app.setSkyBlockXp((int) Math.round(value * 100));
			}
		});
		y += 49;
		int cx = ui.chip("tab:tasks", "XP tasks", x, y, !missingTab, null, () -> missingTab = false);
		cx = ui.chip("tab:missing", "Missing XP", cx, y, missingTab, "Every objective that still gives XP", () -> missingTab = true);
		if (!missingTab) {
			ui.chip("tasks:left", byLeft ? "Most XP left first" : "Grouped as in game", cx + 6, y, false, "Change the order", () -> byLeft = !byLeft);
		}
		y += 19;
		if (missingTab) {
			missing.draw(v, p.data().objectives().values(), x, y, w, bottom - y);
		} else {
			tasks(v, x, y, w, bottom - y);
		}
	}

	private void tasks(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		List<Progress.TaskTotal> l = new ArrayList<>(v.progress.tasks().values());
		if (byLeft) {
			l.sort(Comparator.comparingInt(Progress.TaskTotal::left).reversed());
		}
		screen.scrollArea(scroll, x, y, w, h);
		int top = ui.beginScroll(scroll, x, y, w, h);
		int cy = top;
		int rw = w - 5;
		String group = "";
		for (Progress.TaskTotal t : l) {
			if (!byLeft && !t.task().group().equals(group)) {
				group = t.task().group();
				String g = group;
				int earned = l.stream().filter(k -> k.task().group().equals(g)).mapToInt(Progress.TaskTotal::earned).sum();
				int max = l.stream().filter(k -> k.task().group().equals(g)).mapToInt(Progress.TaskTotal::max).sum();
				ui.text(group, x + 2, cy + 6, Theme.TEXT);
				ui.textRight(Fmt.whole(earned) + " of " + Fmt.whole(max), x + rw - 6, cy + 6, Theme.FAINT);
				cy += 18;
			}
			if (ui.visible(cy, 18)) {
				List<Objective> objectives = v.progress.data().ofTask(t.task().id());
				boolean hovered = ui.hit("task:" + t.task().id(), x, cy, rw, 17, t.task().name(), b -> {
					if (objectives.size() == 1) {
						screen.select(objectives.getFirst());
					} else {
						missingTab = true;
						missing.sort = ObjectiveList.Sort.LISTED;
						missing.section = null;
						screen.field("filter", "", "", 64, s -> {
						}).setValue("");
						screen.show(PageId.of(objectives.getFirst().category()));
					}
				});
				ui.panel(x, cy, rw, 17, hovered ? Theme.RAISED : Theme.PANEL);
				boolean done = t.left() == 0;
				boolean unknown = t.earned() == 0 && !t.complete();
				String right = Fmt.whole(t.earned()) + (t.complete() ? "" : "+") + " / " + Fmt.whole(t.max());
				int bw = Math.clamp(rw / 4, 40, 120);
				ui.text(ui.fit(t.task().name(), rw - bw - 104), x + 8, cy + 5, done ? Theme.DONE : unknown ? Theme.FAINT : Theme.TEXT);
				ui.textRight(unknown ? "not synced" : right, x + rw - 7, cy + 5, unknown ? Theme.FAINT : Theme.MUTED);
				ui.bar(x + rw - bw - 88, cy + 7, bw, 4, (double) t.earned() / Math.max(1, t.max()), done ? Theme.DONE : Theme.ACCENT);
				if (hovered) {
					ui.tooltip((t.fromGame() ? "Read from the in-game task menu." : t.complete() ? "Added up from your objectives." : "Added up from what is synced, so it can be higher.")
							+ (t.task().note() == null ? "" : " " + t.task().note()));
				}
			}
			cy += 19;
		}
		ui.endScroll(scroll, x, y, w, h, cy - top);
	}
}
