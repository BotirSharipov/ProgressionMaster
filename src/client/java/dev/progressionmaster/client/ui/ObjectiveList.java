package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.Estimate;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.util.Fmt;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/** Filterable, sortable list of objectives. Only visible rows are drawn. */
final class ObjectiveList {
	enum Show {
		ALL("All", s -> true), OPEN("Open", s -> s.state().open()), LOCKED("Locked", s -> s.state() == State.LOCKED || s.state() == State.EVENT_UNAVAILABLE),
		UNKNOWN("Not synced", s -> !s.known() && s.state() != State.NOT_APPLICABLE), DONE("Done", s -> s.state() == State.COMPLETED);

		final String label;
		final Predicate<Status> test;

		Show(String label, Predicate<Status> test) {
			this.label = label;
			this.test = test;
		}
	}

	enum Sort {
		LISTED("As listed"), CLOSE("Closest to done"), XP("Most XP left"), COST("Cheapest"), VALUE("XP per million coins"), RATE("XP per hour"), CATEGORY("Category"), NAME("Name");

		final String label;

		Sort(String label) {
			this.label = label;
		}
	}

	static final int ROW = 24;
	private final MainScreen screen;
	private final String id;
	private final Ui.Scroll scroll = new Ui.Scroll();
	Show show = Show.ALL;
	Sort sort = Sort.LISTED;
	@Nullable String section;
	boolean xpOnly;
	private List<Status> rows = List.of();
	private Set<String> sections = Set.of();
	private int key;

	ObjectiveList(MainScreen screen, String id) {
		this.screen = screen;
		this.id = id;
	}

	void reset() {
		scroll.reset();
		key = 0;
	}

	private void refresh(View v, Collection<Objective> source, String filter) {
		int now = java.util.Objects.hash(v.revision, source.size(), show, sort, section, filter, xpOnly);
		if (now == key) {
			return;
		}
		key = now;
		sections = new LinkedHashSet<>();
		String[] words = Text.key(filter).split(" ");
		List<Status> out = new ArrayList<>();
		for (Objective o : source) {
			sections.add(o.sub());
			Status s = v.progress.of(o);
			if (!show.test.test(s) || section != null && !section.equals(o.sub()) || xpOnly && s.xpLeft() == 0) {
				continue;
			}
			if (!filter.isBlank()) {
				String hay = Text.key(o.name() + " " + o.sub() + " " + String.join(" ", o.aliases())) + " " + o.id();
				boolean all = true;
				for (String w : words) {
					all &= hay.contains(w);
				}
				if (!all) {
					continue;
				}
			}
			out.add(s);
		}
		Comparator<Status> c = switch (sort) {
			case LISTED -> null;
			case CLOSE -> Comparator.comparingDouble((Status s) -> s.state() == State.COMPLETED ? -1 : s.known() ? s.tierFraction() : -0.5).reversed();
			case XP -> Comparator.comparingInt(Status::xpLeft).reversed();
			case COST -> Comparator.comparingDouble((Status s) -> price(v, s));
			case VALUE -> Comparator.comparingDouble((Status s) -> value(v, s)).reversed();
			case RATE -> Comparator.comparingDouble((Status s) -> rate(v, s)).reversed();
			case CATEGORY -> Comparator.comparing((Status s) -> s.objective().category()).thenComparing(s -> s.objective().sub());
			case NAME -> Comparator.comparing((Status s) -> s.objective().name());
		};
		if (c != null) {
			out.sort(c);
		}
		rows = out;
		scroll.by(0);
	}

	private static int nextXp(Status s) {
		return s.next() == null ? 0 : s.next().xp();
	}

	/** Unknown prices sort last, never first. */
	private static double price(View v, Status s) {
		if (s.next() == null) {
			return Double.MAX_VALUE;
		}
		Estimate e = v.costs.tier(s.objective(), s.reached());
		return e.complete() ? e.coins() : Double.MAX_VALUE / 2;
	}

	private static double value(View v, Status s) {
		double p = price(v, s);
		return p >= Double.MAX_VALUE / 2 ? -1 : nextXp(s) / Math.max(0.001, p / 1e6);
	}

	private static double rate(View v, Status s) {
		var r = v.profile.rates.get(s.objective().id());
		return r == null || r.perHour() <= 0 || s.next() == null ? -1 : nextXp(s) / Math.max(1e-6, (s.next().at() - s.value()) / r.perHour());
	}

	/** Filter row plus list. */
	void draw(View v, Collection<Objective> source, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		int cx = x;
		for (Show s : Show.values()) {
			cx = ui.chip(id + ":show:" + s, s.label, cx, y, show == s, null, () -> {
				show = s;
				reset();
			});
		}
		String sortLabel = "Sort: " + sort.label;
		int sw = ui.font.width(sortLabel) + 10;
		int row = y;
		int right = x + w;
		boolean wrap = cx + sw + 4 > right;
		if (wrap) {
			row += 17;
			cx = x;
		}
		int sx = wrap ? cx : right - sw;
		ui.button(id + ":sort", sortLabel, sx, row, sw, 14, false, "Choose the order", () -> screen.menu(sx, sw < 120 ? 130 : sw, 0, java.util.Arrays.stream(Sort.values()).map(s -> s.label).toList(),
				sort.ordinal(), i -> {
					sort = Sort.values()[i];
					reset();
				}));
		if (sections.size() > 1) {
			String label = section == null ? "All sections" : section;
			int width = Math.min(130, ui.font.width(label) + 10);
			int bx = wrap ? sx + sw + 3 : sx - width - 3;
			if (bx < cx && !wrap) {
				row += 17;
				bx = x;
			}
			int fx = bx;
			List<String> names = new ArrayList<>(sections);
			ui.button(id + ":section", label, bx, row, width, 14, section != null, "Show one section", () -> {
				List<String> options = new ArrayList<>(List.of("All sections"));
				options.addAll(names);
				screen.menu(fx, 160, 0, options, section == null ? 0 : names.indexOf(section) + 1, i -> {
					section = i == 0 ? null : names.get(i - 1);
					reset();
				});
			});
		}
		int fy = row + 18;
		screen.drawField("filter", x, fy, w);
		refresh(v, source, screen.fieldText("filter"));
		rows(v, x, fy + 18, w, y + h - fy - 18);
	}

	void rows(View v, List<Status> given, int x, int y, int w, int h) {
		rows = given;
		rows(v, x, y, w, h);
	}

	private void rows(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		if (rows.isEmpty()) {
			ui.wrap("Nothing matches. Choose \"All\" or clear the filter.", x + 4, y + 8, w - 8, Theme.MUTED);
			return;
		}
		screen.scrollArea(scroll, x, y, w, h);
		int top = ui.beginScroll(scroll, x, y, w, h);
		int first = Math.max(0, (y - top) / ROW);
		int last = Math.min(rows.size(), first + h / ROW + 2);
		for (int i = first; i < last; i++) {
			row(v, screen, rows.get(i), id, x, top + i * ROW, w - 5);
		}
		ui.endScroll(scroll, x, y, w, h, rows.size() * ROW);
	}

	static void row(View v, MainScreen screen, Status s, String key, int x, int y, int w) {
		Ui ui = screen.ui;
		Objective o = s.objective();
		int accent = o.category().color();
		boolean hovered = ui.hit(key + ":" + o.id(), x, y, w, ROW - 2, o.name() + ", " + Words.progress(s), b -> screen.select(o));
		boolean active = screen.selected() == o;
		ui.panel(x, y, w, ROW - 2, active ? Theme.HOVER : hovered ? Theme.RAISED : Theme.PANEL);
		if (active) {
			ui.g.fill(x, y + 3, x + 2, y + ROW - 5, accent);
		}
		ui.g.item(Icons.of(o.icon()), x + 5, y + 3);
		boolean na = s.state() == State.NOT_APPLICABLE;
		int left = x + 26;
		int railW = Math.clamp(w / 4, 40, 110);
		int xp = s.state() == State.COMPLETED ? o.totalXp() : nextXp(s);
		String right = xp > 0 ? "+" + xp + " XP" : "";
		int rx = x + w - 6;
		ui.mark(s.state(), rx - 5, y + 8, accent);
		rx -= 12;
		if (!right.isEmpty()) {
			ui.textRight(right, rx, y + 7, s.state() == State.COMPLETED ? Theme.FAINT : Theme.MUTED);
		}
		rx -= 44;
		int textW = rx - railW - 8 - left;
		if (textW < 70) {
			railW = 0;
			textW = rx - 4 - left;
		}
		ui.text(ui.fit(o.name(), textW), left, y + 3, na ? Theme.FAINT : Theme.TEXT);
		ui.text(ui.fit(Words.progress(s), textW), left, y + 12, Theme.FAINT);
		if (railW > 0 && s.known()) {
			int n = o.tiers().size();
			ui.rail(rx - railW, y + 9, railW, 4, n, s.reached() >= n ? n : s.reached() + s.tierFraction(), s.state() == State.COMPLETED ? Theme.DONE : accent);
		}
		if (!screen.foreign() && screen.app.profile().pinned.contains(o.id())) {
			ui.pin(x + 1, y + 1, Theme.WARN);
		}
		if (hovered && !s.blockers().isEmpty()) {
			ui.tooltip("Needs " + String.join(", ", s.blockers().stream().map(r -> dev.progressionmaster.engine.Roadmap.describe(v.progress.data(), r)).toList()));
		}
	}

	static String xpText(int xp) {
		return Fmt.whole(xp) + " XP";
	}
}
