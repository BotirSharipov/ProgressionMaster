package dev.progressionmaster.sync;

import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.engine.Status;
import java.util.ArrayList;
import java.util.List;

/** Tells the player which menus still hold something the mod does not know. */
public final class MenuChecklist {
	/**
	 * @param menu    where to click, starting at the SkyBlock Menu
	 * @param missing objectives that menu could fill
	 * @param total   objectives it covers
	 */
	public record Entry(String menu, int missing, int total) {
		public boolean done() {
			return missing == 0;
		}
	}

	private record Menu(String path, List<String> prefixes) {
	}

	private static final List<Menu> MENUS = List.of(new Menu("Your Skills", List.of("skill.")), new Menu("Collections", List.of("collection.", "boss.")), new Menu("Collections > Crafted Minions", List.of("minion.")),
			new Menu("SkyBlock Leveling > Ways to Level Up > Slaying", List.of("combat.dragon.", "combat.arachne", "slayer.zombie.boss", "slayer.spider.boss", "slayer.wolf.boss", "slayer.enderman.boss", "slayer.blaze.boss", "slayer.vampire.boss", "kuudra.")),
			new Menu("SkyBlock Leveling > Ways to Level Up > Essence Shop", List.of("essence.")), new Menu("SkyBlock Leveling > Ways to Level Up > Event", List.of("event.shop.", "event.spooky", "event.mining", "event.fishing", "event.cf_prestige", "event.mythic", "event.divine")),
			new Menu("SkyBlock Leveling > Ways to Level Up > Skill Related", List.of("mining.commissions", "mining.nucleus", "mining.fossils", "mining.corpses", "farming.anita", "garden.plots", "garden.greenhouse", "garden.dna", "fishing.hub", "fishing.ship", "foraging.tree_gifts")),
			new Menu("SkyBlock Leveling > Ways to Level Up > Miscellaneous", List.of("crimson.dojo", "quest.harp.", "shop.", "bank.personal", "foraging.starlyn", "foraging.beacon", "farming.export", "quest.relays")),
			new Menu("SkyBlock Leveling > Ways to Level Up > Story", List.of("chapter.", "quest.log.")), new Menu("Bestiary", List.of("bestiary.")), new Menu("Slayer", List.of("slayer.zombie", "slayer.spider", "slayer.wolf", "slayer.enderman", "slayer.blaze", "slayer.vampire")),
			new Menu("Your Museum, every category", List.of("museum.")), new Menu("Pets, every page", List.of("pet.")), new Menu("Accessory Bag, every page", List.of("accessory.")), new Menu("Heart of the Mountain", List.of("mining.hotm", "mining.potm", "mining.perk.")),
			new Menu("Heart of the Forest", List.of("foraging.hotf", "foraging.cotf", "foraging.perk.")), new Menu("Attribute Menu, every page", List.of("attribute.")), new Menu("Garden Desk", List.of("garden.level", "garden.milestone.", "garden.upgrade.")),
			new Menu("Dungeoneering", List.of("dungeon.catacombs", "dungeon.class.")), new Menu("Abiphone contacts", List.of("abiphone.")), new Menu("Odger: Trophy Fish", List.of("fishing.trophy.")));

	private MenuChecklist() {
	}

	public static List<Entry> of(Progress p) {
		List<Entry> out = new ArrayList<>();
		for (Menu m : MENUS) {
			int total = 0;
			int missing = 0;
			for (Status s : p.all()) {
				Objective o = s.objective();
				if (s.state() != State.NOT_APPLICABLE && !o.optional() && o.sumOf() == null && m.prefixes.stream().anyMatch(x -> o.id().startsWith(x))) {
					total++;
					missing += s.known() ? 0 : 1;
				}
			}
			if (total > 0) {
				out.add(new Entry(m.path, missing, total));
			}
		}
		return out;
	}
}
