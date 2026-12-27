package dev.progressionmaster.track;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** Plain copy of a menu the player opened. All text is already cleaned. */
public record MenuSnapshot(String title, List<Slot> slots) {
	/**
	 * @param item  vanilla item path, for example "gray_dye"
	 * @param id    SkyBlock item id, or null
	 * @param pet   pet type and rarity when the item is a pet
	 */
	public record Slot(int index, String item, @Nullable String id, @Nullable Pet pet, String name, List<String> lore) {
	}

	public record Pet(String type, String rarity) {
	}
}
