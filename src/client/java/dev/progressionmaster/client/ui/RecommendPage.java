package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.config.ModConfig;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.ActivityReport;
import dev.progressionmaster.engine.Eligibility;
import dev.progressionmaster.engine.Focus;
import dev.progressionmaster.engine.Instructions;
import dev.progressionmaster.engine.Recommendation;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.util.Fmt;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import net.minecraft.network.chat.Component;

/** Ranked next steps with the reasons behind every score. */
final class RecommendPage implements Page {
	static final int CARD = 32;
	/** Cards on this page also show how to do it. */
	private static final int TALL = 42;
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private boolean tuning;

	RecommendPage(MainScreen screen) {
		this.screen = screen;
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		ModConfig c = screen.app.config();
		int bottom = y + h;
		String label = "Focus: " + c.focus.label();
		int bw = ui.font.width(label) + 12;
		ui.button("focus", label, x, y, bw, 15, true, "What the ranking should favour", () -> screen.menu(x, 150, 0, ModConfig.focuses().stream().map(Focus::label).toList(), c.focus.ordinal(), i -> {
			c.focus = Focus.values()[i];
			scroll.reset();
			screen.app.invalidate();
		}));
		ui.button("tune", "Priorities", x + bw + 4, y, 60, 15, tuning, "Change how much each factor counts", () -> tuning = !tuning);
		if (screen.selected() == null) {
			ui.text(ui.fit("These are ProgressionMaster's suggestions, not official requirements.", w - bw - 76), x + bw + 72, y + 4, Theme.FAINT);
		}
		y += 20;
		if (tuning) {
			int columns = w >= 330 ? 5 : 3;
			int sw = (w - (columns - 1) * 5) / columns;
			String[] names = {"SkyBlock XP", "Low cost", "Close to done", "Opens content", "Stats"};
			double[] values = {c.weightXp, c.weightCost, c.weightClose, c.weightUnlock, c.weightStats};
			DoubleConsumer[] set = {n -> c.weightXp = n, n -> c.weightCost = n, n -> c.weightClose = n, n -> c.weightUnlock = n, n -> c.weightStats = n};
			for (int i = 0; i < 5; i++) {
				slider(names[i], values[i], x + i % columns * (sw + 5), y + i / columns * 24, sw, set[i]);
			}
			y += columns == 5 ? 26 : 50;
		}
		y = activity(v, c.focus, x, y, w);
		List<Recommendation> l = v.ranked(c.focus);
		List<Status> waiting = v.waiting(c.focus);
		if (l.isEmpty() && waiting.isEmpty()) {
			ui.wrap(c.focus == Focus.GOALS ? "Your goals have no open steps. Add a goal, or sync more progress." : "Nothing to rank yet. Open SkyBlock menus so your progress can be read, or enter values yourself.", x + 2, y + 6, w - 4, Theme.MUTED);
			return;
		}
		int lh = bottom - y;
		screen.scrollArea(scroll, x, y, w, lh);
		int top = ui.beginScroll(scroll, x, y, w, lh);
		int cy = top;
		for (Recommendation r : l) {
			if (ui.visible(cy, TALL)) {
				card(v, screen, r, "rec", x, cy, w - 5, true);
			}
			cy += TALL + 3;
		}
		if (!waiting.isEmpty()) {
			ui.text("Not open yet", x + 1, cy + 5, Theme.TEXT);
			cy += 18;
			for (Status s : waiting) {
				if (ui.visible(cy, 23)) {
					waiting(v, s, x, cy, w - 5);
				}
				cy += 25;
			}
		}
		ui.endScroll(scroll, x, y, w, lh, cy - top);
	}

	private void waiting(View v, Status s, int x, int y, int w) {
		Ui ui = screen.ui;
		Objective o = s.objective();
		boolean hovered = ui.hit("wait:" + o.id(), x, y, w, 23, o.name(), b -> screen.select(o));
		ui.panel(x, y, w, 23, screen.selected() == o ? Theme.HOVER : hovered ? Theme.RAISED : Theme.PANEL);
		ui.mark(s.state(), x + 9, y + 5, o.category().color());
		String label = Eligibility.of(s).label();
		ui.textRight(label, x + w - 7, y + 3, Theme.FAINT);
		ui.text(ui.fit(o.name(), w - 34 - ui.font.width(label)), x + 20, y + 3, Theme.TEXT);
		String why = s.blockers().isEmpty() ? o.event() == null ? "" : "Waits for " + v.progress.events().get(o.event()).event().name() : "Needs " + DetailPanel.join(v.progress.data(), s.blockers());
		ui.text(ui.fit(why, w - 28), x + 20, y + 13, Theme.MUTED);
	}

	/** Standing of the chosen activity and what holds it back. */
	private int activity(View v, Focus f, int x, int y, int w) {
		ActivityReport a = v.activity(f);
		if (a == null) {
			return y;
		}
		Ui ui = screen.ui;
		int color = f.only().iterator().next().color();
		ui.card(x, y, w, 40);
		ui.text(f.label() + " " + Fmt.percent(a.fraction()), x + 9, y + 6, Theme.TEXT);
		ui.bar(x + 9, y + 17, w - 18, 3, a.fraction(), color);
		String levels = String.join("   ", a.core().stream().limit(4).map(s -> s.objective().name() + " " + (s.known() ? s.objective().type() == Objective.Type.LEVEL ? Integer.toString((int) s.value()) : Fmt.percent(s.fraction()) : "?")).toList());
		int lx = x + 18 + ui.font.width(f.label() + " " + Fmt.percent(a.fraction()));
		ui.text(ui.fit(levels, x + w - 9 - lx), lx, y + 6, Theme.FAINT);
		Status b = a.bottleneck();
		boolean over = b != null && ui.hit("bottleneck", x + 8, y + 23, w - 16, 12, b.objective().name(), k -> screen.select(b.objective()));
		String line = (b == null ? a.why() : "Work on " + b.objective().name() + " first: " + a.why()) + (a.unknown() > a.total() / 3 ? ". " + a.unknown() + " of " + a.total() + " not synchronised" : "");
		ui.text(ui.fit(line, w - 18), x + 9, y + 26, over ? Theme.TEXT : Theme.MUTED);
		return y + 45;
	}

	private void slider(String name, double value, int x, int y, int w, DoubleConsumer set) {
		Ui ui = screen.ui;
		ui.text(name, x, y, Theme.MUTED);
		ui.textRight(value == 0 ? "off" : Math.round(value * 100) + "%", x + w, y, Theme.FAINT);
		for (int i = 0; i <= 8; i++) {
			double at = i / 4.0;
			int a = x + i * w / 9;
			int b = x + (i + 1) * w / 9 - 1;
			boolean hovered = ui.hit("slide:" + name + i, a, y + 10, b - a + 1, 10, name + " " + Math.round(at * 100) + "%", k -> {
				set.accept(at);
				screen.app.invalidate();
			});
			ui.g.fill(a, y + 13, b, y + 18, at <= value && value > 0 ? Theme.ACCENT : hovered ? Theme.HOVER : Theme.WELL);
		}
	}

	static void card(View v, MainScreen screen, Recommendation r, String key, int x, int y, int w) {
		card(v, screen, r, key, x, y, w, false);
	}

	private static void card(View v, MainScreen screen, Recommendation r, String key, int x, int y, int w, boolean tall) {
		int height = tall ? TALL : CARD;
		Ui ui = screen.ui;
		Objective o = r.status().objective();
		int accent = o.category().color();
		boolean hovered = ui.hit(key + ":" + o.id(), x, y, w, height, o.name(), b -> screen.select(o));
		ui.panel(x, y, w, height, screen.selected() == o ? Theme.HOVER : hovered ? Theme.RAISED : Theme.PANEL);
		ui.g.fill(x, y + 4, x + 2, y + height - 4, accent);
		ui.g.item(Icons.of(o.icon()), x + 7, y + 8);
		String score = Integer.toString((int) Math.round(r.score()));
		ui.textRight(score, x + w - 7, y + 5, Theme.TEXT);
		int xp = r.xp();
		String right = xp > 0 ? "+" + xp + " XP" : "";
		ui.textRight(right, x + w - 7, y + 18, Theme.DONE);
		int room = w - 34 - Math.max(ui.font.width(right), ui.font.width(score)) - 10;
		String title = o.single() ? o.name() : o.type() == Objective.Type.ITEM && o.tiers().get(r.tier()).label() != null ? o.tierName(r.tier()) : o.name() + ": " + o.tierName(r.tier());
		ui.text(ui.fit(title, room), x + 28, y + 4, Theme.TEXT);
		ui.text(ui.fit(Words.progress(r.status()), room), x + 28, y + 13, Theme.MUTED);
		ui.text(ui.fit(Words.cost(r.estimate()) + (r.hours() == null ? "" : ", " + Fmt.duration(r.hours())) + (r.unlocks() > 0 ? ", opens " + r.unlocks() : ""), room), x + 28, y + 22, Theme.FAINT);
		List<String> how = tall || hovered ? Instructions.of(v.progress.data(), o, r.tier()) : List.of();
		if (tall) {
			ui.text(ui.fit(how.isEmpty() ? "No published instructions. The wiki page may help." : how.getFirst(), w - 38), x + 28, y + 32, how.isEmpty() ? Theme.FAINT : Theme.MUTED);
		}
		if (hovered) {
			List<Component> tip = new ArrayList<>();
			tip.add(Component.literal(Eligibility.of(r.status()).label() + ", score " + score + " of 100"));
			if (!r.benefits().isEmpty()) {
				tip.add(Component.literal("Gives " + ui.fit(String.join(", ", r.benefits()), 300)).withColor(Theme.DONE));
			}
			for (Recommendation.Part p : r.parts()) {
				tip.add(Component.literal(String.format(java.util.Locale.ROOT, "%4.1f  %s: %s", p.points(), p.name(), p.why())).withColor(p.points() > 0.05 ? Theme.MUTED : Theme.FAINT));
			}
			if (!r.status().unsure().isEmpty()) {
				tip.add(Component.literal("Check first: " + DetailPanel.join(v.progress.data(), r.status().unsure())).withColor(Theme.WARN));
			}
			ui.tooltip(tip);
		}
	}
}
