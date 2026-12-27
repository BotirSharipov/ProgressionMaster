package dev.progressionmaster.data;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** @param at value of the objective at which this tier is reached */
public record Tier(double at, int xp, @Nullable String label, @Nullable List<String> rewards, @Nullable List<Requirement> req,
		@Nullable Cost cost) {
}
