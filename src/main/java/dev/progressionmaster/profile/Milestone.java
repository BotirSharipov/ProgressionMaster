package dev.progressionmaster.profile;

/** Something that was completed while the mod was watching. */
public record Milestone(long at, String objective, String text, int xp) {
}
