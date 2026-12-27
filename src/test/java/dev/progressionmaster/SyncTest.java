package dev.progressionmaster;

import static dev.progressionmaster.Samples.DATA;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.progressionmaster.data.ApiMap;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.OwnedItem;
import dev.progressionmaster.profile.ProfileContext;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.ProfileManager;
import dev.progressionmaster.storage.SaveQueue;
import dev.progressionmaster.sync.InventoryDecoder;
import dev.progressionmaster.sync.MenuChecklist;
import dev.progressionmaster.sync.ProfileImport;
import dev.progressionmaster.sync.ProfilePayload;
import dev.progressionmaster.sync.ProfileSyncService;
import dev.progressionmaster.sync.ProgressionDataMapper;
import dev.progressionmaster.sync.SyncException;
import dev.progressionmaster.sync.SyncReport;
import dev.progressionmaster.track.Reading;
import dev.progressionmaster.track.Tracker;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Imports recorded answers of the backend, which itself ran against an invented Hypixel API. This proves the mapping of
 * documented field shapes, not that a live request works.
 */
class SyncTest {
	private static final String ACCOUNT = "00000000-0000-4000-8000-00000000000a";
	private static final String MANGO = "11111111-1111-4111-8111-111111111111";
	@TempDir
	Path dir;
	private SaveQueue saves;
	private ProfileManager profiles;
	private Tracker tracker;
	private long now;

	@BeforeEach
	void setUp() throws Exception {
		saves = new SaveQueue();
		profiles = new ProfileManager(dir, saves);
		profiles.setAccount(ACCOUNT);
		tracker = new Tracker(DATA);
		now = payload("mango").fetchedAt() + 60_000;
	}

	@AfterEach
	void close() {
		saves.close();
	}

	static String json(String name) throws IOException {
		try (var in = SyncTest.class.getResourceAsStream("/api/" + name + ".json")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	static ProfilePayload payload(String name) throws IOException {
		return ProfilePayload.parse(json(name));
	}

	static ProgressionDataMapper.Result map(String name) throws IOException {
		return new ProgressionDataMapper(DATA).map(payload(name));
	}

	private static JsonObject edited(String name) throws IOException {
		return JsonParser.parseString(json(name)).getAsJsonObject();
	}

	private static ProgressionDataMapper.Result map(JsonObject o) throws IOException {
		return new ProgressionDataMapper(DATA).map(ProfilePayload.parse(o.toString()));
	}

	private static Map<String, Reading.Value> values(ProgressionDataMapper.Result r) {
		Map<String, Reading.Value> out = new java.util.HashMap<>();
		r.reading().values.forEach(v -> out.put(v.objective(), v));
		return out;
	}

	private SyncReport apply(String name) throws IOException {
		return ProfileImport.apply(profiles, tracker, payload(name), map(name), now);
	}

	// ---- mapping

	@Test
	void everyMappedFieldOfAFullProfileIsRead() throws IOException {
		var r = map("mango");
		var v = values(r);
		List<String> unread = new ArrayList<>();
		for (ApiMap.Rule rule : DATA.api().rules()) {
			// These say nothing when the entry is missing, on purpose.
			if (rule.obj() != null && !Set.of("status", "tutorial", "contact").contains(rule.op()) && !v.containsKey(rule.obj()) && !r.reading().tiers.containsKey(rule.obj())) {
				unread.add(rule.op() + " " + rule.obj() + " " + rule.path());
			}
		}
		assertEquals(List.of(), unread.subList(0, Math.min(15, unread.size())), unread.size() + " rules read nothing");
		assertEquals("Imported", r.report().sections.get("Fishing").state(), "trophy fish have several rarities each but count once");
	}

	@Test
	void valuesNeverExceedWhatExists() throws IOException {
		for (String name : List.of("mango", "apple", "kiwi", "peach", "pear")) {
			for (var v : map(name).reading().values) {
				Objective o = DATA.objective(v.objective());
				assertNotNull(o, v.objective());
				assertTrue(v.value() >= 0 && Double.isFinite(v.value()), o.id());
				if (o.type() == Objective.Type.LEVEL || o.type() == Objective.Type.PERK || o.type() == Objective.Type.ITEM || o.type() == Objective.Type.PET) {
					assertTrue(v.value() <= o.max(), o.id() + " " + v.value() + " of " + o.max());
				}
			}
		}
	}

	@Test
	void levelsComeFromTotalExperience() throws IOException {
		JsonObject o = edited("mango");
		JsonObject xp = o.getAsJsonObject("member").getAsJsonObject("player_data").getAsJsonObject("experience");
		Objective combat = DATA.objective("skill.combat");
		xp.addProperty("SKILL_COMBAT", (combat.curve()[23] + combat.curve()[24]) / 2);
		assertEquals(24.5, values(map(o)).get("skill.combat").value(), 1e-9);
		xp.addProperty("SKILL_COMBAT", 1e12);
		assertEquals(combat.max(), values(map(o)).get("skill.combat").value());
	}

	@Test
	void newProfileHasConfirmedZerosWhereTheMapExists() throws IOException {
		JsonObject o = edited("pear");
		JsonObject player = o.getAsJsonObject("member").getAsJsonObject("player_data");
		player.add("experience", new JsonObject());
		assertEquals(0, values(map(o)).get("skill.combat").value());
		player.remove("experience");
		assertNull(values(map(o)).get("skill.combat"), "a missing section is unknown, not zero");
	}

	@Test
	void hiddenSectionsStayUnknownAndAreExplained() throws IOException {
		var r = map("lemon");
		var v = values(r);
		assertNull(v.get("skill.combat"));
		assertNull(v.get("collection.wheat"));
		assertTrue(v.keySet().stream().noneMatch(k -> k.startsWith("museum.") || k.startsWith("garden.") && !k.equals("garden.dna") || k.startsWith("accessory.")));
		assertTrue(r.gear().isEmpty());
		SyncReport.Section museum = r.report().sections.get("Museum");
		assertEquals("Unavailable", museum.state());
		assertTrue(museum.reason().contains("hidden"), museum.reason());
		assertTrue(r.report().notes.stream().anyMatch(n -> n.contains("inventory API")));
	}

	@Test
	void cooperativeProgressIsShared() throws IOException {
		var r = map("mango");
		assertTrue(r.reading().coop);
		assertTrue(r.reading().tiers.get("minion.wheat").contains(12), "crafted by a co-op member");
	}

	@Test
	void minionTiersMayHaveGaps() throws IOException {
		apply("mango");
		ProfileData p = profiles.active();
		assertTrue(p.extraTiers.get("minion.wheat").contains(12));
		assertTrue(p.value("minion.wheat").value() < 12);
		var s = Samples.evaluate(p).of("minion.wheat");
		assertEquals(s.reached() + s.extra().size(), s.finished());
		assertTrue(s.xpEarned() > 0);
	}

	@Test
	void modesAreMappedAndUnknownOnesAreNotGuessed() throws IOException {
		assertEquals(GameMode.CLASSIC, payload("mango").profile().mode());
		assertEquals(GameMode.IRONMAN, payload("apple").profile().mode());
		assertEquals(GameMode.STRANDED, payload("kiwi").profile().mode());
		assertEquals(GameMode.BINGO, payload("peach").profile().mode());
		assertNull(payload("zucchini").profile().mode());
		SyncReport r = apply("zucchini");
		assertTrue(r.notes.stream().anyMatch(n -> n.contains("some_new_mode")));
		assertFalse(profiles.active().modeConfirmed);
	}

	@Test
	void unexpectedTypesLoseOnlyThatField() throws IOException {
		JsonObject o = edited("mango");
		JsonObject m = o.getAsJsonObject("member");
		m.getAsJsonObject("player_data").addProperty("experience", "soon");
		m.addProperty("trophy_fish", 3);
		m.getAsJsonObject("pets_data").addProperty("pets", true);
		var v = values(map(o));
		assertNull(v.get("skill.combat"));
		assertNotNull(v.get("collection.wheat"));
		assertNotNull(v.get("slayer.zombie"));
	}

	// ---- items

	@Test
	void inventoriesAreDecodedWithTheirUpgrades() throws IOException {
		var r = map("mango");
		OwnedItem blade = r.gear().values().stream().flatMap(List::stream).filter(i -> i.id().equals("HYPERION")).findFirst().orElseThrow();
		assertEquals("heroic", blade.reforge());
		assertEquals(5, blade.stars());
		assertEquals(10, blade.potato());
		assertTrue(blade.recomb());
		assertEquals(Map.of("ultimate_wise", 5, "sharpness", 6), blade.enchants());
		assertEquals(1, blade.gems());
		assertEquals(1, values(r).get("accessory.farming_talisman").value());
		assertTrue(r.gear().values().stream().flatMap(List::stream).anyMatch(i -> i.id().equals("ROGUE_SWORD")), "backpacks");
		assertTrue(r.report().notes.stream().anyMatch(n -> n.contains("could not be decoded")), "the damaged vault is reported");
	}

	@Test
	void damagedItemDataIsRejectedNotFatal() {
		for (String bad : new String[] {"!!!", "AAAA", "H4sIAAAAAAAA"}) {
			assertThrows(IOException.class, () -> InventoryDecoder.decode(bad));
		}
		assertDoesNotThrow(() -> assertTrue(InventoryDecoder.decode("").isEmpty()));
	}

	// ---- storing

	@Test
	void importsCreateNoMilestonesOrSessionProgress() throws IOException {
		SyncReport r = apply("mango");
		ProfileData p = profiles.active();
		assertEquals(MANGO, p.profileId);
		assertTrue(r.objectives > 1500, "only " + r.objectives);
		assertTrue(r.updated > 1500);
		assertEquals(0, tracker.sessionXp());
		assertTrue(p.milestones.isEmpty());
		assertTrue(p.rates.isEmpty());
		assertEquals(Origin.API, p.value("skill.combat").origin());
		assertEquals(1_234_567.8, p.balances.get("Purse").value(), 1e-6);
	}

	@Test
	void theFirstRealTotalIsNotShownAsAGain() throws IOException {
		profiles.detected("Mango");
		profiles.active().addSnapshot(new dev.progressionmaster.profile.Snapshot(1, 120, Map.of()));
		apply("mango");
		assertTrue(profiles.active().history.isEmpty());
	}

	@Test
	void repeatedImportChangesNothing() throws IOException {
		apply("mango");
		profiles.active().sync = null;
		String before = profiles.serialize(profiles.active());
		SyncReport again = apply("mango");
		assertEquals(0, again.updated);
		assertEquals(List.of(), again.conflicts);
		profiles.active().sync = null;
		assertEquals(before, profiles.serialize(profiles.active()));
	}

	@Test
	void anOldAnswerCannotUndoNewerProgress() throws IOException {
		long fetched = payload("mango").fetchedAt();
		profiles.detected("Mango");
		ProfileData p = profiles.active();
		Reading live = new Reading();
		live.set("skill.combat", 60);
		live.set("mining.perk.mining_speed", 0);
		live.balances.put("Purse", 5.0);
		live.skyblockXp = 20_000;
		tracker.apply(p, live, Origin.MENU, fetched + 30_000);
		SyncReport r = apply("mango");
		assertSame(p, profiles.active());
		assertEquals(60, p.value("skill.combat").value());
		assertEquals(5, p.balances.get("Purse").value(), "spent since the answer was made");
		assertEquals(0, p.value("mining.perk.mining_speed").value(), "reset since the answer was made");
		assertTrue(r.conflicts.isEmpty(), "being behind is not a conflict: " + r.conflicts);
	}

	@Test
	void manualEntriesAreKeptAndReported() throws IOException {
		profiles.detected("Mango");
		ProfileData p = profiles.active();
		tracker.setManually(p, DATA.objective("skill.combat"), 60, 1);
		SyncReport r = apply("mango");
		assertEquals(60, p.value("skill.combat").value());
		SyncReport.Conflict c = r.conflicts.stream().filter(x -> x.objective().equals("skill.combat")).findFirst().orElseThrow();
		assertEquals(60, c.kept());
		tracker.accept(p, c);
		assertEquals(c.other(), p.value("skill.combat").value());
		assertEquals(Origin.API, p.value("skill.combat").origin());
	}

	@Test
	void profilesAndAccountsNeverMix() throws IOException {
		apply("mango");
		ProfileData mango = profiles.active();
		apply("apple");
		assertNotSame(mango, profiles.active());
		assertEquals(GameMode.IRONMAN, profiles.active().mode);
		assertEquals(GameMode.CLASSIC, mango.mode);
		profiles.setAccount("00000000-0000-4000-8000-00000000000b");
		assertFalse(profiles.hasProfile());
		assertNull(profiles.byId(MANGO));
	}

	@Test
	void aReusedNameStartsASeparateProfile() throws IOException {
		profiles.detected("Mango");
		ProfileData old = profiles.active();
		old.skyblockXp = 58_000;
		apply("mango");
		assertNotSame(old, profiles.active());
		assertNull(old.profileId);
		assertEquals(58_000, old.skyblockXp);
	}

	// ---- service

	private record Outcome(ProfileSyncService service, List<URI> asked, AtomicReference<ProfilePayload> got) {
	}

	private Outcome run(ProfileSyncService.Transport transport, java.util.function.Supplier<ProfileContext> context) throws Exception {
		var queue = new LinkedBlockingQueue<Runnable>();
		List<URI> asked = java.util.Collections.synchronizedList(new ArrayList<>());
		AtomicReference<ProfilePayload> got = new AtomicReference<>();
		ProfileSyncService s = new ProfileSyncService(DATA, u -> {
			asked.add(u);
			return transport.get(u);
		}, queue::add);
		assertNull(s.start("https://backend.test/", ACCOUNT, "Mango", context, (p, r) -> got.set(p), 1));
		while (s.running()) {
			Runnable r = queue.poll(10, TimeUnit.SECONDS);
			assertNotNull(r, "no answer");
			r.run();
		}
		s.close();
		return new Outcome(s, asked, got);
	}

	private static String answer(URI u) throws IOException {
		return json(u.getPath().startsWith("/v1/profiles/") ? "profiles" : "mango");
	}

	@Test
	void serviceFindsTheProfileThenImportsIt() throws Exception {
		Outcome o = run(SyncTest::answer, profiles::context);
		assertEquals(ProfileSyncService.Phase.DONE, o.service.phase());
		assertEquals(List.of("https://backend.test/v1/profiles/" + ACCOUNT, "https://backend.test/v1/sync/" + ACCOUNT + "/" + MANGO), o.asked.stream().map(URI::toString).toList());
		assertEquals("Mango", o.got.get().profile().name());
		SyncException again = o.service.start("https://backend.test", ACCOUNT, null, profiles::context, (p, r) -> { }, 2);
		assertEquals(SyncException.Code.RATE_LIMITED, again.code());
	}

	@Test
	void anAnswerAfterAProfileSwitchIsDropped() throws Exception {
		Outcome o = run(u -> {
			if (u.getPath().startsWith("/v1/sync/")) {
				profiles.detected("Apple");
			}
			return answer(u);
		}, profiles::context);
		assertNull(o.got.get());
		assertEquals(SyncException.Code.CONTEXT_CHANGED, o.service.error().code());
	}

	@Test
	void failuresAreReportedAndChangeNothing() throws Exception {
		Map<String, SyncException.Code> cases = Map.of("{\"ok\":false,\"error\":{\"code\":\"rate_limited\",\"retryAfter\":120}}", SyncException.Code.RATE_LIMITED, "{\"ok\":false,\"error\":{\"code\":\"not_configured\"}}",
				SyncException.Code.NOT_CONFIGURED, "{\"ok\":false,\"error\":{\"code\":\"no_profiles\"}}", SyncException.Code.NO_PROFILES, "<html>", SyncException.Code.MALFORMED, "{\"ok\":true}", SyncException.Code.MALFORMED, "[]",
				SyncException.Code.MALFORMED, "{\"ok\":false,\"error\":{\"code\":\"upstream_unavailable\"}}", SyncException.Code.UPSTREAM);
		for (var c : cases.entrySet()) {
			Outcome o = run(u -> c.getKey(), profiles::context);
			assertEquals(c.getValue(), o.service.error().code(), c.getKey());
			assertNull(o.got.get());
		}
		assertEquals(SyncException.Code.UNREACHABLE, run(u -> {
			throw new IOException("offline");
		}, profiles::context).service.error().code());
		assertFalse(profiles.hasProfile());
	}

	@Test
	void answersForAnotherAccountOrNewerFormatAreRefused() throws Exception {
		Outcome o = run(u -> answer(u).replace("\"account\":\"" + ACCOUNT, "\"account\":\"" + ACCOUNT.replace('a', 'b')), profiles::context);
		assertEquals(SyncException.Code.MALFORMED, o.service.error().code());
		assertThrows(SyncException.class, () -> ProfilePayload.parse(json("mango").replace("\"schema\":1", "\"schema\":2")));
	}

	@Test
	void importIsOffWithoutAnAddressAndNeedsHttps() {
		assertNull(ProfileSyncService.base(""));
		assertNull(ProfileSyncService.base("http://example.com"));
		assertNull(ProfileSyncService.base("https://user:pw@example.com"));
		assertNull(ProfileSyncService.base("file:///etc/passwd"));
		assertNotNull(ProfileSyncService.base("https://example.workers.dev/"));
		assertNotNull(ProfileSyncService.base("http://127.0.0.1:8787"));
		ProfileSyncService s = new ProfileSyncService(DATA, u -> fail("no request allowed"), Runnable::run);
		assertEquals(SyncException.Code.DISABLED, s.start("", ACCOUNT, null, profiles::context, (p, r) -> { }, 1).code());
		s.close();
	}

	@Test
	void checklistOnlyListsMenusThatStillHelp() throws IOException {
		var empty = MenuChecklist.of(Samples.evaluate(Samples.unsynced()));
		assertTrue(empty.stream().noneMatch(MenuChecklist.Entry::done));
		apply("mango");
		var after = MenuChecklist.of(Samples.evaluate(profiles.active()));
		assertTrue(after.stream().filter(e -> List.of("Your Skills", "Collections", "Your Museum, every category", "Bestiary").contains(e.menu())).allMatch(MenuChecklist.Entry::done), after.toString());
		assertTrue(after.stream().anyMatch(e -> !e.done()), "not everything is in the API");
	}

	@Test
	void everyKnownObjectiveOfTheChecklistExists() {
		for (var e : MenuChecklist.of(Samples.evaluate(Samples.unsynced()))) {
			assertTrue(e.total() > 0, e.menu());
		}
	}
}
