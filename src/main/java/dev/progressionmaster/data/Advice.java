package dev.progressionmaster.data;

import java.util.List;

/** ProgressionMaster's own recommendations, each with the wiki page it was summarised from. */
public record Advice(List<Tip> advice, List<Money> money, List<GearStep> gear) {
	public record Tip(String obj, double from, double to, String text, String page) {
	}

	public record Money(String id, String name, String text, String page, List<Requirement> req, boolean market, String cat) {
	}

	/** Equipment that becomes sensible once an objective reaches a value. */
	public record GearStep(String cat, String obj, double at, List<String> items, String page) {
	}
}
