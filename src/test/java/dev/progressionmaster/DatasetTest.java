package dev.progressionmaster;

import static org.junit.jupiter.api.Assertions.*;

import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.DatasetException;
import dev.progressionmaster.data.DatasetLoader;
import dev.progressionmaster.data.DatasetManager;
import dev.progressionmaster.data.DatasetValidator;
import dev.progressionmaster.data.Objective;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DatasetTest {
	private static final String ROOT = "/assets/progressionmaster/data/";
	private final Dataset data = Samples.DATA;

	private static InputStream raw(String path) {
		return DatasetTest.class.getResourceAsStream(ROOT + path);
	}

	/** Loads the bundled data with one file changed and its checksum updated to match. */
	private static Dataset edited(String file, UnaryOperator<String> edit) throws Exception {
		String before = new String(raw(file).readAllBytes(), StandardCharsets.UTF_8);
		String after = edit.apply(before);
		assertNotEquals(before, after, "the edit must change something");
		String old = sha(before);
		String now = sha(after);
		return DatasetLoader.load(p -> {
			if (p.equals(file)) {
				return new ByteArrayInputStream(after.getBytes(StandardCharsets.UTF_8));
			}
			if (p.equals("manifest.json")) {
				return new ByteArrayInputStream(new String(raw(p).readAllBytes(), StandardCharsets.UTF_8).replace(old, now).getBytes(StandardCharsets.UTF_8));
			}
			return raw(p);
		});
	}

	private static String sha(String s) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void bundledDatasetIsValidAndCoversEveryCategory() {
		assertEquals(List.of(), DatasetValidator.validate(data));
		for (Category c : Category.values()) {
			assertFalse(data.in(c).isEmpty(), c + " has no objectives");
		}
		assertTrue(data.objectives().size() > 2500);
	}

	@Test
	void everyXpTaskHasAtLeastOneObjective() {
		data.tasks().keySet().forEach(t -> assertFalse(data.ofTask(t).isEmpty(), t));
	}

	@Test
	void publishedCapsMatchWhereTheDataIsComplete() {
		for (String t : List.of("skill_level", "collections", "slayer_level", "defeat_slayers", "catacombs_level", "class_level", "hotm", "potm", "crop_upgrades", "crop_milestones",
				"composter", "trophy_fish", "trophy_frogs", "dojo", "chapters", "attributes", "boss_collections", "harp", "fairy_souls", "farming_chips")) {
			int sum = data.ofTask(t).stream().mapToInt(Objective::totalXp).sum();
			assertEquals(data.tasks().get(t).cap(), sum, t);
		}
	}

	@Test
	void sourcesCarryLicenceAndDate() {
		data.sources().forEach(s -> {
			assertFalse(s.license().isBlank());
			assertTrue(s.retrieved().matches("\\d{4}-\\d\\d-\\d\\d"));
		});
		data.objectives().values().forEach(o -> assertTrue(data.sources().stream().anyMatch(s -> s.id().equals(o.source())), o.id()));
	}

	@Test
	void unknownReferenceIsRejected() {
		DatasetException e = assertThrows(DatasetException.class, () -> edited("objectives/mining.json", s -> s.replaceFirst("\"obj\":\"mining.hotm\"", "\"obj\":\"mining.nope\"")));
		assertTrue(e.getMessage().contains("mining.nope"), e.getMessage());
	}

	@Test
	void circularDependencyIsRejected() {
		DatasetException e = assertThrows(DatasetException.class, () -> edited("objectives/skills.json",
				s -> s.replaceFirst("\"id\":\"skill.foraging\",", "\"id\":\"skill.foraging\",\"req\":[{\"obj\":\"area.moonglade_marsh\",\"at\":1}],")));
		assertTrue(e.getMessage().contains("Circular"), e.getMessage());
	}

	@Test
	void changedFileFailsTheChecksum() {
		assertThrows(DatasetException.class, () -> DatasetLoader.load(p -> p.equals("tasks.json") ? new ByteArrayInputStream("[]".getBytes(StandardCharsets.UTF_8)) : raw(p)));
	}

	@Test
	void missingFileAndGarbageFailCleanly() {
		assertThrows(DatasetException.class, () -> DatasetLoader.load(p -> null));
		assertThrows(DatasetException.class, () -> DatasetLoader.load(p -> new ByteArrayInputStream("not json".getBytes(StandardCharsets.UTF_8))));
	}

	private static void copyTo(Path dir) throws IOException {
		for (String f : Samples.DATA.manifest().files().keySet()) {
			Files.createDirectories(dir.resolve(f).getParent());
			Files.write(dir.resolve(f), raw(f).readAllBytes());
		}
		Files.write(dir.resolve("manifest.json"), raw("manifest.json").readAllBytes());
	}

	@Test
	void updateIsInstalledAndABrokenOneFallsBack(@TempDir Path dir) throws Exception {
		DatasetManager m = new DatasetManager(dir);
		m.load();
		assertEquals("bundled", m.origin());

		copyTo(dir.resolve("incoming"));
		m = new DatasetManager(dir);
		m.load();
		assertEquals("update", m.origin());
		assertFalse(Files.exists(dir.resolve("incoming")));

		copyTo(dir.resolve("incoming"));
		Files.writeString(dir.resolve("incoming/tasks.json"), "[]");
		m = new DatasetManager(dir);
		m.load();
		assertEquals("update", m.origin(), "the working dataset stays active");
		assertNotNull(m.problem());

		copyTo(dir.resolve("previous"));
		Files.writeString(dir.resolve("current/tasks.json"), "[]");
		m = new DatasetManager(dir);
		m.load();
		assertEquals("previous update", m.origin());
	}
}
