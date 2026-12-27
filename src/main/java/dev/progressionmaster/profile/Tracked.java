package dev.progressionmaster.profile;

/**
 * A known value with its history.
 *
 * @param at      when it was last confirmed, in epoch milliseconds
 * @param minimum the real value may be higher, for example when only part of a menu was visible
 */
public record Tracked(double value, Origin origin, long at, boolean minimum) {
	public static final long STALE_AFTER = 7L * 24 * 3600 * 1000;

	public boolean stale(long now) {
		return now - at > STALE_AFTER;
	}
}
