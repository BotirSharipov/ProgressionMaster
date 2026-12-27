package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.GuideStage;
import dev.progressionmaster.data.Ingredient;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.data.SourceInfo;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.engine.Estimate;
import dev.progressionmaster.engine.Roadmap;
import dev.progressionmaster.engine.ShardPlanner;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.profile.Tracked;
import dev.progressionmaster.util.Fmt;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Everything about one objective: progress, requirements, rewards, cost, sources and actions. */
final class DetailPanel {
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private boolean allTiers;
	private boolean editing;
	private @Nullable String chainFor;
	private int chainRevision;
	private List<Roadmap.Step> chain = List.of();

	private int x;
	private int y;
	private int w;

	DetailPanel(MainScreen screen) {
		this.screen = screen;
		screen.field("value", "Your progress", "Value", 16, s -> {
		});
	}

	void opened() {
		scroll.reset();
		allTiers = false;
		editing = false;
	}

	private void heading(String s) {
		y += 7;
		screen.ui.text(s, x, y, Theme.FAINT);
		y += 11;
	}

	private void line(String s, int color) {
		y = screen.ui.wrap(s, x, y, w, color) + 1;
	}

	void draw(View v, Objective o, int px, int py, int pw, int ph) {
		Ui ui = screen.ui;
		Dataset d = v.progress.data();
		Status s = v.progress.of(o);
		int accent = o.category().color();
		ui.card(px, py, pw, ph);
		x = px + 9;
		w = pw - 20;
		int foot = 36;
		screen.scrollArea(scroll, px, py, pw, ph - foot);
		int top = ui.beginScroll(scroll, px + 1, py + 3, pw - 3, ph - foot - 3);
		y = top + 5;

		ui.g.item(Icons.of(o.icon()), x, y);
		int ty = ui.wrap(o.name(), x + 21, y, w - 32, Theme.TEXT);
		ui.button("detail:close", "x", px + pw - 19, y - 1, 11, 11, false, "Close details", () -> screen.select(null));
		ui.text(ui.fit(o.category().label() + ", " + o.sub(), w - 21), x + 21, ty, Theme.FAINT);
		y = Math.max(ty + 13, y + 20);

		ui.mark(s.state(), x, y + 1, accent);
		ui.text(s.state().label(), x + 9, y, Theme.state(s.state(), accent));
		y += 12;
		int n = o.tiers().size();
		ui.rail(x, y, w, 5, n, s.reached() >= n ? n : s.reached() + (s.known() ? s.tierFraction() : 0), s.state() == State.COMPLETED ? Theme.DONE : accent);
		y += 9;
		line(Words.progress(s), Theme.TEXT);
		if (s.known() && s.next() != null && !(o.single() && o.max() <= 1)) {
			double xp = s.experienceToNext();
			line(Double.isNaN(xp) ? Fmt.whole(Math.ceil(s.next().at() - s.value())) + " left to " + o.tierName(s.reached())
					: Fmt.compact(xp) + " experience left to " + o.tierName(s.reached()), Theme.MUTED);
		}
		Tracked t = s.tracked();
		if (t != null) {
			long age = System.currentTimeMillis() - t.at();
			line(t.origin().label() + ", " + Fmt.ago(age) + ". Confidence: " + t.origin().confidence().toLowerCase(java.util.Locale.ROOT) + "." + (t.minimum() ? " The real value may be higher." : "")
					+ (t.stale(System.currentTimeMillis()) ? " This may be out of date." : ""), Theme.FAINT);
		}

		if (editing) {
			editor(o, s);
		}
		if (o.description() != null) {
			y += 4;
			line(o.description(), Theme.MUTED);
		}
		if (o.note() != null) {
			line(o.note(), Theme.WARN);
		}
		if (!o.verified()) {
			line("Parts of this entry could not be verified against a second source.", Theme.WARN);
		}

		next(v, o, s);
		requirements(v, o, s);
		how(d, o, s);
		if (o.slayer() != null) {
			slayer(v, o, s);
		}
		if (o.gear() != null) {
			gear(o, s);
		}
		if (o.id().startsWith("attribute.")) {
			shards(v, o, s);
		}
		if (!o.steps().isEmpty()) {
			heading("Tasks");
			o.steps().forEach(step -> line("- " + step, Theme.MUTED));
		}
		tiers(o, s);
		sources(d, o);
		ui.endScroll(scroll, px + 1, py + 3, pw - 3, ph - foot - 3, y - top + 6);
		actions(o, s, px, py + ph - foot, pw);
	}

	private void editor(Objective o, Status s) {
		Ui ui = screen.ui;
		y += 3;
		boolean plain = o.single() && o.max() <= 1;
		if (plain) {
			int half = (w - 3) / 2;
			ui.button("edit:done", "I have this", x, y, half, 14, false, null, () -> set(o, 1));
			ui.button("edit:not", "Not yet", x + half + 3, y, half, 14, false, null, () -> set(o, 0));
		} else {
			screen.drawField("value", x, y, w - 78);
			ui.button("edit:set", "Set", x + w - 75, y, 36, 14, true, o.type() == Objective.Type.COUNTER ? "Enter the total amount" : "Enter the level or tier you have", () -> {
				double value = Text.number(screen.fieldText("value"));
				if (Double.isNaN(value) || value < 0) {
					screen.notice("Enter a number, for example 1200 or 1.2k");
				} else {
					set(o, value);
				}
			});
			ui.button("edit:max", "Max", x + w - 36, y, 36, 14, false, "Mark everything as finished", () -> set(o, o.max()));
		}
		y += 17;
		if (s.known()) {
			ui.button("edit:forget", "Forget this value", x, y, w, 14, false, "Go back to not synced", () -> {
				screen.app.forget(o);
				editing = false;
			});
			y += 17;
		}
	}

	private void set(Objective o, double value) {
		if (!screen.app.profiles.hasProfile()) {
			screen.notice("Name a profile in Settings first");
			return;
		}
		screen.app.setManually(o, value);
		editing = false;
	}

	private void next(View v, Objective o, Status s) {
		Tier t = s.next();
		if (t == null || s.state() == State.NOT_APPLICABLE) {
			return;
		}
		heading(o.single() ? "Reward and cost" : "Next: " + o.tierName(s.reached()));
		if (t.xp() > 0) {
			line("+" + t.xp() + " SkyBlock XP", Theme.TEXT);
		}
		if (t.rewards() != null) {
			t.rewards().stream().filter(r -> !r.isBlank()).limit(8).forEach(r -> line(r, Theme.MUTED));
		}
		String stage = o.stage(t);
		if (stage != null) {
			String name = v.progress.data().guide().stream().filter(g -> g.id().equals(stage)).map(GuideStage::name).findFirst().orElse(stage);
			line("SkyBlock Guide stage: " + name, Theme.MUTED);
		}
		Estimate e = v.costs.tier(o, s.reached());
		line(e == Estimate.UNKNOWN || !e.complete() && e.coins() == 0 && e.other().isEmpty() ? "Cost unknown" : "Cost: " + Words.cost(e), e.complete() ? Theme.TEXT : Theme.MUTED);
		if (e != Estimate.UNKNOWN) {
			for (Ingredient i : e.materials().subList(0, Math.min(8, e.materials().size()))) {
				Double p = v.costs.price(i.id());
				line(Words.amount(i, v.progress.data().itemName(i.id())) + (p == null ? "" : ", " + Fmt.compact(p * i.amount())), Theme.FAINT);
			}
		}
		var r = v.profile.rates.get(o.id());
		if (r != null && r.perHour() > 0 && r.hours() >= 0.05) {
			line("About " + Fmt.duration((t.at() - s.value()) / r.perHour()) + " at your pace of " + Fmt.compact(r.perHour()) + " per hour", Theme.MUTED);
		} else {
			line("Time: unknown until you have worked on it for a few minutes", Theme.FAINT);
		}
	}

	private void requirements(View v, Objective o, Status s) {
		if (s.state() == State.COMPLETED || s.state() == State.NOT_APPLICABLE) {
			return;
		}
		if (o.event() != null) {
			var e = v.progress.events().get(o.event());
			if (e != null) {
				heading("Event");
				line(e.event().name() + ": " + SchedulePage.when(e, System.currentTimeMillis()), e.active() ? Theme.DONE : Theme.WARN);
			}
		}
		if (s.blockers().isEmpty() && s.unsure().isEmpty()) {
			return;
		}
		if (!o.id().equals(chainFor) || chainRevision != v.revision) {
			chainFor = o.id();
			chainRevision = v.revision;
			chain = Roadmap.to(v.progress, o.id(), s.next() == null ? o.max() : s.next().at());
		}
		heading(s.blockers().isEmpty() ? "Requirements to check" : "How to unlock it");
		for (Roadmap.Step step : chain) {
			if (step.objective() == o) {
				continue;
			}
			String text = step.label(v.progress.data());
			Objective so = step.objective();
			int start = y;
			screen.ui.mark(step.state(), x, y + 1, Theme.ACCENT);
			int end = screen.ui.wrap(text, x + 10, y, w - 10, step.state() == State.LOCKED ? Theme.MUTED : Theme.TEXT) + 1;
			if (so != null) {
				screen.ui.hit("chain:" + so.id(), x, start - 1, w, end - start, text, b -> screen.select(so));
			}
			y = end;
		}
	}

	private void how(Dataset d, Objective o, Status s) {
		List<String> lines = new ArrayList<>(o.how());
		int next = Math.min(s.reached(), Math.max(0, o.items().size() - 1));
		if (!o.items().isEmpty() && (o.type() == Objective.Type.ITEM || o.type() == Objective.Type.DONATION || o.type() == Objective.Type.UNLOCK)) {
			for (String id : o.type() == Objective.Type.ITEM ? List.of(o.items().get(next)) : o.items()) {
				ItemInfo i = d.item(id);
				if (i == null) {
					continue;
				}
				String name = o.items().size() > 1 ? i.name() + ": " : "";
				if (i.obtain() != null) {
					lines.add(name + i.obtain());
				}
				i.how().stream().limit(2).forEach(h -> lines.add(name + h));
				if (i.recipe() != null) {
					String req = i.craftRequirement() == null ? "" : ", needs " + Roadmap.describe(d, i.craftRequirement());
					lines.add(name + i.recipe().verb() + req);
				}
				if (lines.size() > 8) {
					break;
				}
			}
		}
		d.advice().advice().stream().filter(a -> a.obj().equals(o.id()) && s.value() >= a.from() && s.value() < a.to()).forEach(a -> lines.add("Tip: " + a.text()));
		if (!lines.isEmpty()) {
			heading("How to get it");
			lines.stream().distinct().forEach(l -> line(l, Theme.MUTED));
		}
	}

	private void slayer(View v, Objective o, Status s) {
		Objective.Slayer sl = o.slayer();
		double left = s.experienceToNext();
		if (Double.isNaN(left)) {
			return;
		}
		heading("Bosses to the next level");
		Status boss = v.progress.of(o.id() + ".boss");
		for (int i = 0; i < sl.xp().size(); i++) {
			int count = (int) Math.ceil(left / sl.xp().get(i));
			boolean beaten = boss != null && boss.reached() > i;
			line("Tier " + dev.progressionmaster.util.Roman.of(i + 1) + ": " + Fmt.whole(count) + (sl.cost() == null ? "" : ", " + Fmt.compact((double) count * sl.cost().get(i)) + " coins in quests"),
					beaten ? Theme.TEXT : Theme.FAINT);
		}
		line("Bright tiers are ones you have beaten. Quest prices are without mayor discounts.", Theme.FAINT);
	}

	private void gear(Objective o, Status s) {
		String tier = Integer.toString(Math.min(o.tiers().size(), s.reached() + 1));
		List<String> items = o.gear().tiers().get(tier);
		if (items == null) {
			return;
		}
		heading("Suggested gear for tier " + dev.progressionmaster.util.Roman.of(Integer.parseInt(tier)));
		items.forEach(i -> line("- " + i, Theme.MUTED));
		line("From the community slayer guide, not a requirement.", Theme.FAINT);
		screen.ui.button("gear:page", "Open the guide", x, y, w, 14, false, null, () -> screen.openWiki(o.gear().page()));
		y += 17;
	}

	private void shards(View v, Objective o, Status s) {
		if (s.state() == State.COMPLETED) {
			return;
		}
		heading("Shard plan");
		String internal = o.items().getFirst();
		String id = o.id().substring("attribute.".length()).toUpperCase(java.util.Locale.ROOT);
		int owned = v.profile.shards.getOrDefault(internal, 0);
		int one = ShardPlanner.needed(o, s.reached(), s.reached() + 1);
		int all = ShardPlanner.needed(o, s.reached(), 10);
		line(one + " for the next level, " + all + " to finish" + (s.known() ? "" : ", counted from level 0"), Theme.TEXT);
		if (owned > 0) {
			line("You own " + owned, Theme.MUTED);
		}
		ShardPlanner p = screen.app.shardPlanner();
		if (p == null) {
			line("Comparing prices and fusions...", Theme.FAINT);
			return;
		}
		int need = Math.max(0, all - owned);
		if (need == 0) {
			line("You own enough shards to finish this attribute.", Theme.DONE);
			return;
		}
		if (p.best(id) == null) {
			line(v.profile.mode.market() ? "No price is known for this shard or its fusions." : "Without the Bazaar there is no coin cost. Hunt it, or use the fusions listed in the wiki.", Theme.MUTED);
			return;
		}
		List<ShardPlanner.Line> lines = p.plan(id, need);
		for (ShardPlanner.Line l : lines.subList(0, Math.min(18, lines.size()))) {
			String text = (l.buy() ? "Buy " : "Fuse ") + (l.buy() ? l.amount() : l.made()) + " " + l.shard().name() + (l.buy() && l.cost() != null ? ", " + Fmt.compact(l.cost()) : l.buy() ? "" : " in " + l.fusions() + " fusions");
			int indent = Math.min(5, l.depth()) * 6;
			screen.ui.text(screen.ui.fit(text, w - indent), x + indent, y, l.buy() ? Theme.MUTED : Theme.TEXT);
			y += 10;
		}
		if (lines.size() > 18) {
			line("... and " + (lines.size() - 18) + " more steps", Theme.FAINT);
		}
		line("Counts guaranteed output only. Bonus shards from perks make it cheaper.", Theme.FAINT);
	}

	private void tiers(Objective o, Status s) {
		int n = o.tiers().size();
		if (n < 2) {
			return;
		}
		heading("Milestones");
		int from = allTiers ? 0 : Math.clamp(s.reached() - 1, 0, Math.max(0, n - 5));
		int to = allTiers ? Math.min(n, 120) : Math.min(n, from + 5);
		for (int i = from; i < to; i++) {
			Tier t = o.tiers().get(i);
			boolean done = i < s.reached();
			String right = t.xp() > 0 ? "+" + t.xp() + " XP" : "";
			String left = o.tierName(i) + (o.type() == Objective.Type.COUNTER ? "  " + Fmt.compact(t.at()) : "");
			screen.ui.text(screen.ui.fit(left, w - 50), x, y, done ? Theme.DONE : i == s.reached() ? Theme.TEXT : Theme.FAINT);
			screen.ui.textRight(right, x + w, y, Theme.FAINT);
			y += 10;
		}
		if (n > 5) {
			y += 2;
			screen.ui.button("tiers", allTiers ? "Show fewer" : "Show all " + n, x, y, w, 14, false, null, () -> allTiers = !allTiers);
			y += 17;
		}
	}

	private void sources(Dataset d, Objective o) {
		heading("Source");
		SourceInfo src = d.sources().stream().filter(i -> i.id().equals(o.source())).findFirst().orElse(null);
		if (src != null) {
			line(src.name() + ", read " + src.retrieved() + ", game version " + d.manifest().game(), Theme.FAINT);
		}
		if (o.wiki() != null) {
			screen.ui.button("wiki", "Open wiki page", x, y, w, 14, false, o.wiki(), () -> screen.openWiki(o.wiki()));
			y += 17;
		}
	}

	private void actions(Objective o, Status s, int px, int py, int pw) {
		Ui ui = screen.ui;
		ui.g.fill(px + 1, py, px + pw - 1, py + 1, Theme.LINE);
		var p = screen.app.profile();
		int bw = (pw - 21) / 2;
		int bx = px + 9;
		boolean goal = p.goals.stream().anyMatch(g -> g.completed == 0 && o.id().equals(g.objective));
		boolean hasProfile = screen.app.profiles.hasProfile();
		Runnable none = () -> screen.notice("Name a profile in Settings first");
		ui.button("act:goal", goal ? "In your goals" : "Add goal", bx, py + 3, bw, 14, goal, goal ? null : "Plan the whole way to this objective", !hasProfile ? none : goal ? () -> screen.show(PageId.GOALS)
				: () -> goalMenu(o, s, bx));
		ui.button("act:pin", p.pinned.contains(o.id()) ? "Unpin" : "Pin to HUD", bx + bw + 3, py + 3, bw, 14, p.pinned.contains(o.id()), null, !hasProfile ? none : () -> screen.app.togglePin(o.id()));
		ui.button("act:edit", "Edit progress", bx, py + 19, bw, 14, editing, "Enter a value yourself", () -> editing = !editing);
		ui.button("act:mark", p.bookmarks.contains(o.id()) ? "Bookmarked" : "Bookmark", bx + bw + 3, py + 19, bw, 14, p.bookmarks.contains(o.id()), null, !hasProfile ? none : () -> screen.app.toggleBookmark(o.id()));
	}

	private void goalMenu(Objective o, Status s, int bx) {
		int n = o.tiers().size();
		if (n == 1 || s.reached() >= n - 1) {
			screen.app.addGoal(o, o.max());
			screen.notice("Added to your goals");
			return;
		}
		List<String> names = new ArrayList<>();
		for (int i = s.reached(); i < n; i++) {
			names.add(o.tierName(i));
		}
		screen.menu(bx, 120, 0, names, -1, i -> {
			screen.app.addGoal(o, o.tiers().get(s.reached() + i).at());
			screen.notice("Added to your goals");
		});
	}

	/** Used by pages that show a requirement list. */
	static String join(Dataset d, List<Requirement> l) {
		return String.join(", ", l.stream().map(r -> Roadmap.describe(d, r)).toList());
	}
}
