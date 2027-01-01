package dev.progressionmaster;

import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.client.App;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.track.MenuSnapshot;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Profile switches while results, saves and menus are still in flight. The test plays the client thread itself. */
class ProfileContextTest {
	static final UUID ACCOUNT = UUID.fromString("00000000-0000-4000-8000-00000000000a");
	static final String ID_1 = "11111111-1111-4111-8111-111111111111";
	static final String ID_2 = "22222222-2222-4222-8222-222222222222";
	@TempDir
	Path dir;
	private final BlockingQueue<Runnable> client = new LinkedBlockingQueue<>();
	private final List<String> notices = new ArrayList<>();
	private App app;

	@BeforeEach
	void start() throws Exception {
		app = new App(dir, client::add, (a, b) -> notices.add(a + ": " + b));
		app.config().prices = false;
		app.config().election = false;
		app.setAccount(ACCOUNT);
	}

	@AfterEach
	void stop() {
		app.close();
	}

	/** Starts a computation and waits for its result without delivering it. */
	private Runnable computed() throws InterruptedException {
		for (int i = 0; i < 4; i++) {
			app.tick(false);
		}
		Runnable r = client.poll(20, TimeUnit.SECONDS);
		assertNotNull(r, "no result arrived");
		return r;
	}

	private static MenuSnapshot skills(int combat) {
		return Samples.menu("Your Skills", Samples.slot(19, "Combat " + combat, "Progress to Level X: 0%"));
	}

	private void seconds(int n) {
		for (int i = 0; i < n * 20; i++) {
			app.tick(true);
			for (Runnable r = client.poll(); r != null; r = client.poll()) {
				r.run();
			}
		}
	}

	@Test
	void aProfileIsImportedOnceByItself() throws Exception {
		var requests = new java.util.concurrent.atomic.AtomicInteger();
		var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
		byte[] body = java.nio.file.Files.readAllBytes(Path.of("src/test/resources/api/mango.json"));
		server.createContext("/", x -> {
			requests.incrementAndGet();
			x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
			x.sendResponseHeaders(200, body.length);
			x.getResponseBody().write(body);
			x.close();
		});
		server.start();
		try {
			app.config().syncUrl = "http://127.0.0.1:" + server.getAddress().getPort();
			app.onChat("You are playing on profile: Mango");
			seconds(2);
			assertFalse(app.sync.running(), "the id has not arrived yet");
			app.config().autoImport = false;
			app.onChat("Profile ID: " + ID_1);
			seconds(2);
			assertFalse(app.sync.running(), "turned off");
			app.config().autoImport = true;
			seconds(1);
			long end = System.currentTimeMillis() + 20_000;
			while (app.profile().sync == null && System.currentTimeMillis() < end) {
				Thread.sleep(20);
				seconds(1);
			}
			assertNotNull(app.profile().sync, String.valueOf(app.sync.error()));
			assertEquals(1, requests.get());
			restart();
			app.config().syncUrl = "http://127.0.0.1:" + server.getAddress().getPort();
			app.onChat("You are playing on profile: Mango");
			app.onChat("Profile ID: " + ID_1);
			seconds(3);
			assertFalse(app.sync.running());
			assertEquals(1, requests.get(), "already imported");
		} finally {
			server.stop(0);
		}
	}

	@Test
	void aFailedAutomaticImportIsNotRepeated() throws Exception {
		app.config().syncUrl = "http://127.0.0.1:1";
		app.onChat("You are playing on profile: Mango");
		app.onChat("Profile ID: " + ID_1);
		seconds(1);
		long end = System.currentTimeMillis() + 20_000;
		while (app.sync.error() == null && System.currentTimeMillis() < end) {
			Thread.sleep(20);
			seconds(1);
		}
		assertNotNull(app.sync.error());
		long next = app.sync.nextAt();
		seconds(5);
		assertEquals(next, app.sync.nextAt());
		assertNull(app.profile().sync);
	}

	private void restart() throws Exception {
		app.close();
		client.clear();
		start();
	}

	private ProfileData stored(String name) {
		return app.profiles.all().stream().filter(p -> p.name.equals(name)).findFirst().orElseThrow();
	}

	@Test
	void lateResultOfTheOldProfileIsNeverShown() throws Exception {
		app.onChat("You are playing on profile: Mango");
		app.onMenu(skills(40));
		Runnable mango = computed();
		app.onChat("Your profile was changed to: Apple");
		mango.run();
		assertTrue(app.view() == null || app.view().profile.name.equals("Apple"), "Mango's results were shown for Apple");
	}

	@Test
	void switchingSavesTheOldProfileFirst() throws Exception {
		app.onChat("You are playing on profile: Mango");
		app.onMenu(skills(40));
		app.onChat("Your profile was changed to: Apple");
		restart();
		assertEquals(40, stored("Mango").value("skill.combat").value());
	}

	@Test
	void finishedGoalIsStoredInTheRealProfile() throws Exception {
		app.onChat("You are playing on profile: Mango");
		app.onMenu(skills(40));
		app.addGoal(app.data.objective("skill.combat"), 30);
		computed().run();
		assertTrue(app.profile().goals.getFirst().completed > 0);
		restart();
		assertTrue(stored("Mango").goals.getFirst().completed > 0, "completion was lost on restart");
	}

	@Test
	void workerNeverSharesMutableGoals() throws Exception {
		app.onChat("You are playing on profile: Mango");
		app.addGoal(app.data.objective("skill.combat"), 30);
		computed().run();
		Goal copy = app.view().profile.goals.getFirst();
		assertNotSame(app.profile().goals.getFirst(), copy);
	}

	@Test
	void anotherAccountNeverReceivesTheData() throws Exception {
		app.onChat("You are playing on profile: Mango");
		app.onMenu(skills(40));
		Runnable result = computed();
		app.setAccount(UUID.fromString("00000000-0000-4000-8000-00000000000b"));
		result.run();
		assertNull(app.view());
		assertTrue(app.profiles.all().isEmpty());
		app.onMenu(skills(50));
		assertTrue(app.profile().values.isEmpty());
		restart();
		assertEquals(40, stored("Mango").value("skill.combat").value());
	}

	@Test
	void idIsAttachedToTheExistingNameOnlyProfile() throws Exception {
		app.onChat("You are playing on profile: Mango");
		app.onMenu(skills(40));
		app.onChat("Profile ID: " + ID_1);
		assertEquals(40, app.profile().value("skill.combat").value(), "existing progress is kept");
		restart();
		assertEquals(ID_1, stored("Mango").profileId);
	}

	@Test
	void reusedNameBecomesASeparateProfile() throws Exception {
		app.onChat("You are playing on profile: Mango");
		app.onChat("Profile ID: " + ID_1);
		app.onMenu(skills(40));
		restart();
		app.onChat("You are playing on profile: Mango");
		app.onChat("Profile ID: " + ID_2);
		assertTrue(app.profile().values.isEmpty(), "a new profile with an old name starts empty");
		app.onMenu(skills(3));
		restart();
		assertEquals(2, app.profiles.all().size());
		app.onChat("You are playing on profile: Mango");
		app.onMenu(skills(9));
		assertFalse(app.profiles.tracking(), "two profiles share the name, so nothing counts before the id");
		app.onChat("Profile ID: " + ID_1);
		assertEquals(40, app.profile().value("skill.combat").value());
	}

	@Test
	void adoptionIsUndoneWhenTheTotalsContradictIt() {
		app.createProfile("Mango");
		app.setSkyBlockXp(20_000);
		app.onChat("You are playing on profile: Mango");
		app.onChat("Profile ID: " + ID_1);
		app.onTab(List.of("SB Level: [3] 20/100 XP"));
		assertEquals(320, app.profile().skyblockXp);
		assertEquals(ID_1, app.profile().profileId);
		ProfileData old = app.profiles.all().stream().filter(p -> p.skyblockXp == 20_000).findFirst().orElseThrow();
		assertNull(old.profileId, "the old profile keeps its data and gives the id back");
	}

	@Test
	void laggingTabListDoesNotSwitchBack() {
		app.onChat("You are playing on profile: Apple");
		app.onTab(List.of("Profile: Mango"));
		app.onTab(List.of("Profile: Mango"));
		assertEquals("Apple", app.profile().name);
		app.onTab(List.of("Profile: Apple"));
		app.onTab(List.of("Profile: Mango"));
		assertEquals("Apple", app.profile().name, "the count starts over");
		app.onTab(List.of("Profile: Mango"));
		app.onTab(List.of("Profile: Mango"));
		assertEquals("Mango", app.profile().name);
	}

	@Test
	void switchingBackRestoresGoalsAndHistory() throws Exception {
		app.onChat("You are playing on profile: Mango");
		app.addGoal(app.data.objective("skill.combat"), 60);
		app.onMenu(skills(20));
		computed().run();
		app.onChat("Your profile was changed to: Apple");
		app.onChat("Your profile was changed to: Mango");
		assertEquals(1, app.profile().goals.size());
		assertEquals(1, app.profile().history.size());
		assertNull(app.view(), "results have to be worked out again");
	}

	@Test
	void mirroredTabListOfTheRiftKeepsTheProfile() {
		app.onChat("You are playing on profile: Kiwi");
		app.onChat("Profile ID: " + ID_1);
		for (int i = 0; i < 5; i++) {
			app.onTab(List.of("Profile: iwiK", "SB Level: [343] 37/100 XP"));
		}
		assertEquals("Kiwi", app.profile().name);
		assertEquals(ID_1, app.profile().profileId);
		assertEquals(1, app.profiles.all().size());
	}
}
