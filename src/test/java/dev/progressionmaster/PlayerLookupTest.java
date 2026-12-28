package dev.progressionmaster;

import static dev.progressionmaster.Samples.DATA;
import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.sync.PlayerLookup;
import dev.progressionmaster.sync.ProfilePayload;
import dev.progressionmaster.sync.ProfileSyncService;
import dev.progressionmaster.sync.SyncException;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Lookups of other players against recorded answers for an invented account. */
class PlayerLookupTest {
	private static final String ID = "00000000-0000-4000-8000-00000000000a";
	private static final String URL = "https://backend.test";
	private static final String NAME = "https://api.mojang.com/users/profiles/minecraft/";
	private final LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
	private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
	private final List<PlayerLookup.Found> found = new ArrayList<>();
	private ProfileSyncService.Transport transport = PlayerLookupTest::answer;
	private final PlayerLookup lookup = new PlayerLookup(DATA, u -> {
		asked.add(u.toString());
		return transport.get(u);
	}, queue::add);

	@AfterEach
	void close() {
		lookup.close();
	}

	private static String answer(URI u) throws IOException {
		if (u.getHost().equals("api.mojang.com")) {
			return u.getPath().toLowerCase().endsWith("/tester") ? "{\"id\":\"" + ID.replace("-", "") + "\",\"name\":\"Tester\"}"
					: "{\"path\":\"x\",\"errorMessage\":\"Couldn't find any profile with name x\"}";
		}
		if (u.getPath().startsWith("/v1/profiles/")) {
			return SyncTest.json("profiles");
		}
		for (ProfilePayload.Listed p : ProfilePayload.profiles(SyncTest.json("profiles"))) {
			if (u.getPath().endsWith(p.id())) {
				return SyncTest.json(p.name().toLowerCase());
			}
		}
		throw new IOException("unexpected " + u);
	}

	private void run(String player, String profile, long now) throws Exception {
		lookup.start(URL, player, null, profile, found::add, now);
		finish();
	}

	private void finish() throws Exception {
		while (lookup.running()) {
			Runnable r = queue.poll(10, TimeUnit.SECONDS);
			assertNotNull(r, "no answer");
			r.run();
		}
	}

	private SyncException.Code error() {
		return lookup.error() == null ? null : lookup.error().code();
	}

	@Test
	void findsTheSelectedProfileOfAPlayer() throws Exception {
		run("tester", null, 1);
		assertNull(lookup.error());
		assertEquals(3, asked.size());
		assertEquals(NAME + "tester", asked.getFirst());
		PlayerLookup.Found f = found.getFirst();
		assertEquals("Tester", f.player(), "the real spelling is shown");
		assertEquals("Mango", f.profile().name());
		assertEquals(7, f.profiles().size());
		assertTrue(f.data().values.size() > 1000);
		assertTrue(f.data().milestones.isEmpty());
		assertTrue(f.data().skyblockXp > 0);
	}

	@Test
	void findsANamedProfileInAnyCase() throws Exception {
		run("Tester", "kIWI", 1);
		assertEquals("Kiwi", found.getFirst().profile().name());
	}

	@Test
	void anUnknownProfileNamesTheOnesThatExist() throws Exception {
		run("Tester", "Banana", 1);
		assertEquals(SyncException.Code.NOT_FOUND, error());
		assertTrue(lookup.error().getMessage().contains("Mango"), lookup.error().getMessage());
		assertEquals(7, lookup.profiles("TESTER").size());
		assertTrue(found.isEmpty());
	}

	@Test
	void anUnknownPlayerIsNotAskedAboutAtTheBackend() throws Exception {
		run("nobody", null, 1);
		assertEquals(SyncException.Code.NOT_FOUND, error());
		assertEquals(1, asked.size());
	}

	@Test
	void badInputOrNoAddressRequestsNothing() {
		for (String s : List.of("", "a b", "../x", "name?x=1", "seventeen_letters")) {
			lookup.start(URL, s, null, null, found::add, 1);
			assertEquals(SyncException.Code.INVALID_REQUEST, error(), s);
		}
		lookup.start("", "Tester", null, null, found::add, 1);
		assertEquals(SyncException.Code.DISABLED, error());
		assertTrue(asked.isEmpty());
	}

	@Test
	void repeatedLookupsUseWhatIsKnownForTenMinutes() throws Exception {
		run("Tester", null, 1);
		run("TESTER", "mango", 2);
		assertEquals(2, found.size());
		assertEquals(3, asked.size(), "the same profile is not requested again");
		run("Tester", "Kiwi", 3);
		assertEquals(4, asked.size(), "only the other profile is requested");
		run("Tester", null, 11 * 60_000);
		assertEquals(7, asked.size());
	}

	@Test
	void aKnownAccountSkipsTheNameLookup() throws Exception {
		lookup.start(URL, "Tester", ID, null, found::add, 1);
		finish();
		assertEquals(2, asked.size());
		assertEquals(1, found.size());
	}

	@Test
	void theNewestLookupWins() throws Exception {
		lookup.start(URL, "Tester", null, "Mango", found::add, 1);
		run("Tester", "Kiwi", 2);
		assertEquals(List.of("Kiwi"), found.stream().map(f -> f.profile().name()).toList());
		lookup.start(URL, "Tester", null, "Pear", found::add, 3);
		lookup.cancel();
		for (Runnable r; (r = queue.poll(300, TimeUnit.MILLISECONDS)) != null;) {
			r.run();
		}
		assertEquals(1, found.size());
		assertEquals(PlayerLookup.Phase.IDLE, lookup.phase());
	}

	@Test
	void lookupsAreLimited() throws Exception {
		for (int i = 0; i < 5; i++) {
			run("nobody" + i, null, 1);
		}
		run("nobody9", null, 1000);
		assertEquals(SyncException.Code.RATE_LIMITED, error());
		assertTrue(lookup.error().retryAfterMillis() > 0);
		assertEquals(5, asked.size());
		run("Tester", null, 60_001);
		assertEquals(1, found.size());
	}

	@Test
	void failuresAreExplained() throws Exception {
		transport = u -> {
			throw new IOException("offline");
		};
		run("Tester", null, 1);
		assertEquals(SyncException.Code.UNREACHABLE, error());
		transport = u -> "<html>";
		run("Tester", null, 2);
		assertEquals(SyncException.Code.MALFORMED, error());
		transport = u -> u.getHost().equals("backend.test") ? "{\"ok\":false,\"error\":{\"code\":\"not_configured\"}}" : answer(u);
		run("Tester", null, 3);
		assertEquals(SyncException.Code.NOT_CONFIGURED, error());
		transport = u -> answer(u).replace("\"account\":\"" + ID, "\"account\":\"" + ID.replace('a', 'b'));
		run("Tester", null, 4);
		assertEquals(SyncException.Code.MALFORMED, error(), "an answer about someone else is refused");
	}
}
