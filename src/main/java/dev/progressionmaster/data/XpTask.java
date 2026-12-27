package dev.progressionmaster.data;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** A line in the game's "Ways to Level Up" menu with its published XP cap. */
public record XpTask(String id, String name, String group, int cap, @Nullable List<String> menu, @Nullable String note) {
}
