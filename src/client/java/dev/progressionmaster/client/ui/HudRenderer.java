package dev.progressionmaster.client.ui;

import dev.progressionmaster.calendar.Resets;
import dev.progressionmaster.client.App;
import dev.progressionmaster.client.View;
import dev.progressionmaster.client.game.GameWatcher;
import dev.progressionmaster.config.ModConfig;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Recurring;
import dev.progressionmaster.engine.BestiaryRanking;
import dev.progressionmaster.engine.GoalPlanner;
import dev.progressionmaster.engine.Recommendation;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.util.Fmt;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Optional overlay. Its text is rebuilt when results change and otherwise once per second. */
public final class HudRenderer implements HudElement {
	/** @param fraction progress bar below the text, or negative for none */
	record Line(String label, String value, double fraction, int color) {
	}

	record Box(int width, int height, List<Line> lines) {
	}

	private final App app;
	private final GameWatcher watcher;
	private Box box = new Box(0, 0, List.of());
	private long builtAt;
	private int revision = -1;

	public HudRenderer(App app, GameWatcher watcher) {
		this.app = app;
		this.watcher = watcher;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
		Minecraft client = Minecraft.getInstance();
		ModConfig.Hud hud = app.config().hud;
		if (!hud.enabled || client.player == null || client.gui.hud.isHidden() || hud.onlyOnSkyBlock && !watcher.onSkyBlock() || client.gui.screen() instanceof HudEditorScreen
				|| client.gui.screen() instanceof MainScreen || client.getDebugOverlay().showDebugScreen()) {
			return;
		}
		View v = app.view();
		long now = System.currentTimeMillis();
		if (v != null && (v.revision != revision || now - builtAt > 1000)) {
			revision = v.revision;
			builtAt = now;
			box = layout(app, client.font, false);
		}
		draw(g, client.font, box, hud, g.guiWidth(), g.guiHeight());
	}

	/** @param sample fill empty parts with examples, for the editor */
	static Box layout(App app, Font font, boolean sample) {
		ModConfig.Hud hud = app.config().hud;
		View v = app.view();
		List<Line> lines = new ArrayList<>();
		if (v == null) {
			return new Box(0, 0, lines);
		}
		if (hud.level && (sample || v.progress.xpReported())) {
			lines.add(new Line("SkyBlock Level", Integer.toString(v.progress.level()), v.progress.xp() % 100 / 100.0, Theme.ACCENT));
		}
		if (hud.session && (sample || app.sessionXp() > 0)) {
			lines.add(new Line("This session", "+" + app.sessionXp() + " XP", -1, 0));
		}
		if (hud.pinned) {
			int n = 0;
			for (String id : app.profile().pinned) {
				Status s = v.progress.of(id);
				if (s != null && n++ < 6) {
					Objective o = s.objective();
					String value = s.state() == State.COMPLETED ? "done" : !s.known() ? "not synced" : o.type() == Objective.Type.COUNTER && s.next() != null
							? Fmt.compact(s.value()) + "/" + Fmt.compact(s.next().at()) : Fmt.percent(o.single() ? s.fraction() : s.tierFraction());
					lines.add(new Line(o.single() || s.next() == null ? o.name() : o.name() + " " + o.tierName(s.reached()), value, s.known() ? s.tierFraction() : -1, o.category().color()));
				}
			}
			if (sample && n == 0) {
				lines.add(new Line("Pinned objective", "420/1,000", 0.42, 0xFFE3B94A));
			}
		}
		if (hud.goal) {
			GoalPlanner.Plan p = v.plans.stream().filter(x -> x.goal().completed == 0).findFirst().orElse(null);
			if (p != null) {
				lines.add(new Line(p.goal().name, Fmt.percent(p.fraction()), p.fraction(), Theme.ACCENT));
				if (p.next() != null) {
					lines.add(new Line("Next: " + p.next().label(v.progress.data()), "", -1, 0));
				}
			} else if (sample) {
				lines.add(new Line("Your goal", "60%", 0.6, Theme.ACCENT));
			}
		}
		if (hud.suggestion) {
			List<Recommendation> l = v.ranked(app.config().focus);
			if (!l.isEmpty()) {
				lines.add(new Line("Try: " + l.getFirst().status().objective().name(), l.getFirst().xp() > 0 ? "+" + l.getFirst().xp() + " XP" : "", -1, 0));
			} else if (sample) {
				lines.add(new Line("Try: a suggestion", "+10 XP", -1, 0));
			}
		}
		if (hud.bestiary) {
			List<BestiaryRanking.Entry> next = BestiaryRanking.open(v.bestiary(app.config().bestiaryOrder), 3);
			if (!next.isEmpty() || sample) {
				lines.add(new Line("Next Bestiary tiers", "", -1, 0));
			}
			for (BestiaryRanking.Entry e : next) {
				lines.add(new Line(e.status().objective().name() + " " + e.tier(), "up to " + Fmt.compact(Math.ceil(e.left())), e.status().tierFraction(), e.status().objective().category().color()));
			}
			if (sample && next.isEmpty()) {
				lines.add(new Line("A family 12", "up to 40", 0.6, Category.BESTIARY.color()));
			}
		}
		if (hud.daily) {
			long now = System.currentTimeMillis();
			long open = app.data.recurring().stream().filter(Recurring::daily).filter(r -> Resets.used(r, app.profile().recurring.get(r.id()), now) < r.count()).count();
			lines.add(new Line("Daily tasks open", Long.toString(open), -1, 0));
		}
		int width = 90;
		List<Line> fitted = new ArrayList<>();
		for (Line l : lines) {
			String label = font.width(l.label) > 150 ? font.plainSubstrByWidth(l.label, 144) + "..." : l.label;
			fitted.add(new Line(label, l.value, l.fraction, l.color));
			width = Math.max(width, font.width(label) + font.width(l.value) + 24);
		}
		int height = 5;
		for (Line l : fitted) {
			height += l.fraction >= 0 ? 14 : 10;
		}
		return new Box(width, height + 1, fitted);
	}

	static int left(ModConfig.Hud hud, Box box, int screenWidth) {
		return (int) Math.round(hud.x * Math.max(0, screenWidth - box.width * hud.scale));
	}

	static int top(ModConfig.Hud hud, Box box, int screenHeight) {
		return (int) Math.round(hud.y * Math.max(0, screenHeight - box.height * hud.scale));
	}

	static void draw(GuiGraphicsExtractor g, Font font, Box box, ModConfig.Hud hud, int screenWidth, int screenHeight) {
		if (box.lines.isEmpty()) {
			return;
		}
		g.pose().pushMatrix();
		g.pose().translate(left(hud, box, screenWidth), top(hud, box, screenHeight));
		g.pose().scale((float) hud.scale, (float) hud.scale);
		int back = Theme.alpha(Theme.BASE, hud.opacity);
		g.fill(1, 0, box.width - 1, 1, back);
		g.fill(0, 1, box.width, box.height - 1, back);
		g.fill(1, box.height - 1, box.width - 1, box.height, back);
		int y = 4;
		for (Line l : box.lines) {
			g.text(font, l.label, 6, y, l.value.isEmpty() ? Theme.FAINT : Theme.TEXT, true);
			g.text(font, l.value, box.width - 6 - font.width(l.value), y, Theme.MUTED, true);
			y += 10;
			if (l.fraction >= 0) {
				g.fill(6, y, box.width - 6, y + 2, Theme.alpha(Theme.WELL, 0.8));
				g.fill(6, y, 6 + (int) Math.round((box.width - 12) * Math.clamp(l.fraction, 0, 1)), y + 2, l.color);
				y += 4;
			}
		}
		g.pose().popMatrix();
	}
}
