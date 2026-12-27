package dev.progressionmaster;

import static dev.progressionmaster.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.ShardData;
import dev.progressionmaster.engine.*;
import dev.progressionmaster.price.PriceBook;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.search.SearchIndex;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PlannerTest {
	private static final PriceBook PRICES = new PriceBook(Map.of("ENCHANTED_WHEAT", 100.0, "ENCHANTED_SEEDS", 50.0, "WHEAT", 5.0), NOW, Map.of(), 0);

	private static Recommender recommender(ProfileData p, PriceBook prices, String... perks) {
		Progress r = evaluate(p, perks);
		return new Recommender(r, p, new Costs(DATA, prices, p.mode));
	}

	@Test
	void craftingCostAddsUpAndMissingPricesStayMissing() {
		Costs c = new Costs(DATA, PRICES, GameMode.CLASSIC);
		assertEquals(80 * 100 + 16 * 50, c.price("FARMING_TALISMAN"), 1e-6);
		assertNull(c.price("HYPERION"));
		Estimate e = c.items(List.of(new dev.progressionmaster.data.Ingredient("WHEAT", 10), new dev.progressionmaster.data.Ingredient("HYPERION", 1)));
		assertEquals(50, e.coins());
		assertFalse(e.complete());
		assertEquals(List.of("Hyperion"), e.unpriced());
	}

	@Test
	void ironmanNeverUsesMarketPrices() {
		Costs c = new Costs(DATA, PRICES, GameMode.IRONMAN);
		double npc = DATA.item("WHEAT").npcPrice();
		assertEquals(160 * npc, c.price("ENCHANTED_WHEAT"), 1e-6, "crafted from wheat that an NPC sells, not bought for 100");
		assertNull(c.price("HYPERION"));
	}

	@Test
	void minionUpgradeDoesNotChargeForTheOwnedTier() {
		Objective wheat = DATA.objective("minion.wheat");
		Map<String, Double> prices = new HashMap<>();
		DATA.item("WHEAT_GENERATOR_2").recipe().inputs().forEach(i -> prices.put(i.id(), 0.01));
		Costs c = new Costs(DATA, new PriceBook(prices, NOW, Map.of(), 0), GameMode.CLASSIC);
		double own = DATA.item("WHEAT_GENERATOR_2").recipe().inputs().stream().filter(i -> !i.id().equals("WHEAT_GENERATOR_1")).mapToDouble(i -> i.amount() * 0.01).sum();
		assertEquals(own, c.tier(wheat, 1).coins(), 1e-6);
	}

	@Test
	void upgradeNeedingSeveralOfTheLastTierIsNotFree() {
		Objective cores = DATA.in(Category.ACCESSORIES).stream().filter(o -> {
			for (int i = 1; i < o.items().size(); i++) {
				var r = DATA.item(o.items().get(i)).recipe();
				String before = o.items().get(i - 1);
				if (r != null && r.inputs().size() == 1 && r.inputs().getFirst().id().equals(before) && r.inputs().getFirst().amount() > 1) {
					return true;
				}
			}
			return false;
		}).findFirst().orElseThrow();
		Costs c = new Costs(DATA, PriceBook.EMPTY, GameMode.CLASSIC);
		for (int i = 0; i < cores.tiers().size(); i++) {
			Estimate e = c.tier(cores, i);
			assertFalse(e.complete() && e.coins() == 0, cores.name() + " tier " + i + " looks free");
		}
	}

	@Test
	void adminItemsAreNeverSuggested() {
		assertNull(DATA.item("SWORD_OF_THE_UNIVERSE"));
		assertNull(DATA.item("STAR_SWORD_9000"));
		assertEquals("prestige", DATA.item("INFERNAL_CRIMSON_HELMET").recipe().type(), "real gear without a crafting recipe stays");
		ProfileData p = endgame();
		Progress r = evaluate(p);
		for (GearAdvisor.Activity a : GearAdvisor.Activity.values()) {
			for (GearAdvisor.Slot s : new GearAdvisor(r, p, new Costs(DATA, PRICES, p.mode)).advise(a)) {
				for (GearAdvisor.Option o : s.next()) {
					assertTrue(a.score(o.item()) < 5_000, o.item().name() + " " + a.score(o.item()));
				}
			}
		}
	}

	@Test
	void recommendationsAreOpenExplainedAndBounded() {
		for (var e : all().entrySet()) {
			for (Focus f : Focus.values()) {
				for (Recommendation r : recommender(e.getValue(), PRICES).rank(f, Weights.DEFAULT, 20)) {
					assertTrue(r.status().state().open(), e.getKey() + " " + r.status().objective().id());
					assertTrue(r.score() >= 0 && r.score() <= 100.0001, "score " + r.score());
					assertEquals(5, r.parts().size());
					assertEquals(r.parts().stream().mapToDouble(Recommendation.Part::points).sum(), r.score(), r.score() * 0.06 + 1e-6);
					assertTrue(f.only().isEmpty() || f.only().contains(r.status().objective().category()));
				}
			}
		}
	}

	@Test
	void unknownCostAndTimeAreSaidNotAssumedFree() {
		List<Recommendation> all = recommender(mid(), PriceBook.EMPTY).rank(Focus.CHEAP_XP, Weights.DEFAULT, 200);
		Recommendation r = all.stream().filter(x -> !x.estimate().complete() && x.estimate().coins() == 0).findFirst().orElseThrow();
		Recommendation.Part cost = r.parts().stream().filter(p -> p.name().equals("Cost")).findFirst().orElseThrow();
		assertTrue(cost.value() < 0.5);
		assertEquals("Cost unknown", cost.why());
		assertNull(r.hours());
		assertNull(r.affordable());
	}

	@Test
	void eventExclusiveObjectivesNeedTheEvent() {
		ProfileData p = mid();
		assertTrue(recommender(p, PRICES).rank(Focus.COMPLETIONIST, Weights.DEFAULT, 5000).stream().noneMatch(r -> "mining_fiesta".equals(r.status().objective().event())));
		assertTrue(recommender(p, PRICES, "Mining Fiesta").rank(Focus.COMPLETIONIST, Weights.DEFAULT, 5000).stream().anyMatch(r -> "mining_fiesta".equals(r.status().objective().event())));
	}

	@Test
	void slidersChangeTheOrder() {
		ProfileData p = mid();
		p.budget = 1_000_000;
		Recommender r = recommender(p, PRICES);
		double before = r.rank(Focus.BALANCED, new Weights(2, 0, 0, 0, 0), 10).getFirst().xp();
		assertTrue(before >= r.rank(Focus.BALANCED, new Weights(0, 0, 2, 0, 0), 10).getFirst().xp());
		assertTrue(r.rank(Focus.BALANCED, new Weights(0, 0, 0, 0, 0), 5).stream().allMatch(x -> x.score() == 0));
	}

	@Test
	void balancedListIsVaried() {
		List<Recommendation> l = recommender(mid(), PRICES).rank(Focus.BALANCED, Weights.DEFAULT, 12);
		assertTrue(l.stream().map(r -> r.status().objective().category()).distinct().count() >= 4);
	}

	@Test
	void timeUsesOnlyTheRecordedPace() {
		ProfileData p = mid();
		set(p, "collection.wheat", 3000);
		p.rates.put("collection.wheat", new ProfileData.Rate(1000, 1, NOW));
		Recommendation r = recommender(p, PRICES).rank(Focus.COMPLETIONIST, Weights.DEFAULT, 5000).stream()
				.filter(x -> x.status().objective().id().equals("collection.wheat")).findFirst().orElseThrow();
		assertEquals(7, r.hours(), 1e-9);
	}

	private static GoalPlanner.Plan plan(Goal g, ProfileData p) {
		Progress r = evaluate(p);
		Costs c = new Costs(DATA, PRICES, p.mode);
		return GoalPlanner.plan(g, r, p, c, new Recommender(r, p, c), Weights.DEFAULT);
	}

	@Test
	void objectiveGoalBreaksDownIntoSteps() {
		Goal g = new Goal();
		g.id = "g";
		g.objective = "area.torrhus_canyon";
		g.target = 1;
		ProfileData p = early();
		GoalPlanner.Plan plan = plan(g, p);
		assertTrue(plan.steps().size() >= 4);
		assertEquals("skill.foraging", plan.next().objective().id());
		assertTrue(plan.fraction() > 0 && plan.fraction() < 1);
		set(p, "area.torrhus_canyon", 1);
		assertTrue(plan(g, p).complete());
	}

	@Test
	void levelGoalCoversTheMissingXpOrSaysSo() {
		Goal g = new Goal();
		g.kind = Goal.Kind.LEVEL;
		g.target = 150;
		ProfileData p = mid();
		GoalPlanner.Plan plan = plan(g, p);
		assertEquals(0, plan.shortage());
		assertFalse(plan.steps().isEmpty());
		assertEquals(14_000 / 15_000.0, plan.fraction(), 1e-9);
		g.target = 600;
		assertTrue(plan(g, unsyncedAt(1000)).shortage() > 0);
	}

	private static ProfileData unsyncedAt(int xp) {
		ProfileData p = unsynced();
		p.skyblockXp = xp;
		return p;
	}

	@Test
	void gearNeverHidesAMissingRequirement() {
		ProfileData p = early();
		Progress r = evaluate(p);
		for (GearAdvisor.Activity a : GearAdvisor.Activity.values()) {
			List<GearAdvisor.Slot> slots = new GearAdvisor(r, p, new Costs(DATA, PRICES, p.mode)).advise(a);
			assertFalse(slots.isEmpty(), a.label());
			for (GearAdvisor.Slot s : slots) {
				assertFalse(s.seen(), "nothing was scanned");
				for (GearAdvisor.Option o : s.next()) {
					assertTrue(o.usable());
					assertTrue(o.score() > s.ownedScore());
				}
				if (s.goal() != null) {
					assertFalse(s.goal().missing().isEmpty());
				}
			}
		}
	}

	@Test
	void shardFusionPicksTheCheaperRouteAndRoundsUp() {
		ShardData sd = DATA.shards();
		var entry = sd.fusions().entrySet().stream().filter(e -> !e.getValue().isEmpty()).findFirst().orElseThrow();
		ShardData.Fusion f = entry.getValue().getFirst();
		ShardData.Shard target = sd.shards().get(entry.getKey());
		ShardData.Shard a = sd.shards().get(f.first());
		ShardData.Shard b = sd.shards().get(f.second());
		Map<String, Double> bazaar = new HashMap<>(Map.of(target.internalId(), 1_000_000.0, a.internalId(), 10.0));
		bazaar.put(b.internalId(), 20.0);
		ShardPlanner plan = new ShardPlanner(DATA, new PriceBook(bazaar, NOW, Map.of(), 0), true);
		assertEquals((10.0 * a.fuseAmount() + 20.0 * b.fuseAmount()) / f.output(), plan.best(target.id()).cost(), 1e-6);
		List<ShardPlanner.Line> lines = plan.plan(target.id(), f.output() + 1);
		assertEquals(2, lines.getFirst().fusions());
		assertEquals(2 * f.output(), lines.getFirst().made());
		assertEquals(2 * a.fuseAmount(), lines.get(1).amount());
		assertNull(new ShardPlanner(DATA, PriceBook.EMPTY, true).best(target.id()), "no prices, no made-up cost");
	}

	@Test
	void shardsNeededFollowTheRarityTable() {
		Objective common = DATA.objective("attribute.c1");
		assertEquals(96, ShardPlanner.needed(common, 0, 10));
		assertEquals(24, ShardPlanner.needed(common, 9, 10));
		assertEquals(0, ShardPlanner.needed(common, 10, 10));
	}

	@Test
	void searchFindsNamesIdsAliasesAndItems() {
		SearchIndex s = new SearchIndex(DATA);
		assertEquals("skill.farming", s.find("farming", 5).getFirst().objective().id());
		assertTrue(s.find("rev horror", 10).stream().anyMatch(h -> h.objective() != null && h.objective().id().equals("slayer.zombie.boss")));
		assertTrue(s.find("grove", 10).stream().anyMatch(h -> h.objective() != null && h.objective().id().equals("attribute.c1")));
		assertTrue(s.find("TITANIUM_DRILL_4", 10).stream().anyMatch(h -> name(h).contains("Titanium Drill") || name(h).contains("DR-X655")));
		assertTrue(s.find("", 10).isEmpty());
		assertTrue(s.find("zzzzqq", 10).isEmpty());
	}

	private static String name(SearchIndex.Hit h) {
		ItemInfo i = h.item();
		return i != null ? i.name() : h.objective().name();
	}

	@Test
	void evaluationAndRankingAreFast() {
		ProfileData p = mid();
		for (int i = 0; i < 5; i++) {
			recommender(p, PRICES).rank(Focus.BALANCED, Weights.DEFAULT, 40);
		}
		long t = System.nanoTime();
		recommender(p, PRICES).rank(Focus.BALANCED, Weights.DEFAULT, 40);
		long ms = (System.nanoTime() - t) / 1_000_000;
		assertTrue(ms < 500, ms + " ms for " + DATA.objectives().size() + " objectives");
		assertFalse(DATA.in(Category.MUSEUM).isEmpty());
	}
}
