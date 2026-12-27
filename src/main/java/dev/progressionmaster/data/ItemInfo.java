package dev.progressionmaster.data;

import com.google.gson.annotations.SerializedName;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Facts about a SkyBlock item. Field names are short because thousands of these are bundled. */
public final class ItemInfo {
	public record Icon(String item, @Nullable String model, @Nullable String skin, @Nullable Integer color) {
	}

	/** @param type "crafting", "forge" or "prestige" */
	public record Recipe(String type, int count, List<Ingredient> inputs, int seconds) {
		public String verb() {
			return switch (type) {
				case "forge" -> "Forge";
				case "prestige" -> "Prestige the previous tier";
				default -> "Craft";
			};
		}
	}

	@SerializedName("n") String name = "";
	@SerializedName("t") @Nullable String rarity;
	@SerializedName("c") @Nullable String category;
	@SerializedName("i") @Nullable Icon icon;
	@SerializedName("s") @Nullable Map<String, Double> stats;
	@SerializedName("r") @Nullable List<Requirement> useRequirements;
	@SerializedName("cr") @Nullable Requirement craftRequirement;
	@SerializedName("rec") @Nullable Recipe recipe;
	@SerializedName("u") @Nullable List<List<Ingredient>> stars;
	@SerializedName("how") @Nullable List<String> how;
	@SerializedName("ob") @Nullable String obtain;
	@SerializedName("npc") @Nullable Double npcPrice;
	@SerializedName("g") int gemSlots;
	@SerializedName("d") int dungeon;
	@SerializedName("sb") @Nullable String soulbound;
	@SerializedName("o") @Nullable String origin;
	transient String id = "";

	public String id() {
		return id;
	}

	public String name() {
		return name;
	}

	public @Nullable String rarity() {
		return rarity;
	}

	public @Nullable String category() {
		return category;
	}

	public @Nullable Icon icon() {
		return icon;
	}

	public Map<String, Double> stats() {
		return stats == null ? Map.of() : stats;
	}

	public double stat(String key) {
		return stats().getOrDefault(key, 0.0);
	}

	public List<Requirement> useRequirements() {
		return useRequirements == null ? List.of() : useRequirements;
	}

	public @Nullable Requirement craftRequirement() {
		return craftRequirement;
	}

	public @Nullable Recipe recipe() {
		return recipe;
	}

	/** Essence and items needed per star. */
	public List<List<Ingredient>> stars() {
		return stars == null ? List.of() : stars;
	}

	public List<String> how() {
		return how == null ? List.of() : how;
	}

	public @Nullable String obtain() {
		return obtain;
	}

	public @Nullable Double npcPrice() {
		return npcPrice;
	}

	public int gemSlots() {
		return gemSlots;
	}

	public boolean dungeon() {
		return dungeon != 0;
	}

	public @Nullable String soulbound() {
		return soulbound;
	}

	public boolean rift() {
		return "RIFT".equals(origin);
	}
}
