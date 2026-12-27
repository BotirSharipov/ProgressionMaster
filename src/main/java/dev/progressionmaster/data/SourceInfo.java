package dev.progressionmaster.data;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public record SourceInfo(String id, String name, String url, String retrieved, String version, List<String> categories, String license,
		String attribution, String verification, @Nullable Map<String, Long> revisions) {
}
