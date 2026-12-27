package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.engine.Evaluator;
import dev.progressionmaster.search.SearchIndex;
import java.util.ArrayList;
import java.util.List;

/** Results for the search field in the header. */
final class SearchPage implements Page {
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private String query = "";
	private List<SearchIndex.Hit> hits = List.of();

	SearchPage(MainScreen screen) {
		this.screen = screen;
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		String now = screen.fieldText("search");
		if (!now.equals(query)) {
			query = now;
			hits = screen.app.search.find(now, 200);
			scroll.reset();
		}
		if (hits.isEmpty()) {
			ui.wrap(now.isBlank() ? "Search for objectives, items, bosses, contacts, shards, places or SkyBlock item ids." : "Nothing found for \"" + now + "\". Try fewer letters or an item id.", x + 2, y + 4, w - 4, Theme.MUTED);
			return;
		}
		ui.text(hits.size() == 200 ? "First 200 results" : hits.size() + (hits.size() == 1 ? " result" : " results"), x + 1, y, Theme.FAINT);
		y += 13;
		h -= 13;
		screen.scrollArea(scroll, x, y, w, h);
		int top = ui.beginScroll(scroll, x, y, w, h);
		int row = ObjectiveList.ROW;
		int first = Math.max(0, (y - top) / row);
		for (int i = first; i < Math.min(hits.size(), first + h / row + 2); i++) {
			SearchIndex.Hit hit = hits.get(i);
			if (hit.objective() != null) {
				ObjectiveList.row(v, screen, v.progress.of(hit.objective()), "search", x, top + i * row, w - 5);
			} else if (hit.item() != null) {
				item(v, hit.item(), x, top + i * row, w - 5);
			}
		}
		ui.endScroll(scroll, x, y, w, h, hits.size() * row);
	}

	private void item(View v, ItemInfo i, int x, int y, int w) {
		Ui ui = screen.ui;
		boolean hovered = ui.hit("search:item:" + i.id(), x, y, w, ObjectiveList.ROW - 2, i.name(), b -> screen.openWiki(i.name()));
		ui.panel(x, y, w, ObjectiveList.ROW - 2, hovered ? Theme.RAISED : Theme.PANEL);
		ui.g.item(Icons.of(i.id()), x + 5, y + 3);
		ui.text(ui.fit(i.name(), w - 120), x + 26, y + 3, i.rarity() == null ? Theme.TEXT : Theme.rarity(i.rarity()));
		List<Requirement> missing = new ArrayList<>();
		for (Requirement r : i.useRequirements()) {
			if (Evaluator.check(r, v.progress, v.profile) != Evaluator.Check.MET) {
				missing.add(r);
			}
		}
		String kind = i.category() == null ? "Item" : Words.stat(i.category().toLowerCase(java.util.Locale.ROOT));
		ui.text(ui.fit(kind + (missing.isEmpty() ? "" : ", needs " + DetailPanel.join(v.progress.data(), missing)), w - 90), x + 26, y + 12, Theme.FAINT);
		ui.textRight(v.profile.owns(i.id()) ? "Owned" : "Wiki", x + w - 7, y + 7, v.profile.owns(i.id()) ? Theme.DONE : Theme.FAINT);
	}
}
