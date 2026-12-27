package dev.progressionmaster;

import static dev.progressionmaster.Samples.*;
import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Requirement;
import dev.progressionmaster.engine.Evaluator;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.engine.Roadmap;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.engine.Status;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import java.util.List;
import org.junit.jupiter.api.Test;

class EvaluatorTest {
	@Test
	void skillLevelsGiveThePublishedXp() {
		ProfileData p = newPlayer();
		set(p, "skill.combat", 60);
		assertEquals(10 * 5 + 15 * 10 + 25 * 20 + 10 * 30, evaluate(p).of("skill.combat").xpEarned());
		set(p, "skill.combat", 12.5);
		Status s = evaluate(p).of("skill.combat");
		assertEquals(10 * 5 + 2 * 10, s.xpEarned());
		assertEquals(0.5, s.tierFraction(), 1e-9);
		double[] curve = DATA.objective("skill.combat").curve();
		assertEquals((curve[12] - curve[11]) / 2, s.experienceToNext(), 1e-6);
	}

	@Test
	void cosmeticSkillsGiveNoXp() {
		assertEquals(0, DATA.objective("skill.runecrafting").totalXp());
		assertEquals(0, DATA.objective("skill.social").totalXp());
	}

	@Test
	void tieredMilestonesStopAtTheirThreshold() {
		ProfileData p = newPlayer();
		set(p, "mining.commissions", 249);
		assertEquals(3, evaluate(p).of("mining.commissions").reached());
		set(p, "mining.commissions", 250);
		assertEquals(4, evaluate(p).of("mining.commissions").reached());
		assertEquals(20 + 30 + 30 + 50, evaluate(p).of("mining.commissions").xpEarned());
	}

	@Test
	void unknownIsNeverIncompleteOrComplete() {
		Progress p = evaluate(unsynced());
		for (Status s : p.all()) {
			assertNotEquals(State.COMPLETED, s.state(), s.objective().id());
			assertNotEquals(State.AVAILABLE, s.state(), s.objective().id());
			assertFalse(s.known());
		}
		Progress.Totals t = p.totals(Category.COLLECTIONS);
		assertEquals(t.objectives(), t.unknown());
		assertFalse(p.tasks().get("collections").complete());
	}

	@Test
	void lockedNamesTheMissingRequirement() {
		ProfileData p = early();
		set(p, "skill.foraging", 6);
		Status s = evaluate(p).of("area.moonglade_marsh");
		assertEquals(State.LOCKED, s.state());
		assertEquals("skill.foraging", s.blockers().getFirst().obj());
		set(p, "skill.foraging", 12);
		assertEquals(State.COMPLETED, evaluate(p).of("area.moonglade_marsh").state());
	}

	@Test
	void alternativesNeedOnlyOneSide() {
		ProfileData p = mid();
		set(p, "area.crimson_isle", 1);
		set(p, "kuudra.tiers", 1);
		set(p, "crimson.reputation.mage", 0);
		set(p, "crimson.reputation.barbarian", 0);
		assertEquals(State.LOCKED, evaluate(p).of("kuudra.tiers").state());
		set(p, "crimson.reputation.barbarian", 1000);
		assertEquals(State.IN_PROGRESS, evaluate(p).of("kuudra.tiers").state());
		p.values.remove("crimson.reputation.barbarian");
		Status s = evaluate(p).of("kuudra.tiers");
		assertEquals(State.IN_PROGRESS, s.state(), "an unknown alternative must not lock");
		assertEquals(1, s.unsure().size());
	}

	@Test
	void eventObjectivesWaitForTheirEvent() {
		ProfileData p = mid();
		set(p, "event.mining_fiesta", 10_000);
		assertEquals(State.EVENT_UNAVAILABLE, evaluate(p).of("event.mining_fiesta").state());
		assertEquals(State.IN_PROGRESS, evaluate(p, "Mining Fiesta").of("event.mining_fiesta").state());
	}

	@Test
	void profileModesChangeTheDenominator() {
		Progress stranded = evaluate(empty(GameMode.STRANDED));
		assertEquals(State.NOT_APPLICABLE, stranded.of("dungeon.floors").state());
		assertTrue(stranded.overall().objectives() < evaluate(unsynced()).overall().objectives());
		assertEquals(State.NOT_APPLICABLE, evaluate(empty(GameMode.IRONMAN)).of("pet.bingo").state());
		assertNotEquals(State.NOT_APPLICABLE, evaluate(empty(GameMode.BINGO)).of("pet.bingo").state());
	}

	@Test
	void museumUpgradeCreditsTheLowerItem() {
		Objective lower = DATA.in(Category.MUSEUM).stream().filter(o -> !o.impliedBy().isEmpty()).findFirst().orElseThrow();
		ProfileData p = newPlayer();
		set(p, lower.id(), 0);
		assertNotEquals(State.COMPLETED, evaluate(p).of(lower).state());
		set(p, lower.impliedBy().getFirst(), 1);
		Status s = evaluate(p).of(lower);
		assertEquals(State.COMPLETED, s.state());
		assertEquals(Origin.DERIVED, s.tracked().origin());
	}

	@Test
	void owningAnItemIsNotADonation() {
		ProfileData p = newPlayer();
		p.storage.put("Backpack", java.util.Set.of("ROGUE_SWORD"));
		assertEquals(State.UNKNOWN, evaluate(p).of("museum.rogue_sword").state());
	}

	@Test
	void minionSlotsCountUniqueTiers() {
		ProfileData p = newPlayer();
		set(p, "minion.wheat", 5);
		set(p, "minion.coal", 3);
		Status s = evaluate(p).of("minions.unique");
		assertEquals(8, s.value());
		assertEquals(1, s.reached());
	}

	@Test
	void taskTotalsPreferTheGameButNeverGoBackwards() {
		ProfileData p = mid();
		int summed = evaluate(p).tasks().get("collections").earned();
		p.taskXp.put("collections", new ProfileData.TaskXp(summed + 40, 3200, NOW));
		Progress.TaskTotal t = evaluate(p).tasks().get("collections");
		assertTrue(t.fromGame());
		assertEquals(summed + 40, t.earned());
		assertEquals(3200, t.max());
		p.taskXp.put("collections", new ProfileData.TaskXp(summed - 40, 3200, NOW));
		assertEquals(summed, evaluate(p).tasks().get("collections").earned());
	}

	@Test
	void everySampleEvaluates() {
		all().forEach((name, p) -> {
			Progress r = evaluate(p);
			r.tasks().values().forEach(t -> assertTrue(t.earned() >= 0 && t.earned() <= t.max(), name + " " + t.task().id()));
			assertEquals(DATA.objectives().size(), r.all().size(), name);
		});
		assertTrue(evaluate(endgame()).overall().fraction() > 0.99);
		assertTrue(evaluate(late()).identifiedXp() > evaluate(mid()).identifiedXp());
	}

	@Test
	void roadmapListsPrerequisitesFirst() {
		ProfileData p = early();
		set(p, "foraging.hotf", 0);
		List<Roadmap.Step> steps = Roadmap.to(evaluate(p), "area.torrhus_canyon", 1);
		List<String> ids = steps.stream().map(s -> s.objective().id()).toList();
		assertEquals("area.torrhus_canyon", ids.getLast());
		assertTrue(ids.indexOf("skill.foraging") < ids.indexOf("area.moonglade_marsh"), ids.toString());
		assertTrue(ids.indexOf("area.moonglade_marsh") < ids.indexOf("foraging.hotf"), ids.toString());
		assertEquals(12, steps.get(ids.indexOf("skill.foraging")).target());
	}

	@Test
	void roadmapSkipsWhatIsDoneAndPicksTheCloserAlternative() {
		ProfileData p = mid();
		set(p, "area.crimson_isle", 1);
		set(p, "kuudra.tiers", 1);
		set(p, "crimson.reputation.mage", 100);
		set(p, "crimson.reputation.barbarian", 900);
		List<String> ids = Roadmap.to(evaluate(p), "kuudra.tiers", 2).stream().map(s -> s.objective().id()).toList();
		assertEquals(List.of("crimson.reputation.barbarian", "kuudra.tiers"), ids);
	}

	@Test
	void requirementChecksCoverLevelAndMode() {
		ProfileData p = early();
		Progress r = evaluate(p);
		assertEquals(Evaluator.Check.MET, Evaluator.check(new Requirement(null, 0, null, 12, null, null), r, p));
		assertEquals(Evaluator.Check.UNMET, Evaluator.check(new Requirement(null, 0, null, 13, null, null), r, p));
		assertEquals(Evaluator.Check.UNMET, Evaluator.check(new Requirement(null, 0, null, null, "stranded", null), r, p));
		assertEquals(Evaluator.Check.UNKNOWN, Evaluator.check(Requirement.text("Ask someone"), r, p));
		p.skyblockXp = -1;
		assertEquals(Evaluator.Check.UNKNOWN, Evaluator.check(new Requirement(null, 0, null, 12, null, null), evaluate(p), p));
	}

	@Test
	void lowerBoundDoesNotProveSomethingMissing() {
		ProfileData p = early();
		p.values.put("mining.hotm", new Tracked(3, Origin.MENU, NOW, true));
		assertEquals(Evaluator.Check.UNKNOWN, Evaluator.check(Requirement.objective("mining.hotm", 5), evaluate(p), p));
		p.values.put("mining.hotm", new Tracked(3, Origin.MENU, NOW, false));
		assertEquals(Evaluator.Check.UNMET, Evaluator.check(Requirement.objective("mining.hotm", 5), evaluate(p), p));
	}
}
