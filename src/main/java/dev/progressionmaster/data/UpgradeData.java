package dev.progressionmaster.data;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * What can be applied to items.
 *
 * @param gems       gemstone id to the stat a Fine one gives per rarity
 * @param enchants   item category to the enchantments that fit it
 * @param exclusive  groups of enchantments of which an item can hold only one
 * @param maxEnchant highest level sold on the Bazaar
 * @param bookWeapon stats of one Hot or Fuming Potato Book on a weapon
 * @param bookArmor  the same on armour
 * @param star       share of the stats added per star
 * @param starDungeon the same for dungeon items in the Catacombs
 */
public record UpgradeData(List<Reforge> reforges, Map<String, Gem> gems, Map<String, List<String>> enchants, List<List<String>> exclusive, Map<String, Integer> maxEnchant,
		Map<String, Double> bookWeapon, Map<String, Double> bookArmor, double star, double starDungeon) {
	/**
	 * @param types   item categories such as ARMOR, EQUIPMENT or SWORD
	 * @param stats   stats per rarity
	 * @param stone   reforge stone, or null for basic reforges, which the Blacksmith rolls at random
	 * @param cost    coins to apply the stone per rarity
	 * @param ability the reforge also has an effect that is not a stat
	 */
	public record Reforge(String id, String name, List<String> types, Map<String, Map<String, Double>> stats, @Nullable String stone, @Nullable String stoneName, @Nullable Map<String, Double> cost, @Nullable Boolean ability) {
	}

	public record Gem(String stat, Map<String, Double> fine) {
	}
}
