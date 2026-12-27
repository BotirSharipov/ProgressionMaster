package dev.progressionmaster.data;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One condition. Exactly one form is set: an objective reaching a value, a SkyBlock level, a profile mode, a list of
 * alternatives, or text the mod cannot check itself.
 */
public record Requirement(@Nullable String obj, double at, @Nullable List<Requirement> any, @Nullable Integer level,
		@Nullable String mode, @Nullable String text) {
	public static Requirement objective(String id, double at) {
		return new Requirement(id, at, null, null, null, null);
	}

	public static Requirement text(String text) {
		return new Requirement(null, 0, null, null, null, text);
	}

	public static Requirement anyOf(List<Requirement> options) {
		return new Requirement(null, 0, options, null, null, null);
	}
}
