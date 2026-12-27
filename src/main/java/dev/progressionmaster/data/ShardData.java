package dev.progressionmaster.data;

import java.util.List;
import java.util.Map;

/** Attribute shards and their fusion recipes. */
public record ShardData(Map<String, Shard> shards, Map<String, List<Fusion>> fusions) {
	public record Shard(String id, String name, String internalId, String rarity, String category, List<String> families, int fuseAmount) {
	}

	/** Two inputs, each consumed at its own fuse amount, producing {@code output} shards. */
	public record Fusion(String first, String second, int output) {
	}
}
