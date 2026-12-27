package dev.progressionmaster.data;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** A stage of the official SkyBlock Guide. */
public record GuideStage(String id, String name, String phase, String desc, List<Entry> entries) {
	/** @param refs objectives and the value they must reach; empty when the mod can only show the text */
	public record Entry(String name, String kind, int xp, List<Ref> refs, @Nullable String text, @Nullable List<String> other) {
	}

	public record Ref(String obj, double at) {
	}
}
