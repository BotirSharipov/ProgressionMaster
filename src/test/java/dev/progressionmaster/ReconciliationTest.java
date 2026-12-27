package dev.progressionmaster;

import static dev.progressionmaster.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.data.Objective;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.track.MenuCapture;
import dev.progressionmaster.track.MenuParser;
import dev.progressionmaster.track.MenuSnapshot;
import dev.progressionmaster.track.Reading;
import dev.progressionmaster.track.TextParser;
import dev.progressionmaster.track.Tracker;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Which of two observations wins. */
class ReconciliationTest {
	private final Tracker tracker = new Tracker(DATA);
	private final ProfileData p = empty(GameMode.CLASSIC);

	private Tracker.Change see(String id, double value, Origin from, long at) {
		Reading r = new Reading();
		r.set(id, value);
		return tracker.apply(p, r, from, at);
	}

	private double value(String id) {
		return p.value(id).value();
	}

	@Test
	void resettableValuesFollowTheLatestObservation() {
		see("mining.perk.mining_speed", 40, Origin.MENU, NOW);
		see("mining.perk.mining_speed", 0, Origin.MENU, NOW + 1);
		assertEquals(0, value("mining.perk.mining_speed"), "the tree was reset");
		see("mining.perk.mining_speed", 40, Origin.API, NOW);
		assertEquals(0, value("mining.perk.mining_speed"), "the import is older");
		see("mining.perk.mining_speed", 45, Origin.API, NOW + 2);
		assertEquals(45, value("mining.perk.mining_speed"));
	}

	@Test
	void permanentProgressOnlyFallsAfterTheMenuShowsItTwice() {
		see("collection.wheat", 5000, Origin.MENU, NOW);
		see("collection.wheat", 500, Origin.MENU, NOW + 1000);
		assertEquals(5000, value("collection.wheat"), "one odd reading");
		see("collection.wheat", 500, Origin.MENU, NOW + 2000);
		assertEquals(5000, value("collection.wheat"), "the same menu a second later proves nothing");
		see("collection.wheat", 510, Origin.MENU, NOW + 120_000);
		assertEquals(510, value("collection.wheat"));
	}

	@Test
	void aLowerImportIsAConflictNotACorrection() {
		see("collection.wheat", 5000, Origin.MENU, NOW);
		see("collection.wheat", 4000, Origin.API, NOW + 1000);
		assertEquals(5000, value("collection.wheat"));
		assertEquals(1, tracker.takeConflicts().size());
		assertTrue(tracker.takeConflicts().isEmpty());
	}

	@Test
	void anImportNeverLooksLikeAnAchievement() {
		see("collection.wheat", 900, Origin.MENU, NOW);
		assertTrue(see("collection.wheat", 50_000, Origin.API, NOW + 1).milestones().isEmpty());
		assertTrue(see("collection.wheat", 100_000, Origin.MENU, NOW + 2).milestones().isEmpty(), "progress made before the menu was opened");
		assertFalse(p.rates.containsKey("collection.wheat"));
		see("skill.combat", 24, Origin.API, NOW);
		assertEquals(1, tracker.apply(p, new TextParser(DATA).chat("  SKILL LEVEL UP Combat 24\u279c25"), Origin.CHAT, NOW + 5).milestones().size(), "earned after the import");
	}

	@Test
	void raritiesCaughtOutOfOrderAreCountedOnce() {
		TextParser text = new TextParser(DATA);
		String id = "fishing.trophy.blobfish";
		tracker.apply(p, text.chat("TROPHY FISH! You caught Blobfish GOLD!"), Origin.CHAT, NOW);
		assertNull(p.value(id));
		assertEquals(Set.of(3), p.extraTiers.get(id));
		Objective o = DATA.objective(id);
		assertEquals(o.tiers().get(2).xp(), evaluate(p).of(id).xpEarned());
		assertFalse(evaluate(p).of(id).known(), "the lower rarities are still unknown");
		Reading all = new Reading();
		all.tiers.put(id, Set.of(1, 2, 3));
		tracker.apply(p, all, Origin.MENU, NOW + 1);
		assertEquals(3, value(id));
		assertFalse(p.extraTiers.containsKey(id));
		assertEquals(o.tiers().get(0).xp() + o.tiers().get(1).xp() + o.tiers().get(2).xp(), evaluate(p).of(id).xpEarned());
	}

	@Test
	void minionTiersWithGapsAddUpInTheTotal() {
		Reading r = new Reading();
		r.tiers.put("minion.wheat", Set.of(1, 2, 5));
		tracker.apply(p, r, Origin.MENU, NOW);
		assertEquals(2, value("minion.wheat"));
		assertEquals(3, evaluate(p).of("minion.wheat").finished());
		Reading older = new Reading();
		older.tiers.put("minion.wheat", Set.of(1));
		tracker.apply(p, older, Origin.API, NOW - 1000);
		assertEquals(3, evaluate(p).of("minion.wheat").finished(), "crafted tiers are permanent");
	}

	@Test
	void accessoryProgressOfTheFirstVersionMovesToTheFullLine() {
		p.values.put("accessory.speed_ring", new dev.progressionmaster.profile.Tracked(2, Origin.MENU, NOW, false));
		p.values.put("accessory.zombie_ring", new dev.progressionmaster.profile.Tracked(0, Origin.MENU, NOW, false));
		p.pinned.add("accessory.speed_ring");
		dev.progressionmaster.profile.Goal g = new dev.progressionmaster.profile.Goal();
		g.objective = "accessory.speed_ring";
		g.target = 3;
		p.goals.add(g);
		assertTrue(dev.progressionmaster.track.Renames.apply(p, DATA));
		assertEquals(3, value("accessory.speed_talisman"), "the artifact is now the third tier");
		assertNull(p.value("accessory.zombie_talisman"));
		assertEquals(Set.of("accessory.speed_talisman"), p.pinned);
		assertEquals(4, g.target);
		assertFalse(dev.progressionmaster.track.Renames.apply(p, DATA));
	}

	private static MenuSnapshot bag(int page, String... ids) {
		MenuSnapshot.Slot[] s = new MenuSnapshot.Slot[ids.length];
		for (int i = 0; i < ids.length; i++) {
			s[i] = item(i, "player_head", ids[i], DATA.itemName(ids[i]));
		}
		return menu("(" + page + "/2) Accessory Bag", s);
	}

	@Test
	void absenceNeedsEveryPageAndPagesMayBeReopened() {
		MenuParser menus = new MenuParser(DATA);
		tracker.apply(p, menus.parse(bag(1, "FARMING_TALISMAN", "WOLF_TALISMAN")), Origin.MENU, NOW);
		assertEquals(1, value("accessory.farming_talisman"));
		assertNull(p.value("accessory.speed_talisman"), "page two was not opened");
		tracker.apply(p, menus.parse(bag(2, "SPEED_TALISMAN")), Origin.MENU, NOW + 1);
		assertEquals(List.of(), DATA.in(dev.progressionmaster.data.Category.ACCESSORIES).stream().filter(o -> o.id().startsWith("accessory.") && p.value(o.id()) == null).map(Objective::id).toList());
		tracker.apply(p, menus.parse(bag(1, "WOLF_TALISMAN")), Origin.MENU, NOW + 2);
		assertEquals(0, value("accessory.farming_talisman"), "taken out and the page opened again");
	}

	@Test
	void savedMenusHoldNoPersonalDataAndParseTheSame() {
		MenuSnapshot m = menu("Farming Collections", slot(10, "Wheat V", "Total Collected: 1,234", "Co-op Contributions:", "SomePlayer: 1,000", "[MVP+] Other: 234", "", "Progress to Wheat VI: 49%", "1,234/2,500"),
				slot(11, "Traded by SomePlayer", "At 120, 65, -340", "[VIP] Friend_1 sent it", "11111111-1111-4111-8111-111111111111", "Coins: 1,234,567"));
		Reading r = new MenuParser(DATA).parse(m);
		MenuCapture c = MenuCapture.of(m, r, List.of("SomePlayer"), "classic", 1200, "d", "g");
		String json = c.json();
		for (String s : List.of("SomePlayer", "Other", "Friend_1", "-340", "11111111")) {
			assertFalse(json.contains(s), s);
		}
		assertTrue(json.contains("1,234,567"), "amounts stay readable");
		MenuCapture back = MenuCapture.read(json);
		Reading again = new MenuParser(DATA).parse(back.snapshot());
		assertEquals(r.values, again.values);
		assertEquals(c.values(), back.values());
	}
}
