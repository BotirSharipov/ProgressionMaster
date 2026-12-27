package dev.progressionmaster.data;

import dev.progressionmaster.ProgressionMaster;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import org.jspecify.annotations.Nullable;

/**
 * Chooses the dataset. A folder placed in {@code config/progressionmaster/dataset/incoming} is validated and, only when
 * it passes, becomes {@code current}; the one before is kept as {@code previous}. Anything broken falls back to the
 * previous update and finally to the data bundled with the mod.
 */
public final class DatasetManager {
	private final Path dir;
	private String origin = "bundled";
	private @Nullable String problem;

	public DatasetManager(Path dir) {
		this.dir = dir;
	}

	/** Where the active dataset came from: "bundled", "update" or "previous update". */
	public String origin() {
		return origin;
	}

	/** Why an update was not used, or null. */
	public @Nullable String problem() {
		return problem;
	}

	public Dataset load() throws DatasetException {
		Dataset bundled = DatasetLoader.bundled();
		installIncoming();
		for (String name : new String[] {"current", "previous"}) {
			Path p = dir.resolve(name);
			if (!Files.isDirectory(p)) {
				continue;
			}
			try {
				Dataset d = DatasetLoader.directory(p);
				// After a mod update the bundled data may be newer than an old download.
				if (d.manifest().generated().compareTo(bundled.manifest().generated()) >= 0) {
					origin = name.equals("current") ? "update" : "previous update";
					return d;
				}
			} catch (DatasetException e) {
				fail(name, e);
			}
		}
		origin = "bundled";
		return bundled;
	}

	private void installIncoming() {
		Path in = dir.resolve("incoming");
		if (!Files.isDirectory(in)) {
			return;
		}
		try {
			DatasetLoader.directory(in);
			Path current = dir.resolve("current");
			Path previous = dir.resolve("previous");
			if (Files.isDirectory(current)) {
				delete(previous);
				Files.move(current, previous);
			}
			Files.move(in, current, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			fail("incoming", e);
		}
	}

	private void fail(String name, IOException e) {
		problem = "Dataset update \"" + name + "\" was not used: " + e.getMessage();
		ProgressionMaster.LOGGER.warn(problem);
	}

	private static void delete(Path p) throws IOException {
		if (!Files.isDirectory(p)) {
			return;
		}
		Files.walkFileTree(p, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
				Files.delete(f);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path d, @Nullable IOException e) throws IOException {
				Files.delete(d);
				return FileVisitResult.CONTINUE;
			}
		});
	}
}
