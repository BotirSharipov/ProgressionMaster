package dev.progressionmaster.profile;

import java.util.Locale;

public enum GameMode {
	CLASSIC("Classic", true), IRONMAN("Ironman", false), STRANDED("Stranded", false), BINGO("Bingo", false);

	private final String label;
	private final boolean market;

	GameMode(String label, boolean market) {
		this.label = label;
		this.market = market;
	}

	public String label() {
		return label;
	}

	/** Whether the profile can buy from other players. */
	public boolean market() {
		return market;
	}

	public String id() {
		return name().toLowerCase(Locale.ROOT);
	}
}
