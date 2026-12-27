package dev.progressionmaster.client.ui;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.progressionmaster.client.ProgressionMasterClient;
import dev.progressionmaster.engine.State;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Immediate-mode drawing helper. Controls are declared while drawing; their clickable areas are kept until the next
 * frame, clipped to the visible region, and double as keyboard focus stops.
 */
final class Ui {
	record Hit(String key, int x, int y, int w, int h, String label, IntConsumer action) {
		boolean contains(double mx, double my) {
			return mx >= x && my >= y && mx < x + w && my < y + h;
		}
	}

	private record Clip(int x0, int y0, int x1, int y1) {
	}

	/** Smooth scrolling for one list. */
	static final class Scroll {
		double target;
		double shown;
		int content;
		int view;

		void by(double amount) {
			target = Math.clamp(target + amount, 0, Math.max(0, content - view));
		}

		void reveal(int top, int bottom) {
			if (top < target) {
				target = top;
			} else if (bottom > target + view) {
				target = bottom - view;
			}
			by(0);
		}

		void reset() {
			target = 0;
			shown = 0;
		}
	}

	// 5x5 status marks, one row per five bits, readable without colour.
	private static final int[] CHECK = {0b00001, 0b00010, 0b10100, 0b01000, 0b00000};
	private static final int[] QUESTION = {0b01110, 0b00010, 0b00100, 0b00000, 0b00100};
	private static final int[] LOCK = {0b01110, 0b01010, 0b11111, 0b11011, 0b11111};
	private static final int[] DOT = {0b00000, 0b01110, 0b01010, 0b01110, 0b00000};
	private static final int[] HALF = {0b01110, 0b11001, 0b11001, 0b11001, 0b01110};
	private static final int[] HOURGLASS = {0b11111, 0b01010, 0b00100, 0b01010, 0b11111};
	private static final int[] DASH = {0b00000, 0b00000, 0b01110, 0b00000, 0b00000};
	private static final int[] PIN = {0b01110, 0b01110, 0b11111, 0b00100, 0b00100};
	private static final int[] STAR = {0b00100, 0b11111, 0b01110, 0b01110, 0b10001};

	final Font font;
	GuiGraphicsExtractor g;
	int mx;
	int my;
	private int width;
	private int height;
	private @Nullable List<Component> tooltip;
	private List<Hit> hits = new ArrayList<>();
	private List<Hit> previous = List.of();
	private final List<Clip> clips = new ArrayList<>();
	private final Map<String, Double> animated = new HashMap<>();
	@Nullable String focus;
	private double step = 1;
	private long lastFrame;

	Ui(Font font) {
		this.font = font;
	}

	void begin(GuiGraphicsExtractor graphics, double scale, int mouseX, int mouseY) {
		g = graphics;
		width = (int) Math.ceil(graphics.guiWidth() / scale);
		height = (int) Math.ceil(graphics.guiHeight() / scale);
		tooltip = null;
		mx = (int) Math.floor(mouseX / scale);
		my = (int) Math.floor(mouseY / scale);
		previous = hits;
		hits = new ArrayList<>(previous.size() + 8);
		clips.clear();
		long now = System.nanoTime();
		double seconds = lastFrame == 0 ? 1 : Math.min(0.1, (now - lastFrame) / 1e9);
		lastFrame = now;
		step = ProgressionMasterClient.app().config().reducedMotion ? 1 : 1 - Math.exp(-14 * seconds);
		g.pose().pushMatrix();
		g.pose().scale((float) scale, (float) scale);
	}

	void end() {
		if (tooltip != null) {
			drawTooltip(tooltip);
		}
		g.pose().popMatrix();
	}

	List<Hit> hits() {
		return hits;
	}

	@Nullable Hit hitAt(double x, double y) {
		for (int i = hits.size() - 1; i >= 0; i--) {
			if (hits.get(i).contains(x, y)) {
				return hits.get(i);
			}
		}
		return null;
	}

	// ---- animation

	/** Eases a named value towards its target; jumps when animations are off. */
	double animate(String key, double target, double from) {
		double v = animated.getOrDefault(key, from);
		v += (target - v) * step;
		if (Math.abs(target - v) < 0.002) {
			v = target;
		}
		animated.put(key, v);
		return v;
	}

	// ---- clipping and scrolling

	void clip(int x, int y, int w, int h) {
		Clip c = clips.isEmpty() ? new Clip(x, y, x + w, y + h) : intersect(clips.getLast(), x, y, w, h);
		clips.add(c);
		g.enableScissor(x, y, x + w, y + h);
	}

	void unclip() {
		clips.removeLast();
		g.disableScissor();
	}

	private static Clip intersect(Clip c, int x, int y, int w, int h) {
		return new Clip(Math.max(c.x0, x), Math.max(c.y0, y), Math.min(c.x1, x + w), Math.min(c.y1, y + h));
	}

	boolean visible(int y, int h) {
		return clips.isEmpty() || y + h > clips.getLast().y0 && y < clips.getLast().y1;
	}

	/** @return the y origin for the scrolled content; finish with {@link #endScroll} */
	int beginScroll(Scroll s, int x, int y, int w, int h) {
		s.view = h;
		s.by(0);
		s.shown += (s.target - s.shown) * step;
		if (Math.abs(s.target - s.shown) < 0.5) {
			s.shown = s.target;
		}
		clip(x, y, w, h);
		return y - (int) Math.round(s.shown);
	}

	void endScroll(Scroll s, int x, int y, int w, int h, int content) {
		unclip();
		s.content = content;
		if (content > h) {
			int bar = Math.max(12, h * h / content);
			int at = y + (int) Math.round((h - bar) * (s.shown / (content - h)));
			g.fill(x + w - 2, y, x + w, y + h, Theme.WELL);
			g.fill(x + w - 2, at, x + w, at + bar, Theme.LINE);
		}
	}

	// ---- shapes

	/** Accent of the page being drawn. */
	int accent = Theme.ACCENT;

	/** Rounded rectangle, drawn as rows so it stays crisp at every scale. */
	void panel(int x, int y, int w, int h, int color) {
		if (w <= 6 || h <= 6) {
			g.fill(x, y, x + w, y + h, color);
			return;
		}
		g.fill(x + 2, y, x + w - 2, y + 1, color);
		g.fill(x + 1, y + 1, x + w - 1, y + 2, color);
		g.fill(x, y + 2, x + w, y + h - 2, color);
		g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, color);
		g.fill(x + 2, y + h - 1, x + w - 2, y + h, color);
	}

	void frame(int x, int y, int w, int h, int color) {
		g.fill(x + 2, y, x + w - 2, y + 1, color);
		g.fill(x + 2, y + h - 1, x + w - 2, y + h, color);
		g.fill(x, y + 2, x + 1, y + h - 2, color);
		g.fill(x + w - 1, y + 2, x + w, y + h - 2, color);
		g.fill(x + 1, y + 1, x + 2, y + 2, color);
		g.fill(x + w - 2, y + 1, x + w - 1, y + 2, color);
		g.fill(x + 1, y + h - 2, x + 2, y + h - 1, color);
		g.fill(x + w - 2, y + h - 2, x + w - 1, y + h - 1, color);
	}

	/** Raised card with a hairline border. */
	void card(int x, int y, int w, int h) {
		panel(x, y, w, h, Theme.PANEL);
		frame(x, y, w, h, Theme.LINE);
	}

	/**
	 * Progress as a rail with one segment per tier, so steps and distance are visible at once. Long lines fall back to a
	 * plain bar.
	 */
	void rail(int x, int y, int w, int h, int tiers, double reached, int color) {
		if (tiers < 2 || w / tiers < 3) {
			bar(x, y, w, h, tiers == 0 ? 0 : reached / tiers, color);
			return;
		}
		for (int i = 0; i < tiers; i++) {
			int a = x + i * (w + 1) / tiers;
			int b = x + (i + 1) * (w + 1) / tiers - 1;
			g.fill(a, y, b, y + h, Theme.WELL);
			double part = Math.clamp(reached - i, 0, 1);
			if (part > 0) {
				g.fill(a, y, a + Math.max(1, (int) Math.round((b - a) * part)), y + h, part >= 1 ? color : Theme.mix(Theme.WELL, color, 0.6));
			}
		}
	}

	void bar(int x, int y, int w, int h, double done, int color) {
		g.fill(x, y, x + w, y + h, Theme.WELL);
		int filled = (int) Math.round(w * Math.clamp(done, 0, 1));
		if (done > 0 && filled == 0) {
			filled = 1;
		}
		g.fill(x, y, x + filled, y + h, color);
	}

	private void glyph(int[] rows, int x, int y, int color) {
		for (int r = 0; r < 5; r++) {
			int c = 0;
			while (c < 5) {
				if ((rows[r] & 1 << 4 - c) == 0) {
					c++;
					continue;
				}
				int start = c;
				while (c < 5 && (rows[r] & 1 << 4 - c) != 0) {
					c++;
				}
				g.fill(x + start, y + r, x + c, y + r + 1, color);
			}
		}
	}

	/** Every state has its own shape, so colour is never the only cue. */
	void mark(State state, int x, int y, int accent) {
		glyph(switch (state) {
			case COMPLETED -> CHECK;
			case IN_PROGRESS -> HALF;
			case AVAILABLE -> DOT;
			case LOCKED -> LOCK;
			case EVENT_UNAVAILABLE -> HOURGLASS;
			case UNKNOWN, UNVERIFIED -> QUESTION;
			case NOT_APPLICABLE -> DASH;
		}, x, y, Theme.state(state, accent));
	}

	void pin(int x, int y, int color) {
		glyph(PIN, x, y, color);
	}

	void star(int x, int y, int color) {
		glyph(STAR, x, y, color);
	}

	// ---- text

	void text(String s, int x, int y, int color) {
		g.text(font, s, x, y, color, false);
	}

	void textRight(String s, int right, int y, int color) {
		text(s, right - font.width(s), y, color);
	}

	void textCenter(String s, int cx, int y, int color) {
		text(s, cx - font.width(s) / 2, y, color);
	}

	String fit(String s, int width) {
		if (font.width(s) <= width) {
			return s;
		}
		return font.plainSubstrByWidth(s, Math.max(0, width - font.width("..."))).stripTrailing() + "...";
	}

	/** Larger lettering for the few headline figures. */
	void big(String s, int x, int y, float size, int color) {
		g.pose().pushMatrix();
		g.pose().translate(x, y);
		g.pose().scale(size, size);
		text(s, 0, 0, color);
		g.pose().popMatrix();
	}

	int wrap(String s, int x, int y, int width, int color) {
		var lines = font.split(Component.literal(s), width);
		for (var line : lines) {
			g.text(font, line, x, y, color, false);
			y += 10;
		}
		return y;
	}

	// ---- interaction

	boolean hover(int x, int y, int w, int h) {
		if (!clips.isEmpty()) {
			Clip c = clips.getLast();
			if (mx < c.x0 || my < c.y0 || mx >= c.x1 || my >= c.y1) {
				return false;
			}
		}
		return mx >= x && my >= y && mx < x + w && my < y + h;
	}

	/** Registers a clickable area and returns whether it is hovered. The action receives the mouse button. */
	boolean hit(String key, int x, int y, int w, int h, String label, IntConsumer action) {
		Clip c = clips.isEmpty() ? new Clip(x, y, x + w, y + h) : intersect(clips.getLast(), x, y, w, h);
		if (c.x1 > c.x0 && c.y1 > c.y0) {
			hits.add(new Hit(key, c.x0, c.y0, c.x1 - c.x0, c.y1 - c.y0, label, action));
		}
		if (key.equals(focus)) {
			frame(x - 1, y - 1, w + 2, h + 2, Theme.TEXT);
		}
		boolean hovered = hover(x, y, w, h);
		if (hovered) {
			g.requestCursor(CursorTypes.POINTING_HAND);
		}
		return hovered;
	}

	/** Shown above everything else at the end of the frame; the last request wins. */
	void tooltip(List<Component> lines) {
		tooltip = lines;
	}

	private void drawTooltip(List<Component> lines) {
		int tw = 0;
		for (Component line : lines) {
			tw = Math.max(tw, font.width(line));
		}
		int w = tw + 12;
		int h = lines.size() * 11 + 8;
		int x = mx + 10 + w > width - 2 ? Math.max(2, mx - w - 6) : mx + 10;
		int y = Math.clamp(my - 4, 2, Math.max(2, height - h - 2));
		g.nextStratum();
		panel(x, y, w, h, Theme.WELL);
		frame(x, y, w, h, Theme.LINE);
		for (int i = 0; i < lines.size(); i++) {
			g.text(font, lines.get(i), x + 6, y + 5 + i * 11, Theme.TEXT, false);
		}
	}

	void tooltip(String text) {
		tooltip(font.getSplitter().splitLines(text, 200, net.minecraft.network.chat.Style.EMPTY).stream()
				.map(l -> (Component) Component.literal(l.getString())).toList());
	}

	boolean button(String key, String label, int x, int y, int w, int h, boolean active, @Nullable String tip, Runnable action) {
		boolean hovered = hit(key, x, y, w, h, label, b -> action.run());
		double glow = animate("b:" + key, hovered ? 1 : 0, 0);
		int base = active ? Theme.mix(Theme.PANEL, accent, 0.45) : Theme.RAISED;
		panel(x, y, w, h, Theme.mix(base, active ? accent : Theme.HOVER, glow * (active ? 0.35 : 1)));
		String shown = fit(label, w - 6);
		textCenter(shown, x + w / 2, y + (h - 8) / 2, active || hovered ? Theme.TEXT : Theme.MUTED);
		if (hovered && tip != null) {
			tooltip(tip);
		}
		return hovered;
	}

	/** Button sized to its label; returns the x after it. */
	int chip(String key, String label, int x, int y, boolean active, @Nullable String tip, Runnable action) {
		int w = font.width(label) + 10;
		button(key, label, x, y, w, 14, active, tip, action);
		return x + w + 3;
	}

	/** Moves keyboard focus through visible controls. */
	@Nullable Hit cycleFocus(int direction) {
		if (hits.isEmpty()) {
			return null;
		}
		int at = -1;
		for (int i = 0; i < hits.size(); i++) {
			if (hits.get(i).key.equals(focus)) {
				at = i;
			}
		}
		at = at < 0 ? direction > 0 ? 0 : hits.size() - 1 : Math.floorMod(at + direction, hits.size());
		focus = hits.get(at).key;
		return hits.get(at);
	}

	@Nullable Hit focused() {
		for (Hit h : hits) {
			if (h.key.equals(focus)) {
				return h;
			}
		}
		return null;
	}
}
