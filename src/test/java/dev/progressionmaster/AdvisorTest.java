package dev.progressionmaster;

import static dev.progressionmaster.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.config.ModConfig;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Ingredient;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.data.UpgradeData;
import dev.progressionmaster.engine.ActivityReport;
import dev.progressionmaster.engine.Costs;
import dev.progressionmaster.engine.Eligibility;
import dev.progressionmaster.engine.Estimate;
import dev.progressionmaster.engine.Focus;
import dev.progressionmaster.engine.GearAdvisor;
import dev.progressionmaster.engine.GoalPlanner;
import dev.progressionmaster.engine.Instructions;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.engine.Recommendation;
import dev.progressionmaster.engine.Recommender;
import dev.progressionmaster.engine.Roadmap;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.engine.Weights;
import dev.progressionmaster.price.PriceBook;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.OwnedItem;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import dev.progressionmaster.storage.JsonStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Goal simulation, eligibility, activity reports and equipment upgrades. */
class AdvisorTest {
	private static final PriceBook PRICES = new PriceBook(Map.of("HOT_POTATO_BOOK", 80_000.0, "RECOMBOBULATOR_3000", 7_000_000.0, "ESSENCE_WITHER", 4000.0, "ENCHANTED_WHEAT", 100.0), NOW, Map.of(), 0);

	private static Goal level(int target) {
		Goal g = new Goal();
		g.id = "level";
		g.kind = Goal.Kind.LEVEL;
		g.target = target;
		return g;
	}

	private static GoalPlanner.Plan plan(Goal g, ProfileData p, PriceBook prices) {
		Progress r = evaluate(p);
		Costs c = new Costs(DATA, prices, p.mode);
		return GoalPlanner.plan(g, r, p, c, new Recommender(r, p, c), Weights.DEFAULT);
	}

	/** Checks a finished plan the slow way: walks it in order and counts every XP once. */
	private static int walk(GoalPlanner.Plan plan, ProfileData p) {
		Progress r = evaluate(p);
		Map<String, Integer> left = new HashMap<>();
		r.tasks().forEach((k, t) -> left.put(k, t.left()));
		int sum = 0;
		Set<String> seen = new HashSet<>();
		for (Roadmap.Step s : plan.steps()) {
			Objective o = s.objective();
			assertTrue(seen.add(o.id()), o.id() + " appears twice");
			Status st = r.of(o);
			for (int i = st.reached(); i < o.tiersAt(s.target()); i++) {
				if (!st.extra().contains(i + 1)) {
					int xp = Math.min(o.tiers().get(i).xp(), left.get(o.task()));
					left.merge(o.task(), -xp, Integer::sum);
					sum += xp;
				}
			}
		}
		return sum;
	}

	@Test
	void levelPlansCountEveryXpOnceAndRespectTaskCaps() {
		for (var e : Map.of("early", early(), "mid", mid(), "late", late(), "ironman", ironman()).entrySet()) {
			ProfileData p = e.getValue();
			int from = p.skyblockXp / 100;
			GoalPlanner.Plan plan = plan(level(from + 25), p, PRICES);
			int need = (from + 25) * 100 - p.skyblockXp;
			int walked = walk(plan, p);
			assertEquals(need, Math.min(need, walked) + plan.shortage(), e.getKey());
			assertTrue(walked < need + 400, e.getKey() + " plans far more than needed: " + walked + " for " + need);
		}
	}

	@Test
	void levelPlansTakeSeveralTiersOfOneObjective() {
		GoalPlanner.Plan plan = plan(level(250), mid(), PRICES);
		Progress r = evaluate(mid());
		assertTrue(plan.steps().stream().anyMatch(s -> s.objective().tiersAt(s.target()) - r.of(s.objective()).reached() > 1));
		assertEquals(0, plan.shortage());
	}

	@Test
	void simulatedUnlocksComeAfterTheirRequirement() {
		ProfileData p = mid();
		Progress r = evaluate(p);
		GoalPlanner.Plan plan = plan(level(400), p, PRICES);
		Map<String, Integer> at = new HashMap<>();
		for (int i = 0; i < plan.steps().size(); i++) {
			at.put(plan.steps().get(i).objective().id(), i);
		}
		int later = 0;
		for (Roadmap.Step s : plan.steps()) {
			Status st = r.of(s.objective());
			if (st.state() == State.LOCKED) {
				later++;
				for (Requirement q : st.blockers()) {
					if (q.obj() != null) {
						assertTrue(at.containsKey(q.obj()), s.objective().id() + " needs " + q.obj() + ", which is not in the plan");
						assertTrue(at.get(q.obj()) < at.get(s.objective().id()));
					}
				}
			}
		}
		assertTrue(later > 0, "a long plan should open something new");
		assertTrue(plan.next() == null || r.of(plan.next().objective()).state().open());
	}

	@Test
	void plansRespectTheBudgetAndLeaveTheProfileAlone() {
		ProfileData p = mid();
		Map<String, Double> prices = new HashMap<>();
		DATA.items().keySet().forEach(i -> prices.put(i, 1_000_000.0));
		PriceBook expensive = new PriceBook(prices, NOW, Map.of(), 0);
		p.budget = 3_000_000;
		String before = JsonStore.GSON.toJson(p);
		GoalPlanner.Plan plan = plan(level(300), p, expensive);
		assertTrue(plan.cost().coins() <= 3_000_000, "costs " + plan.cost().coins());
		assertTrue(plan.overBudget() > 0);
		assertEquals(before, JsonStore.GSON.toJson(p));
	}

	@Test
	void simulationIsFastEnoughForEveryUpdate() {
		ProfileData p = mid();
		plan(level(550), p, PRICES);
		long t = System.nanoTime();
		plan(level(550), p, PRICES);
		long ms = (System.nanoTime() - t) / 1_000_000;
		assertTrue(ms < 1000, ms + " ms");
	}

	@Test
	void eligibilityNamesTheReason() {
		Progress r = evaluate(unsynced());
		assertEquals(Eligibility.NEEDS_SYNC, Eligibility.of(r.of("skill.combat")));
		r = evaluate(at(GameMode.STRANDED, 0.3, 9000));
		assertTrue(r.all().stream().anyMatch(s -> Eligibility.of(s) == Eligibility.NOT_APPLICABLE));
		r = evaluate(mid());
		assertEquals(Eligibility.EVENT, Eligibility.of(r.all().stream().filter(s -> s.state() == State.EVENT_UNAVAILABLE).findFirst().orElseThrow()));
		for (Status s : r.all()) {
			Eligibility e = Eligibility.of(s);
			assertEquals(s.state() == State.LOCKED, e == Eligibility.LOCKED);
			assertTrue(e != Eligibility.AVAILABLE || s.unsure().isEmpty() && s.blockers().isEmpty());
		}
	}

	@Test
	void everyModeWorksForEveryKindOfProfile() {
		Map<String, ProfileData> all = new HashMap<>(Samples.all());
		all.put("stranded", at(GameMode.STRANDED, 0.3, 9000));
		all.put("bingo", at(GameMode.BINGO, 0.1, 2000));
		ProfileData coop = mid();
		coop.coop = true;
		all.put("coop", coop);
		for (var e : all.entrySet()) {
			ProfileData p = e.getValue();
			Progress r = evaluate(p);
			Recommender rec = new Recommender(r, p, new Costs(DATA, PRICES, p.mode));
			for (Focus f : Focus.values()) {
				for (Recommendation x : rec.rank(f, Weights.DEFAULT, 10)) {
					assertTrue(x.status().state().open());
					assertFalse(x.status().objective().excludedModes().contains(p.mode.id()), e.getKey());
					assertFalse(x.parts().isEmpty());
				}
				for (Status s : rec.waiting(f, 10)) {
					assertTrue(s.state() == State.LOCKED || s.state() == State.EVENT_UNAVAILABLE);
					assertTrue(!s.blockers().isEmpty() || s.objective().event() != null, s.objective().id() + " without a reason");
				}
			}
		}
	}

	@Test
	void activityReportsPointAtSomethingOpen() {
		int found = 0;
		for (Focus f : Focus.values()) {
			ActivityReport a = ActivityReport.of(f, evaluate(mid()));
			if (a == null) {
				continue;
			}
			found++;
			assertTrue(a.fraction() > 0 && a.fraction() < 1, f.label());
			assertFalse(a.core().isEmpty());
			assertTrue(a.bottleneck() == null || a.bottleneck().state().open(), f + " " + a.bottleneck());
			assertFalse(a.why().isBlank());
			ActivityReport none = ActivityReport.of(f, evaluate(unsynced()));
			assertTrue(none.unknown() > 0);
		}
		assertTrue(found >= 9);
	}

	@Test
	void otherCurrenciesAreComparedWithTheBalance() {
		ProfileData p = mid();
		Estimate e = new Estimate(0, List.of(new Ingredient("ESSENCE_WITHER", 100)), List.of("4,000 Copper"), List.of());
		assertNull(Costs.shortOf(e, p), "unknown balances are not zero");
		p.balances.put("Copper", new Tracked(1000, Origin.MENU, NOW, false));
		p.balances.put("Wither Essence", new Tracked(100, Origin.MENU, NOW, false));
		assertEquals(List.of("3,000 Copper"), Costs.shortOf(e, p));
	}

	@Test
	void shareOfCoinsIsUsedOnlyWhenTheyAreKnown() {
		ProfileData p = mid();
		assertTrue(p.spendable() < 0);
		p.budgetShare = 0.5;
		assertTrue(p.spendable() < 0, "nothing is known about purse and bank");
		p.balances.put("Purse", new Tracked(1000, Origin.API, NOW, false));
		p.balances.put("Bank", new Tracked(9000, Origin.API, NOW, false));
		assertEquals(5000, p.spendable());
		p.budget = 1;
		assertEquals(1, p.spendable());
	}

	@Test
	void ownedItemsShowWhatIsMissing() {
		ProfileData p = endgame();
		OwnedItem plain = new OwnedItem("HYPERION", 0, null, 0, 0, false, Map.of("sharpness", 5), 0, Map.of());
		p.storage.put("Inventory", Set.of("HYPERION"));
		p.gear.put("Inventory", List.of(plain));
		GearAdvisor.Improvement m = weapon(p);
		List<String> names = m.upgrades().stream().map(GearAdvisor.Upgrade::name).toList();
		assertTrue(names.contains("Hot Potato Books"), names.toString());
		assertTrue(names.contains("Star 1 of 5"));
		assertTrue(names.contains("Recombobulator 3000"));
		assertTrue(names.contains("Ultimate enchantment"));
		assertTrue(names.stream().anyMatch(n -> n.startsWith("Reforge to ")));
		assertEquals(0, m.extra());
		GearAdvisor.Upgrade books = m.upgrades().stream().filter(u -> u.name().equals("Hot Potato Books")).findFirst().orElseThrow();
		assertEquals(40, books.gain(), 1e-9, "ten books, each 2 damage and 2 strength");
		assertEquals(800_000, books.cost().coins());

		p.gear.put("Inventory", List.of(plain, new OwnedItem("HYPERION", 1, "heroic", 5, 15, true, Map.of("ultimate_wise", 5), 2, Map.of())));
		m = weapon(p);
		names = m.upgrades().stream().map(GearAdvisor.Upgrade::name).toList();
		assertEquals("heroic", m.item().reforge(), "the copy with more upgrades counts");
		assertTrue(m.extra() > 60);
		assertTrue(names.stream().noneMatch(n -> n.contains("Potato") || n.startsWith("Star") || n.startsWith("Recomb") || n.contains("gemstone") || n.startsWith("Ultimate")), names.toString());
	}

	private static GearAdvisor.Improvement weapon(ProfileData p) {
		GearAdvisor.Slot s = new GearAdvisor(evaluate(p), p, new Costs(DATA, PRICES, p.mode)).advise(GearAdvisor.Activity.MELEE).getFirst();
		assertEquals("HYPERION", s.owned().id());
		return s.improvement();
	}

	@Test
	void itemsKnownOnlyByIdAreNotCalledUnenchanted() {
		ProfileData p = endgame();
		p.storage.put("Inventory", Set.of("HYPERION"));
		GearAdvisor.Improvement m = weapon(p);
		assertNull(m.item());
		assertTrue(m.upgrades().isEmpty());
		assertTrue(m.verdict().contains("not been read"));
	}

	@Test
	void upgradeTablesAreUsable() {
		UpgradeData u = DATA.upgrades();
		assertTrue(u.reforges().size() > 100);
		assertTrue(u.gems().size() >= 10);
		for (UpgradeData.Reforge r : u.reforges()) {
			assertFalse(r.stats().isEmpty(), r.id());
			assertTrue(r.stone() == null || r.stoneName() != null && !r.stoneName().contains("\u00a7"), r.id());
		}
		assertTrue(u.maxEnchant().get("sharpness") >= 6);
	}

	@Test
	void instructionsFollowTheNextTier() {
		Objective line = DATA.objective("accessory.wolf_talisman");
		assertNotEquals(Instructions.of(DATA, line, 0), Instructions.of(DATA, line, 2));
		int with = 0;
		int all = 0;
		for (Objective o : DATA.objectives().values()) {
			if (!o.optional()) {
				all++;
				with += Instructions.of(DATA, o, 0).isEmpty() ? 0 : 1;
			}
		}
		assertTrue(with > all * 0.9, with + " of " + all);
	}

	@Test
	void commonAccessoriesArePartOfTheirLine() {
		Objective speed = DATA.objective("accessory.speed_talisman");
		assertEquals(List.of("SPEED_TALISMAN", "SPEED_RING", "SPEED_ARTIFACT", "SPEED_RELIC"), speed.items());
		assertEquals(3, speed.tiers().getFirst().xp());
	}

	@Test
	void correctedTaskTotalsMatchThePublishedCaps() {
		Map<String, Integer> sums = new HashMap<>();
		DATA.objectives().values().stream().filter(o -> o.task() != null).forEach(o -> sums.merge(o.task(), o.totalXp(), Integer::sum));
		for (String t : List.of("rift_guide", "powder", "forest_whispers", "desert_whispers", "safari_milestones")) {
			assertEquals(DATA.tasks().get(t).cap(), sums.get(t), t);
		}
		assertEquals(DATA.tasks().get("bestiary").cap(), sums.get("bestiary"), 2);
	}

	@Test
	void settingsOfEarlierVersionsSkipTheSetupGuide(@TempDir Path dir) throws Exception {
		JsonStore<ModConfig> store = new JsonStore<>(ModConfig.class, ModConfig.SCHEMA, ModConfig.MIGRATIONS);
		Files.writeString(dir.resolve("old.json"), "{\"schemaVersion\":1,\"uiScale\":3,\"focus\":\"MINING\"}");
		ModConfig old = store.load(dir.resolve("old.json")).repaired();
		assertTrue(old.setupDone);
		assertEquals(3, old.uiScale);
		assertEquals("", old.syncUrl);
		assertFalse(old.debug);
		assertTrue(old.autoImport);
		assertTrue(old.hud.bestiary);
		assertEquals(dev.progressionmaster.engine.BestiaryRanking.Order.EASIEST, old.bestiaryOrder);
		assertFalse(new ModConfig().setupDone);
	}

	@Test
	void moneyModeLeadsToAMoneyMethod() {
		ProfileData p = early();
		Progress r = evaluate(p);
		List<Recommendation> l = new Recommender(r, p, new Costs(DATA, PRICES, p.mode)).rank(Focus.MONEY, Weights.DEFAULT, 10);
		assertFalse(l.isEmpty());
		assertTrue(l.stream().allMatch(x -> x.parts().stream().anyMatch(q -> q.why().startsWith("Leads to "))));
		assertFalse(DATA.in(Category.PETS).isEmpty());
	}
}
