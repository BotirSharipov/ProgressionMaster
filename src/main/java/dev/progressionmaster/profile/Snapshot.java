package dev.progressionmaster.profile;

import java.util.Map;

/** Progress on one day, kept for the history chart. */
public record Snapshot(long day, int xp, Map<String, Integer> completedByCategory) {
}
