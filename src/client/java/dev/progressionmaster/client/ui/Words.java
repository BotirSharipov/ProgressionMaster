package dev.progressionmaster.client.ui;

import dev.progressionmaster.data.Ingredient;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.engine.Estimate;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.util.Fmt;

/** Short phrases used on several pages. */
final class Words {
	private Words() {
	}

	/** "Tier VII next, 1,250 of 2,500 collected" and similar. */
	static String progress(Status s) {
		Objective o = s.objective();
		if (!s.known()) {
			return s.state().label();
		}
		Tier next = s.next();
		if (next == null) {
			return "Completed";
		}
		if (o.single() && o.max() <= 1) {
			return s.state().label();
		}
		String unit = o.unit().isEmpty() ? "" : " " + o.unit();
		return switch (o.type()) {
			case COUNTER -> Fmt.compact(s.value()) + " of " + Fmt.compact(next.at()) + unit;
			case LEVEL -> "Level " + (int) s.value() + " of " + (int) o.max();
			default -> s.reached() == 0 ? "None of " + o.tiers().size() + unit(unit, o.tiers().size()) : o.tierName(s.reached() - 1) + ", next " + o.tierName(s.reached());
		};
	}

	private static String unit(String unit, int n) {
		return unit.isEmpty() || unit.endsWith("s") || n == 1 ? unit : unit + "s";
	}

	static String cost(Estimate e) {
		if (e.complete()) {
			return e.coins() == 0 ? "Free" : Fmt.compact(e.coins()) + " coins";
		}
		if (e.partial()) {
			return "At least " + Fmt.compact(e.coins()) + " coins";
		}
		return e.other().isEmpty() ? "Cost unknown" : String.join(", ", e.other());
	}

	static String amount(Ingredient i, String name) {
		return Fmt.whole(i.amount()) + "x " + name;
	}

	static String stat(String key) {
		StringBuilder out = new StringBuilder();
		for (String w : key.split("_")) {
			out.append(out.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
		}
		return out.toString().replace("Walk Speed", "Speed").replace("Critical", "Crit");
	}
}
