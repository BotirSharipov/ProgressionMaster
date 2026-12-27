package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.config.ModConfig;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.Focus;
import dev.progressionmaster.engine.Recommendation;
import dev.progressionmaster.util.Fmt;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;
import net.minecraft.network.chat.Component;

/** Ranked next steps with the reasons behind every score. */
final class RecommendPage implements Page {
	static final int CARD = 32;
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
		List<Recommendation> l = v.ranked(c.focus);
		if (l.isEmpty()) {
			ui.wrap(c.focus == Focus.GOALS ? "Your goals have no open steps. Add a goal, or sync more progress." : "Nothing to rank yet. Open SkyBlock menus so your progress can be read, or enter values yourself.", x + 2, y + 6, w - 4, Theme.MUTED);
			return;
		}
		int lh = bottom - y;
		screen.scrollArea(scroll, x, y, w, lh);
		int top = ui.beginScroll(scroll, x, y, w, lh);
		for (int i = 0; i < l.size(); i++) {
			int cy = top + i * (CARD + 3);
			if (ui.visible(cy, CARD)) {
				card(v, screen, l.get(i), "rec", x, cy, w - 5);
			}
		}
		ui.endScroll(scroll, x, y, w, lh, l.size() * (CARD + 3));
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
		Ui ui = screen.ui;
		Objective o = r.status().objective();
		int accent = o.category().color();
		boolean hovered = ui.hit(key + ":" + o.id(), x, y, w, CARD, o.name(), b -> screen.select(o));
		ui.panel(x, y, w, CARD, screen.selected() == o ? Theme.HOVER : hovered ? Theme.RAISED : Theme.PANEL);
		ui.g.fill(x, y + 4, x + 2, y + CARD - 4, accent);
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
		if (hovered) {
			List<Component> tip = new ArrayList<>();
			tip.add(Component.literal("Score " + score + " of 100"));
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
