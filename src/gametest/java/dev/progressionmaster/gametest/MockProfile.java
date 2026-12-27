package dev.progressionmaster.gametest;

import dev.progressionmaster.client.App;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Recurring;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.Milestone;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Snapshot;
import dev.progressionmaster.profile.Tracked;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Invented mid-game profile for looking at the interface. Lives in the test source set, so it is never shipped. */
final class MockProfile {
	private MockProfile() {
	}

	static void fill(App app) {
		ProfileData p = app.profile();
		long now = System.currentTimeMillis();
		Random random = new Random(7);
		for (Objective o : app.data.objectives().values()) {
			if (o.sumOf() != null || o.type() == Objective.Type.DERIVED || random.nextInt(100) < (o.category() == Category.RIFT ? 60 : 12)) {
				continue;
			}
			int n = o.tiers().size();
			double share = Math.clamp(0.45 + random.nextGaussian() * 0.25, 0, 1);
			int reached = o.single() ? random.nextInt(100) < 55 ? 1 : 0 : (int) Math.floor(n * share);
			double value = reached == 0 ? 0 : o.tiers().get(reached - 1).at();
			if (reached < n && !o.single()) {
				double step = (o.tiers().get(reached).at() - value) * random.nextDouble();
				value += o.type() == Objective.Type.LEVEL ? step : Math.floor(step);
			}
			p.values.put(o.id(), new Tracked(value, Origin.MENU, now - random.nextInt(9 * 24) * 3_600_000L, false));
		}
		p.skyblockXp = 18_742;
		p.skyblockXpAt = now;
		p.budget = 42_000_000;
		p.pinned.addAll(List.of("collection.wheat", "skill.foraging", "slayer.zombie"));
		p.bookmarks.addAll(List.of("mining.hotm", "garden.level"));
		p.rates.put("collection.wheat", new ProfileData.Rate(240_000, 2, now));
		p.moneyRates.put("garden", 9_500_000.0);
		p.storage.put("Wardrobe", java.util.Set.of("SQUASH_CHESTPLATE", "TITANIUM_DRILL_2", "ASPECT_OF_THE_DRAGON"));
		p.shards.put("SHARD_GROVE", 14);
		for (int i = 14; i >= 0; i--) {
			p.history.add(new Snapshot(now / 86_400_000L - i, 18_742 - i * (40 + random.nextInt(25)), Map.of()));
		}
		p.addMilestone(new Milestone(now - 7_400_000, "skill.combat", "Combat: Level 24", 10));
		p.addMilestone(new Milestone(now - 600_000, "collection.wheat", "Wheat: Tier VIII", 4));
		Recurring r = app.data.recurring().getFirst();
		p.recurring.put(r.id(), new java.util.ArrayList<>(List.of(now - 1000, now - 2000)));
		Goal level = new Goal();
		level.kind = Goal.Kind.LEVEL;
		level.target = 200;
		level.name = "Reach SkyBlock Level 200";
		app.addGoal(level);
		app.addGoal(app.data.objective("area.torrhus_canyon"), 1);
		app.addGoal(app.data.objective("dungeon.floors"), 8);
	}
}
