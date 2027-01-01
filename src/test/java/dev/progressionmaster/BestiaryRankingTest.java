package dev.progressionmaster;

import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.engine.BestiaryRanking;
import dev.progressionmaster.engine.BestiaryRanking.Entry;
import dev.progressionmaster.engine.BestiaryRanking.Order;
import dev.progressionmaster.engine.Evaluator;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BestiaryRankingTest {
	private static final Dataset DATA = Samples.DATA;
	private final ProfileData p = new ProfileData();

	private void kills(String id, double n) {
		assertNotNull(DATA.objective(id), id);
		p.values.put(id, new Tracked(n, Origin.CHAT, 1, true));
	}

	private List<Entry> rank(Order o) {
		return BestiaryRanking.of(Evaluator.evaluate(DATA, p, Map.of()), o);
	}

	private static List<String> known(List<Entry> l) {
		return l.stream().filter(Entry::known).map(e -> e.status().objective().id()).toList();
	}

	@Test
	void closestCountsKillsAndEasiestWeighsThemByTheLadder() {
		// 50 left on a ladder that starts with 5, 10, 15, 25, 50; 10 left on one that starts with 1, 2, 3, 5, 7.
		kills(COMMON, 50);
		kills(RARE, 50);
		assertEquals(50, rank(Order.CLOSEST).stream().filter(e -> e.status().objective().id().equals(COMMON)).findFirst().orElseThrow().left());
		assertEquals(List.of(RARE, COMMON), known(rank(Order.CLOSEST)));
		assertEquals(List.of(COMMON, RARE), known(rank(Order.EASIEST)));
	}

	@Test
	void finishedFamiliesAreHiddenAndUnknownOnesComeLastWithoutANumber() {
		kills("bestiary.combat_3.zealot", 10_000);
		kills(COMMON, 50);
		List<Entry> l = rank(Order.EASIEST);
		assertTrue(l.stream().noneMatch(e -> e.status().objective().id().equals("bestiary.combat_3.zealot")));
		assertEquals(COMMON, l.getFirst().status().objective().id());
		assertTrue(l.subList(1, l.size()).stream().noneMatch(Entry::known));
		assertTrue(Double.isNaN(l.getLast().left()));
		assertTrue(l.stream().noneMatch(e -> e.status().objective().id().equals("bestiary.milestones")));
	}

	@Test
	void familiesOfAnEventThatIsNotRunningComeAfterOpenOnes() {
		var event = DATA.in(dev.progressionmaster.data.Category.BESTIARY).stream().filter(o -> o.event() != null).findFirst().orElseThrow();
		kills(event.id(), event.tiers().getFirst().at());
		kills(COMMON, 101);
		List<Entry> l = rank(Order.CLOSEST);
		assertEquals(List.of(COMMON, event.id()), known(l));
		assertEquals(State.EVENT_UNAVAILABLE, l.get(1).status().state());
		assertEquals(1, BestiaryRanking.open(l, 3).size(), "the HUD only names what can be done now");
	}

	@Test
	void familiesMissingOnTheProfileModeAreLeftOut() {
		p.mode = GameMode.STRANDED;
		assertTrue(rank(Order.EASIEST).stream().noneMatch(e -> e.status().state() == State.NOT_APPLICABLE));
	}

	private static final String COMMON = "bestiary.hub.crypt_ghoul";
	private static final String RARE = "bestiary.hub.old_wolf";
}
