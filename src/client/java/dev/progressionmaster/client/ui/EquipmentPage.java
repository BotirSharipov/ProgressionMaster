package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Advice;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.engine.GearAdvisor;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.util.Fmt;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.network.chat.Component;

/** Equipment upgrades per activity. */
final class EquipmentPage implements Page {
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private GearAdvisor.Activity activity = GearAdvisor.Activity.MELEE;
	private List<GearAdvisor.Slot> slots = List.of();
	private int key;

	EquipmentPage(MainScreen screen) {
		this.screen = screen;
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		int bottom = y + h;
		int cx = x;
		for (GearAdvisor.Activity a : GearAdvisor.Activity.values()) {
			if (cx + ui.font.width(a.label()) + 10 > x + w) {
				cx = x;
				y += 17;
			}
			cx = ui.chip("gear:" + a, a.label(), cx, y, a == activity, null, () -> {
				activity = a;
				scroll.reset();
			});
		}
		y += 18;
		int now = java.util.Objects.hash(v.revision, activity);
		if (now != key) {
			key = now;
			slots = new GearAdvisor(v.progress, v.profile, v.costs).advise(activity);
		}
		y = ui.wrap("Ranked by published base stats (" + String.join(", ", activity.stats().stream().sorted().map(Words::stat).toList()) + "). Abilities, set bonuses, enchantments and reforges are not included.", x + 1, y, w - 2, Theme.FAINT) + 3;
		if (v.profile.storage.isEmpty()) {
			y = ui.wrap("None of your items have been seen yet. Open your equipment, wardrobe, ender chest and backpacks on SkyBlock.", x + 1, y, w - 2, Theme.WARN) + 3;
		}
		y = suggested(v, x, y, w);
		screen.scrollArea(scroll, x, y, w, bottom - y);
		int top = ui.beginScroll(scroll, x, y, w, bottom - y);
		int cy = top;
		for (GearAdvisor.Slot s : slots) {
			cy = slot(v, s, x, cy, w - 5);
		}
		ui.endScroll(scroll, x, y, w, bottom - y, cy - top);
	}

	/** Gear named by the community guides for the current progress. */
	private int suggested(View v, int x, int y, int w) {
		Advice.GearStep best = null;
		for (Advice.GearStep g : v.progress.data().advice().gear()) {
			Status s = v.progress.of(g.obj());
			if (g.cat().equalsIgnoreCase(activity.name()) && s != null && s.known() && s.value() >= g.at() && (best == null || g.at() >= best.at())) {
				best = g;
			}
		}
		if (best == null) {
			return y;
		}
		String page = best.page();
		int end = screen.ui.wrap("The wiki guide suggests now: " + String.join(", ", best.items()) + ".", x + 1, y, w - 60, Theme.TEXT);
		screen.ui.button("gear:guide", "Guide", x + w - 48, y - 2, 42, 14, false, page, () -> screen.openWiki(page));
		return Math.max(end, y + 13) + 4;
	}

	private int slot(View v, GearAdvisor.Slot s, int x, int y, int w) {
		Ui ui = screen.ui;
		ui.text(s.slot(), x + 1, y + 3, Theme.TEXT);
		String have = s.owned() != null ? "You have " + s.owned().name() : s.seen() ? "None seen in the places you opened" : "Not synced";
		ui.textRight(ui.fit(have, w - 70), x + w - 2, y + 3, Theme.MUTED);
		y += 15;
		for (GearAdvisor.Option o : s.next()) {
			y = option(v, o, s, x, y, w);
		}
		if (s.goal() != null) {
			y = option(v, s.goal(), s, x, y, w);
		}
		return y + 5;
	}

	private int option(View v, GearAdvisor.Option o, GearAdvisor.Slot s, int x, int y, int w) {
		Ui ui = screen.ui;
		if (ui.visible(y, 24)) {
			Dataset d = v.progress.data();
			ItemInfo i = o.item();
			boolean hovered = ui.hit("item:" + s.slot() + i.id(), x, y, w, 23, i.name(), b -> screen.openWiki(i.name()));
			ui.panel(x, y, w, 23, hovered ? Theme.RAISED : Theme.PANEL);
			ui.g.item(Icons.of(i.id()), x + 5, y + 3);
			String cost = Words.cost(o.cost());
			int cw = ui.font.width(cost);
			ui.text(ui.fit(i.name(), w - cw - 40), x + 26, y + 3, i.rarity() == null ? Theme.TEXT : Theme.rarity(i.rarity()));
			ui.textRight(cost, x + w - 6, y + 3, Theme.MUTED);
			String line = o.missing().isEmpty() ? stats(i, 3) : (o.usable() ? "Check: " : "Needs ") + DetailPanel.join(d, o.missing());
			ui.text(ui.fit(line, w - 34), x + 26, y + 13, o.missing().isEmpty() ? Theme.FAINT : o.usable() ? Theme.WARN : Theme.BAD);
			if (hovered) {
				List<Component> tip = new ArrayList<>();
				tip.add(Component.literal(i.name()));
				tip.add(Component.literal(stats(i, 9)).withColor(Theme.MUTED));
				if (i.obtain() != null) {
					tip.add(Component.literal(ui.fit(i.obtain(), 240)).withColor(Theme.MUTED));
				}
				i.how().stream().limit(3).forEach(t -> tip.add(Component.literal(ui.fit(t, 240)).withColor(Theme.MUTED)));
				if (i.recipe() != null) {
					tip.add(Component.literal(i.recipe().verb()).withColor(Theme.MUTED));
					i.recipe().inputs().stream().limit(6).forEach(m -> tip.add(Component.literal("  " + Words.amount(m, d.itemName(m.id()))).withColor(Theme.FAINT)));
				}
				tip.add(Component.literal("Click to open the wiki page").withColor(Theme.FAINT));
				ui.tooltip(tip);
			}
		}
		return y + 25;
	}

	private String stats(ItemInfo i, int max) {
		return String.join(", ", i.stats().entrySet().stream().filter(e -> activity.stats().contains(e.getKey()) || max > 3 && !e.getKey().equals("weapon_ability_damage"))
				.sorted(Map.Entry.<String, Double>comparingByValue().reversed()).limit(max).map(e -> "+" + Fmt.whole(e.getValue()) + " " + Words.stat(e.getKey())).toList());
	}
}
