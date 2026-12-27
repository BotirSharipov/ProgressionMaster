package dev.progressionmaster.data;

import org.jspecify.annotations.Nullable;

/** A repeatable task. Daily tasks reset at midnight Eastern Time, the others after their cooldown. */
public record Recurring(String id, String name, double hours, boolean daily, int count, String cat, @Nullable String note, String wiki) {
}
