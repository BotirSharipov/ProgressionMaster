package dev.progressionmaster;

import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.DatasetException;
import dev.progressionmaster.data.DatasetLoader;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.Evaluator;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.Tracked;
import dev.progressionmaster.track.MenuSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Invented profiles for tests. None of them belongs to a real player. */
final class Samples {
	static final Dataset DATA;
	/** Early Spring 10 of year 500: Hoppity's Hunt is running, nothing else on the calendar is. */
	static final long NOW;

	static {
		try {
			DATA = DatasetLoader.bundled();
		} catch (DatasetException e) {
			throw new ExceptionInInitializerError(e);
		}
		NOW = dev.progressionmaster.calendar.SkyBlockTime.millis(DATA.epoch(), 500, 1, 10);
	}

	private Samples() {
	}

	static ProfileData empty(GameMode mode) {
		ProfileData p = new ProfileData();
		p.key = "test";
		p.name = "Test";
		p.mode = mode;
		return p;
	}

	static void set(ProfileData p, String id, double value) {
		if (DATA.objective(id) == null) {
			throw new IllegalArgumentException("No objective " + id);
		}
		p.values.put(id, new Tracked(value, Origin.MENU, NOW, false));
	}

	/** Everything synced, with each objective at the same share of its tiers. */
	static ProfileData at(GameMode mode, double share, int xp) {
		ProfileData p = empty(mode);
		for (Objective o : DATA.objectives().values()) {
			if (o.sumOf() == null && o.type() != Objective.Type.DERIVED) {
				int n = (int) Math.floor(o.tiers().size() * share);
				set(p, o.id(), n == 0 ? 0 : o.tiers().get(n - 1).at());
			}
		}
		p.skyblockXp = xp;
		return p;
	}

	static ProfileData newPlayer() {
		ProfileData p = empty(GameMode.CLASSIC);
		for (Objective o : DATA.in(Category.SKILLS)) {
			set(p, o.id(), 0);
		}
		p.skyblockXp = 0;
		return p;
	}

	static ProfileData early() {
		ProfileData p = newPlayer();
		p.skyblockXp = 1240;
		set(p, "skill.farming", 11.4);
		set(p, "skill.mining", 12.2);
		set(p, "skill.combat", 9);
		set(p, "skill.foraging", 6);
		set(p, "collection.wheat", 900);
		set(p, "slayer.zombie.boss", 1);
		return p;
	}

	static ProfileData mid() {
		return at(GameMode.CLASSIC, 0.4, 14_000);
	}

	static ProfileData late() {
		return at(GameMode.CLASSIC, 0.75, 30_000);
	}

	static ProfileData endgame() {
		return at(GameMode.CLASSIC, 1, 60_000);
	}

	static ProfileData ironman() {
		return at(GameMode.IRONMAN, 0.4, 14_000);
	}

	static ProfileData unsynced() {
		return empty(GameMode.CLASSIC);
	}

	static Progress evaluate(ProfileData p, String... perks) {
		return Evaluator.evaluate(DATA, p, EventClock.at(DATA.events(), DATA.epoch(), NOW, Set.of(perks)));
	}

	static MenuSnapshot menu(String title, MenuSnapshot.Slot... slots) {
		return new MenuSnapshot(title, List.of(slots));
	}

	static MenuSnapshot.Slot slot(int index, String name, String... lore) {
		return new MenuSnapshot.Slot(index, "paper", null, null, name, List.of(lore));
	}

	static MenuSnapshot.Slot item(int index, String item, String id, String name, String... lore) {
		return new MenuSnapshot.Slot(index, item, id, null, name, List.of(lore));
	}

	static MenuSnapshot.Slot pet(int index, String type, String rarity, String name) {
		return new MenuSnapshot.Slot(index, "player_head", "PET", new MenuSnapshot.Pet(type, rarity), name, List.of());
	}

	static Map<String, ProfileData> all() {
		return Map.of("new", newPlayer(), "early", early(), "mid", mid(), "late", late(), "endgame", endgame(), "ironman", ironman(), "unsynced", unsynced());
	}

	static <T> List<T> mutable(List<T> l) {
		return new ArrayList<>(l);
	}
}
