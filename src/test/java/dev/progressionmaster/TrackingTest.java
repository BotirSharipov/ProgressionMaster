package dev.progressionmaster;

import static dev.progressionmaster.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.track.MenuParser;
import dev.progressionmaster.track.MenuSnapshot;
import dev.progressionmaster.track.Reading;
import dev.progressionmaster.track.TextParser;
import dev.progressionmaster.track.Tracker;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Menu text follows the wiki's menu captures and the patterns maintained in SkyHanni-REPO. */
class TrackingTest {
	private final MenuParser menus = new MenuParser(DATA);
	private final TextParser text = new TextParser(DATA);
	private final Tracker tracker = new Tracker(DATA);
	private final ProfileData p = empty(GameMode.CLASSIC);

	private Tracker.Change open(MenuSnapshot m) {
		return tracker.apply(p, menus.parse(m), Origin.MENU, NOW);
	}

	private double value(String id) {
		assertNotNull(p.value(id), id + " was not read");
		return p.value(id).value();
	}

	@Test
	void taskMenuGivesXpAndSubTasks() {
		open(menu("Tasks \u279c Slaying",
				slot(24, "Slay Dragons", "7 Tasks", "", "\u2714 Slay Superior Dragon", "\u2716 Slay Old Dragon", "", "Total Progress: 25%", "---- 50/200 XP"),
				slot(30, "Defeat Slayers", "6 Tasks", "\u2714 Defeat Revenant Horror (5/5)", "\u2716 Defeat Sven Packmaster (3/5)", "Total Progress: 26%", "325/1,200 XP"),
				slot(31, "Defeat Kuudra", "Total Progress: 20%", "60/300 XP")));
		assertEquals(50, p.taskXp.get("slay_dragons").earned());
		assertEquals(1, value("combat.dragon.superior"));
		assertEquals(0, value("combat.dragon.old"));
		assertNull(p.value("combat.dragon.wise"), "an unlisted dragon stays unknown");
		assertEquals(5, value("slayer.zombie.boss"));
		assertEquals(3, value("slayer.wolf.boss"));
		assertEquals(2, value("kuudra.tiers"), "60 XP are exactly the first two tiers");
	}

	@Test
	void essenceTaskCountsItsMarks() {
		open(menu("Essence Shop \u279c Dragon Essence Shop",
				slot(20, "One Punch", "5 Tasks", "\u2714 One Punch 1", "\u2714 One Punch 2", "\u2716 One Punch 3", "\u2716 One Punch 4", "\u2716 One Punch 5", "Total Progress: 21%", "4/19 XP")));
		assertEquals(2, value("essence.dragon.flat_damage_vs_ender"));
	}

	@Test
	void accessoryBagTaskHasNoMaximum() {
		open(menu("Tasks \u279c Core", slot(23, "Accessory Bag", "XP Task", "XP Gained from Task: 1,204 XP")));
		assertEquals(1204, p.taskXp.get("accessory_bag").earned());
		assertEquals(2304, evaluate(p).tasks().get("accessory_bag").max());
	}

	@Test
	void formattingCodesAndGlyphsDoNotMatter() {
		open(menu("\u00a78Your\u00a7r Skills", slot(19, "\u00a7aFarming \u00a7aXXIV", "Progress to Level XXV: 10%")));
		assertEquals(24.1, value("skill.farming"), 1e-9);
		open(menu("Your Skills", slot(19, "Farming XXIV", "Progress to Level XXV: 45.5%", "----- 1,234/5,000"), slot(20, "Combat 60", "Max Skill level reached!"),
				slot(21, "Taming", "Progress to Level I: 0%", "0/50")));
		assertEquals(24.455, value("skill.farming"), 1e-9);
		assertEquals(60, value("skill.combat"));
		assertEquals(0, value("skill.taming"));
	}

	@Test
	void collectionsReadCoopTotals() {
		open(menu("Farming Collections", slot(10, "Wheat IX", "Progress to Wheat X: 43.2%", "--- 43,210/100k", "Co-op Contributions:", "[MVP+] Someone: 12,000"),
				slot(11, "Potato XI", "Total Collected: 512,345"), slot(12, "Carrot", "Find this item to add it to your collection!")));
		assertEquals(43_210, value("collection.wheat"));
		assertEquals(512_345, value("collection.potato"));
		assertNull(p.value("collection.carrot"));
		assertTrue(p.coop);
	}

	@Test
	void bestiaryUsesTheAreaToTellFamiliesApart() {
		var same = DATA.in(dev.progressionmaster.data.Category.BESTIARY).stream().collect(java.util.stream.Collectors.groupingBy(o -> o.name())).values().stream()
				.filter(l -> l.size() > 1 && !l.getFirst().sub().equals(l.get(1).sub())).findFirst().orElseThrow();
		String area = same.get(1).sub().replaceFirst("^.*: ", "");
		open(menu("Bestiary", slot(10, same.getFirst().name() + " IV", "Kills: 55")));
		assertNull(p.value(same.getFirst().id()), "ambiguous without the area");
		open(menu("Bestiary \u279c " + area, slot(10, same.getFirst().name() + " IV", "Kills: 1,055", "Deaths: 2")));
		assertEquals(1055, value(same.get(1).id()));
	}

	/** Layout as documented by SkyHanni's CompactBestiaryChatMessage: a border, a title alone on its line, then the family. */
	private void bestiaryMessage(TextParser text, String family) {
		for (String s : java.util.List.of("\u00a73\u00a7l\u25ac\u25ac\u25ac\u25ac", "\u00a7f                \u00a76\u00a7lBESTIARY", family, "", "\u00a7f     Some reward 5", "\u00a73\u00a7l\u25ac\u25ac\u25ac\u25ac")) {
			tracker.apply(p, text.chat(s), Origin.CHAT, NOW);
		}
	}

	@Test
	void bestiaryLevelUpsSpreadOverSeveralLinesAreRead() {
		TextParser text = new TextParser(DATA);
		bestiaryMessage(text, "\u00a7f          \u00a72Zealot \u00a78XI\u27a1\u00a7eXII");
		assertEquals(120, value("bestiary.combat_3.zealot"));
		assertTrue(p.value("bestiary.combat_3.zealot").minimum(), "the kills since then are not known");
		bestiaryMessage(text, "Zealot 12\u27a113");
		assertEquals(200, value("bestiary.combat_3.zealot"));
		assertTrue(text.chat("Zealot 20").isEmpty(), "the block has ended");
		text.chat("BESTIARY");
		assertTrue(text.chat("[MVP+] Someone: Zealot 20").isEmpty());
	}

	@Test
	void bestiaryLevelUpsUseTheIslandForSharedNames() {
		TextParser text = new TextParser(DATA);
		bestiaryMessage(text, "Enderman IV\u27a1V");
		assertNull(p.value("bestiary.dynamic.enderman"), "ambiguous without the island");
		text.tab("Area: The End", new dev.progressionmaster.track.Reading());
		bestiaryMessage(text, "Enderman IV\u27a1V");
		assertNull(p.value("bestiary.dynamic.enderman"));
		assertNotNull(p.value("bestiary.combat_3.enderman"));
	}

	@Test
	void slayerMenuReadsLevelAndExperience() {
		open(menu("Slayer", slot(10, "Revenant Horror", "Zombie Slayer: LVL 3", "Progress to LVL 4: 25%", "400/1,000")));
		assertEquals(3 + (400 - 200) / 800.0, value("slayer.zombie"), 1e-9);
	}

	@Test
	void craftedMinionsCountTheUnbrokenRun() {
		open(menu("Crafted Minions", slot(10, "Wheat Minion", "\u2714 Tier I", "\u2714 Tier II", "\u2716 Tier III", "\u2714 Tier IV")));
		assertEquals(2, value("minion.wheat"));
	}

	@Test
	void museumIgnoresOtherPlayers() {
		MenuSnapshot page = menu("Museum \u279c Combat",
				item(10, "gray_dye", null, "Rogue Sword", "Click on this item in your inventory to", "add it to your Museum!"),
				item(11, "iron_sword", "UNDEAD_SWORD", "Legendary Undead Sword"));
		open(menu("Someone's Museum"));
		open(page);
		assertTrue(p.values.isEmpty());
		open(menu("Your Museum"));
		open(page);
		assertEquals(0, value("museum.rogue_sword"));
		assertEquals(1, value("museum.undead_sword"));
	}

	@Test
	void absentPetsAreOnlyMissingAfterEveryPage() {
		open(menu("(1/2) Pets", pet(10, "BEE", "LEGENDARY", "[Lvl 100] Bee")));
		assertEquals(DATA.objective("pet.bee").max() > 6 ? 5 : 6, value("pet.bee"));
		assertNull(p.value("pet.rock"));
		open(menu("(2/2) Pets", pet(10, "ENDERMAN", "EPIC", "[Lvl 12] Enderman")));
		assertEquals(0, value("pet.rock"));
		assertEquals(4, value("pet.enderman"));
	}

	@Test
	void filteredPetMenuProvesNothingMissing() {
		open(menu("Pets: \"bee\"", pet(10, "BEE", "RARE", "[Lvl 1] Bee")));
		assertEquals(3, value("pet.bee"));
		assertNull(p.value("pet.rock"));
	}

	@Test
	void accessoryLineKeepsTheHighestTier() {
		var o = DATA.in(dev.progressionmaster.data.Category.ACCESSORIES).stream().filter(x -> x.items().size() >= 3 && x.id().startsWith("accessory.")).findFirst().orElseThrow();
		tracker.items(p, "Inventory", Set.of(o.items().get(1)), NOW);
		assertEquals(2, value(o.id()));
		assertTrue(p.value(o.id()).minimum());
		open(menu("Accessory Bag", item(0, "player_head", o.items().get(0), "x"), item(1, "player_head", o.items().get(2), "y")));
		assertEquals(3, value(o.id()));
		assertFalse(p.value(o.id()).minimum());
	}

	@Test
	void skillTreeSeparatesBalanceFromLifetimePowder() {
		open(menu("Heart of the Mountain", slot(4, "Heart of the Mountain", "Mithril Powder: 123,456", "Token of the Mountain: 2"), slot(8, "Tier 5", "UNLOCKED"), slot(17, "Tier 6", "LOCKED"),
				slot(22, "Mining Speed", "Level 34/50"), slot(23, "Core of the Mountain", "Level 3/10"), slot(24, "Sky Mall", "Requires 1 Token of the Mountain!")));
		assertEquals(5, value("mining.hotm"));
		assertEquals(3, value("mining.potm"));
		assertEquals(34, value("mining.perk.mining_speed"));
		assertEquals(123_456, p.balances.get("Mithril Powder").value());
		assertNull(p.value("mining.powder.mithril"));
	}

	@Test
	void huntingBoxReadsShardsAndAttributes() {
		open(menu("Hunting Box", slot(10, "Grove Shard", "Nature Elemental VI (C1)", "Owned: 12 Shards", "Syphon 4 shards to level up!")));
		assertEquals(6, value("attribute.c1"));
		assertEquals(12, p.shards.get("SHARD_GROVE"));
	}

	@Test
	void unexpectedLayoutsAreIgnored() {
		open(menu("Your Skills", slot(19, "Farming", "Something entirely new"), slot(20, "", ""), slot(21, "Combat LXXXXX", "Progress to Level ?: lots")));
		open(menu("Tasks \u279c Core", slot(1, "Bank Upgrades", "Total Progress: ?", "many/some XP")));
		open(menu("Farming Collections", slot(1, "Wheat IX", "Progress to Wheat X: 4%", "abc/def")));
		assertEquals(Set.of("collection.wheat"), p.values.keySet());
		assertTrue(p.value("collection.wheat").minimum(), "the title still proves tier IX");
	}

	@Test
	void chatIsAnchoredAgainstPlayers() {
		assertTrue(text.chat("[MVP+] Someone: SKILL LEVEL UP Combat 59\u279c60").isEmpty());
		assertTrue(text.chat("Party > Someone: You are playing on profile: Mango").isEmpty());
		tracker.apply(p, text.chat("\u00a7r  \u00a7b\u00a7lSKILL LEVEL UP \u00a73Combat \u00a7823\u279c\u00a7324"), Origin.CHAT, NOW);
		tracker.apply(p, text.chat("COLLECTION LEVEL UP Wheat IV\u279cV"), Origin.CHAT, NOW);
		tracker.apply(p, text.chat("LVL UP! \u279c Zombie Slayer LVL 5!"), Origin.CHAT, NOW);
		assertEquals(24, value("skill.combat"));
		assertEquals(1000, value("collection.wheat"));
		assertEquals(5, value("slayer.zombie"));
		Reading r = text.chat("You are playing on profile: Mango (Co-op)");
		assertEquals("Mango", r.profile);
		assertTrue(r.coop);
	}

	@Test
	void trophyRaritiesNeedTheLowerOnes() {
		tracker.apply(p, text.chat("TROPHY FISH! You caught Blobfish DIAMOND!"), Origin.CHAT, NOW);
		assertNull(p.value("fishing.trophy.blobfish"));
		tracker.apply(p, text.chat("TROPHY FISH! You caught Blobfish BRONZE!"), Origin.CHAT, NOW);
		tracker.apply(p, text.chat("TROPHY FISH! You caught Blobfish SILVER!"), Origin.CHAT, NOW);
		assertEquals(2, value("fishing.trophy.blobfish"));
	}

	@Test
	void actionBarXpCountsOnceAndRollsOver() {
		p.skyblockXp = 1290;
		Reading r = text.actionBar("\u00a7c100/100\u2764   \u00a7b+5 SkyBlock XP \u00a77(Combat Level)\u00a7b (95/100)");
		assertEquals(5, tracker.apply(p, r, Origin.DISPLAY, NOW).xpGained());
		assertEquals(0, tracker.apply(p, r, Origin.DISPLAY, NOW).xpGained());
		tracker.apply(p, text.actionBar("+10 SkyBlock XP (Museum) (5/100)"), Origin.DISPLAY, NOW);
		assertEquals(1305, p.skyblockXp);
		assertEquals(15, tracker.sessionXp());
	}

	@Test
	void tabListGivesProfileModeAreaAndLevel() {
		Reading r = new Reading();
		for (String l : new String[] {"Profile: Mango \u2672", "Area: Dwarven Mines", " SB Level: [287] 26/100 XP", " Farming 32: 45.3%"}) {
			text.tab(l, r);
		}
		assertEquals(GameMode.IRONMAN, r.mode);
		tracker.apply(p, r, Origin.DISPLAY, NOW);
		assertEquals(28_726, p.skyblockXp);
		assertEquals(1, value("area.dwarven_mines"));
		assertEquals(32.453, value("skill.farming"), 1e-9);
	}

	@Test
	void mirroredProfileNameMarksTheRift() {
		assertTrue(TextParser.mirrored(java.util.List.of("Info", " Profile: iwiK")));
		assertTrue(TextParser.mirrored(java.util.List.of("Profile: iwiK \u2672")));
		assertFalse(TextParser.mirrored(java.util.List.of("Profile: Kiwi", "Area: Hub")));
		assertFalse(TextParser.mirrored(java.util.List.of("Area: Hub")));
	}

	@Test
	void misreadingCannotUndoProgressButManualEntriesCanBeCorrected() {
		set(p, "skill.combat", 40);
		Reading low = new Reading();
		low.set("skill.combat", 4);
		tracker.apply(p, low, Origin.MENU, NOW);
		assertEquals(40, value("skill.combat"));
		tracker.setManually(p, DATA.objective("skill.combat"), 50, NOW);
		tracker.apply(p, low, Origin.MENU, NOW);
		assertEquals(4, value("skill.combat"));
		assertEquals(Origin.MENU, p.value("skill.combat").origin());
	}

	@Test
	void milestonesAreReportedOnlyForRealGains() {
		Reading r = new Reading();
		r.set("collection.wheat", 900);
		assertTrue(tracker.apply(p, r, Origin.MENU, NOW).milestones().isEmpty(), "a first sync is not an achievement");
		Reading more = new Reading();
		more.set("collection.wheat", 1000);
		var m = tracker.apply(p, more, Origin.MENU, NOW + 1000).milestones();
		assertEquals(1, m.size());
		assertEquals(4, m.getFirst().xp());
	}

	@Test
	void paceIgnoresBreaks() {
		long t = NOW;
		for (int i = 0; i <= 10; i++) {
			Reading r = new Reading();
			r.set("collection.wheat", 1000 + i * 100);
			tracker.apply(p, r, Origin.MENU, t);
			t += i == 5 ? 3 * 3_600_000L : 60_000;
		}
		assertEquals(6000, p.rates.get("collection.wheat").perHour(), 700);
	}
}
