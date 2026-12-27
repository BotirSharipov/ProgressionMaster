package dev.progressionmaster.engine;

/** The player's sliders, each from 0 (ignore) to 2 (twice as important). */
public record Weights(double xp, double cost, double close, double unlock, double stats) {
	public static final Weights DEFAULT = new Weights(1, 1, 1, 1, 1);
}
