package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Advice;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.engine.Estimate;
import dev.progressionmaster.engine.Evaluator;
import dev.progressionmaster.engine.GoalPlanner;
import dev.progressionmaster.price.PriceBook;
import dev.progressionmaster.price.PriceService;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.util.Fmt;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Budget, projected spending and money-making methods that fit the profile. */
final class EconomyPage implements Page {
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();

	EconomyPage(MainScreen screen) {
		this.screen = screen;
		screen.field("budget", "Coin budget", "e.g. 25m", 14, s -> {
		});
		screen.field("rate", "Your coins per hour", "e.g. 8m", 14, s -> {
		});
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		screen.scrollArea(scroll, x, y, w, h);
		int top = ui.beginScroll(scroll, x, y, w, h);
		int cw = w - 5;
		int cy = top;
		ui.card(x, cy, cw, 58);
		ui.text("Budget", x + 9, cy + 9, Theme.TEXT);
		double budget = v.profile.budget;
		double usable = v.profile.spendable();
		ui.text(budget >= 0 ? Fmt.compact(budget) + " coins" : v.profile.budgetShare <= 0 ? "Not set, recommendations ignore it" : usable < 0 ? "Purse and bank are not known yet" : Fmt.compact(usable) + " coins, " + Math.round(v.profile.budgetShare * 100) + "% of purse and bank", x + 9, cy + 21, Theme.MUTED);
		ui.button("budget:share", v.profile.budgetShare <= 0 ? "Use my coins" : Math.round(v.profile.budgetShare * 100) + "% of my coins", x + cw - 146, cy + 23, 140, 14, budget < 0 && v.profile.budgetShare > 0, "Takes a share of your purse and bank as the budget when no amount is set", () -> {
			double s = screen.app.profile().budgetShare;
			screen.app.setBudgetShare(s >= 1 ? 0 : s + 0.25);
		});
		screen.drawField("budget", x + cw - 146, cy + 6, 70);
		ui.button("budget:set", "Set", x + cw - 73, cy + 6, 30, 14, true, null, () -> {
			double b = Text.number(screen.fieldText("budget"));
			if (Double.isNaN(b) || b < 0) {
				screen.notice("Enter an amount such as 25m or 1200000");
			} else {
				screen.app.setBudget(b);
			}
		});
		ui.button("budget:clear", "Clear", x + cw - 40, cy + 6, 34, 14, false, null, () -> screen.app.setBudget(-1));
		Estimate total = null;
		for (GoalPlanner.Plan p : v.plans) {
			if (p.goal().completed == 0) {
				total = total == null ? p.cost() : total.plus(p.cost());
			}
		}
		ui.text(ui.fit(total == null ? "Add goals to see what they will cost" : "Your goals: " + Words.cost(total) + (total.unpriced().isEmpty() ? "" : ", " + total.unpriced().size() + (total.unpriced().size() == 1 ? " part" : " parts") + " without a price"), cw - 170), x + 9, cy + 34, Theme.MUTED);
		ui.text(ui.fit(prices(v), cw - 90), x + 9, cy + 45, Theme.FAINT);
		if (screen.app.config().prices) {
			ui.button("prices", "Refresh", x + cw - 52, cy + 39, 46, 14, false, "Bazaar and lowest auction prices",
					() -> screen.notice(screen.app.prices.refreshNow(System.currentTimeMillis(), screen.app.config().auctions) ? "Refreshing prices" : "Prices were checked a moment ago"));
		}
		cy += 66;

		ui.text("Ways to earn coins", x + 1, cy, Theme.TEXT);
		cy = ui.wrap("No profit is promised here: rates differ too much between players. Record your own coins per hour and the list sorts by it.", x + 1, cy + 11, cw - 2, Theme.FAINT) + 4;
		List<Advice.Money> l = new ArrayList<>(v.progress.data().advice().money());
		l.sort(Comparator.comparingInt((Advice.Money m) -> rank(v, m)).thenComparing(m -> -v.profile.moneyRates.getOrDefault(m.id(), 0.0)));
		screen.drawField("rate", x + cw - 100, cy, 94);
		ui.text("Type a rate, then press Record", x + 1, cy + 3, Theme.MUTED);
		cy += 19;
		for (Advice.Money m : l) {
			cy = method(v, m, total, x, cy, cw);
		}
		ui.endScroll(scroll, x, y, w, h, cy - top);
	}

	private String prices(View v) {
		if (!v.profile.mode.market()) {
			return v.profile.mode.label() + " profile: only NPC prices and materials are used";
		}
		if (!screen.app.config().prices) {
			return "Market prices are turned off in Settings";
		}
		PriceBook b = screen.app.prices.book();
		long now = System.currentTimeMillis();
		String bazaar = b.bazaarAt() == 0 ? "not loaded" : Fmt.ago(now - b.bazaarAt());
		String bin = screen.app.config().auctions == PriceService.AuctionSource.OFF ? "off" : b.lowestBinAt() == 0 ? "not loaded" : Fmt.ago(now - b.lowestBinAt());
		return (screen.app.prices.error() == null ? "" : screen.app.prices.error() + ". ") + "Bazaar " + bazaar + ", auctions " + bin;
	}

	private static int rank(View v, Advice.Money m) {
		if (m.market() && v.profile.mode == GameMode.STRANDED) {
			return 3;
		}
		int worst = 0;
		for (Requirement r : m.req()) {
			Evaluator.Check c = Evaluator.check(r, v.progress, v.profile);
			worst = Math.max(worst, c == Evaluator.Check.MET ? 0 : c == Evaluator.Check.UNKNOWN ? 1 : 2);
		}
		return worst;
	}

	private int method(View v, Advice.Money m, Estimate goals, int x, int y, int w) {
		Ui ui = screen.ui;
		int rank = rank(v, m);
		Double rate = v.profile.moneyRates.get(m.id());
		int color = dev.progressionmaster.data.Category.of(m.cat()).color();
		int textW = w - 80;
		int lines = ui.font.split(net.minecraft.network.chat.Component.literal(m.text()), textW).size();
		int h = 22 + lines * 10 + (rate != null ? 10 : 0);
		ui.panel(x, y, w, h, Theme.PANEL);
		ui.g.fill(x, y + 4, x + 2, y + h - 4, rank == 0 ? color : Theme.LINE);
		ui.text(m.name(), x + 9, y + 5, rank >= 2 ? Theme.FAINT : Theme.TEXT);
		String state = rank == 0 ? "" : (rank == 1 ? "Check: " : "Needs ") + DetailPanel.join(v.progress.data(), m.req());
		ui.text(ui.fit(state, textW - ui.font.width(m.name()) - 6), x + 15 + ui.font.width(m.name()), y + 5, rank == 1 ? Theme.WARN : Theme.BAD);
		int ty = ui.wrap(m.text(), x + 9, y + 16, textW, Theme.MUTED);
		if (rate != null) {
			ui.text(Fmt.compact(rate) + " per hour recorded" + (goals != null && goals.complete() && goals.coins() > 0 ? ", " + Fmt.duration(goals.coins() / rate) + " for your goals" : ""), x + 9, ty, Theme.DONE);
		}
		ui.button("rate:" + m.id(), rate == null ? "Record" : "Update", x + w - 62, y + 4, 56, 14, false, "Save the rate you typed for this method. Enter 0 to remove it.", () -> {
			double r = Text.number(screen.fieldText("rate"));
			if (Double.isNaN(r)) {
				screen.notice("Type your coins per hour first, for example 8m");
			} else if (screen.app.profiles.hasProfile()) {
				screen.app.setMoneyRate(m.id(), r);
			}
		});
		return y + h + 3;
	}
}
