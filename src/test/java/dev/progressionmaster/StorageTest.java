package dev.progressionmaster;

import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.calendar.Resets;
import dev.progressionmaster.calendar.SkyBlockTime;
import dev.progressionmaster.data.Recurring;
import dev.progressionmaster.price.ElectionService;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.ProfileManager;
import dev.progressionmaster.profile.Tracked;
import dev.progressionmaster.storage.SaveQueue;
import dev.progressionmaster.util.Fmt;
import dev.progressionmaster.util.Roman;
import dev.progressionmaster.util.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StorageTest {
	@Test
	void profilesStaySeparate(@TempDir Path dir) {
		try (SaveQueue q = new SaveQueue()) {
			ProfileManager m = new ProfileManager(dir, q);
			m.setAccount("aaaa-1111");
			assertFalse(m.tracking());
			m.detected("Mango");
			m.active().values.put("skill.combat", new Tracked(20, Origin.MENU, 1, false));
			m.save();
			m.detected("Apple");
			assertTrue(m.active().values.isEmpty());
			m.active().mode = GameMode.IRONMAN;
			m.save();
			m.view("mango");
			assertFalse(m.tracking(), "looking at another profile must not record into it");
			assertFalse(m.active().values.isEmpty());
			m.detected("Apple");
			assertTrue(m.tracking());
		}
		try (SaveQueue q = new SaveQueue()) {
			ProfileManager m = new ProfileManager(dir, q);
			m.setAccount("aaaa-1111");
			assertEquals(2, m.all().size());
			m.detected("mango");
			assertEquals(20, m.active().value("skill.combat").value());
			m.setAccount("bbbb-2222");
			assertTrue(m.all().isEmpty(), "another Minecraft account starts empty");
		}
	}

	@Test
	void oldSchemaIsMigrated(@TempDir Path dir) throws IOException {
		Path f = dir.resolve("profiles/acc/mango.json");
		Files.createDirectories(f.getParent());
		Files.writeString(f, "{\"schemaVersion\":1,\"name\":\"Mango\",\"owned\":[\"HYPERION\"],\"values\":{\"skill.combat\":{\"value\":5,\"origin\":\"MENU\",\"at\":1,\"minimum\":false},\"bad\":null}}");
		try (SaveQueue q = new SaveQueue()) {
			ProfileManager m = new ProfileManager(dir, q);
			m.setAccount("acc");
			ProfileData p = m.all().getFirst();
			assertTrue(p.owns("HYPERION"));
			assertEquals(5, p.value("skill.combat").value());
			assertNull(p.value("bad"));
			assertEquals(ProfileData.SCHEMA, p.schemaVersion);
		}
	}

	@Test
	void damagedFileIsKeptAsideAndTheBackupUsed(@TempDir Path dir) throws IOException {
		Path f = dir.resolve("profiles/acc/mango.json");
		Files.createDirectories(f.getParent());
		Files.writeString(f, "{ broken");
		Files.writeString(f.resolveSibling("mango.json.bak"), "{\"schemaVersion\":2,\"skyblockXp\":777}");
		try (SaveQueue q = new SaveQueue()) {
			ProfileManager m = new ProfileManager(dir, q);
			m.setAccount("acc");
			assertEquals(777, m.all().getFirst().skyblockXp);
		}
		try (var s = Files.list(f.getParent())) {
			assertTrue(s.anyMatch(x -> x.getFileName().toString().contains("corrupt")));
		}
	}

	@Test
	void failedWriteIsTriedAgain(@TempDir Path dir) throws IOException {
		Path f = dir.resolve("blocked/file.json");
		Files.writeString(dir.resolve("blocked"), "a file where a folder is needed");
		SaveQueue q = new SaveQueue();
		q.save(f, "{}");
		q.save(dir.resolve("other.json"), "{}");
		for (int i = 0; i < 200 && !Files.exists(dir.resolve("other.json")); i++) {
			try {
				Thread.sleep(10);
			} catch (InterruptedException e) {
				throw new IOException(e);
			}
		}
		Files.delete(dir.resolve("blocked"));
		q.close();
		assertTrue(Files.exists(f), "the text was dropped after one failure");
	}

	@Test
	void chosenModeSurvivesAMissingSymbol() {
		ProfileData p = new ProfileData();
		assertFalse(p.detectMode(GameMode.CLASSIC));
		assertTrue(p.detectMode(GameMode.IRONMAN));
		assertFalse(p.detectMode(GameMode.CLASSIC));
		assertEquals(GameMode.IRONMAN, p.mode);
	}

	@Test
	void calendarMatchesTheDocumentedEpoch() {
		long epoch = Samples.DATA.epoch();
		assertEquals(new SkyBlockTime(1, 1, 1, 0), SkyBlockTime.at(epoch * 1000, epoch));
		assertEquals(124L * 3_600_000, SkyBlockTime.YEAR, "a SkyBlock year is 5 days and 4 hours");
		SkyBlockTime t = SkyBlockTime.at(SkyBlockTime.millis(epoch, 500, 8, 29) + 1, epoch);
		assertEquals("Autumn 29, Year 500", t.toString());
	}

	@Test
	void fixedAndMayorEvents() {
		var d = Samples.DATA;
		long spooky = SkyBlockTime.millis(d.epoch(), 500, 8, 30);
		var e = EventClock.at(d.events(), d.epoch(), spooky, Set.of());
		assertTrue(e.get("spooky_festival").active());
		assertTrue(e.get("harvest_feast").active());
		assertFalse(e.get("hoppitys_hunt").active());
		assertEquals(501, SkyBlockTime.at(e.get("hoppitys_hunt").from(), d.epoch()).year());
		assertEquals(EventClock.Phase.INACTIVE, e.get("mining_fiesta").phase());
		assertEquals(EventClock.Phase.UNKNOWN, EventClock.at(d.events(), d.epoch(), spooky, null).get("mining_fiesta").phase());
		long early = SkyBlockTime.millis(d.epoch(), 500, 5, 2);
		assertTrue(EventClock.at(d.events(), d.epoch(), early, Set.of("Fishing Festival")).get("fishing_festival").active());
		assertFalse(EventClock.at(d.events(), d.epoch(), early + 5 * SkyBlockTime.DAY, Set.of("Fishing Festival")).get("fishing_festival").active());
	}

	@Test
	void jacobContestsStartAtQuarterPast() {
		var d = Samples.DATA;
		var w = EventClock.at(d.events(), d.epoch(), Instant.parse("2026-12-27T10:20:00Z").toEpochMilli(), null).get("jacobs_contest");
		assertTrue(w.active(), Instant.ofEpochMilli(w.from()).toString());
		assertEquals("2026-12-27T10:15:00Z", Instant.ofEpochMilli(w.from()).toString());
		assertEquals("2026-12-27T10:35:00Z", Instant.ofEpochMilli(w.to()).toString());
	}

	@Test
	void dailyAndCooldownResets() {
		Recurring daily = new Recurring("d", "D", 24, true, 2, "mining", null, "x");
		long noon = Instant.parse("2026-12-27T17:00:00Z").toEpochMilli();
		assertEquals(noon, Resets.availableAt(daily, List.of(noon - 1000), noon));
		assertEquals(Instant.parse("2026-12-28T05:00:00Z").toEpochMilli(), Resets.availableAt(daily, List.of(noon - 1000, noon - 2000), noon));
		assertEquals(0, Resets.used(daily, List.of(noon - 24 * 3_600_000L), noon));
		Recurring cd = new Recurring("c", "C", 48, false, 1, "mining", null, "x");
		assertEquals(noon + 47 * 3_600_000L, Resets.availableAt(cd, List.of(noon - 3_600_000L), noon));
	}

	@Test
	void electionIncludesTheMinister() throws IOException {
		var m = ElectionService.parse("{\"mayor\":{\"name\":\"Aatrox\",\"perks\":[{\"name\":\"Pathfinder\"}],\"minister\":{\"name\":\"Finnegan\",\"perk\":{\"name\":\"Grand Feast\"}}}}");
		assertEquals(Set.of("Pathfinder", "Grand Feast"), m.perks());
		assertThrows(IOException.class, () -> ElectionService.parse("{\"success\":false}"));
		assertThrows(IOException.class, () -> ElectionService.parse("<html>"));
	}

	@Test
	void textHelpers() {
		assertEquals(27, Roman.parse("XXVII"));
		assertEquals(-1, Roman.parse("IIII"));
		assertEquals(-1, Roman.parse("Mix"));
		assertEquals("XLIX", Roman.of(49));
		assertEquals(4_800_000, Text.number("4.8M"));
		assertTrue(Double.isNaN(Text.number("lots")));
		assertEquals("frere jacques", Text.key("Fr\u00e8re Jacques"));
		assertEquals("99.9%", Fmt.percent(0.99999));
		assertEquals("1M", Fmt.compact(999_999));
		assertEquals("12.4k", Fmt.compact(12_400));
	}
}
