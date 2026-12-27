package dev.progressionmaster.storage;

import dev.progressionmaster.ProgressionMaster;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Writes files in order on one background thread; repeated saves of a file collapse into the latest one. */
public final class SaveQueue implements AutoCloseable {
	private final Map<Path, String> pending = new ConcurrentHashMap<>();
	private final Map<Path, String> failed = new ConcurrentHashMap<>();
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "ProgressionMaster-IO");
		t.setDaemon(true);
		return t;
	});

	public void save(Path file, String json) {
		failed.remove(file);
		if (pending.put(file, json) == null) {
			executor.execute(() -> flush(file));
		}
	}

	private void flush(Path file) {
		String json = pending.remove(file);
		if (json == null) {
			return;
		}
		try {
			JsonStore.write(file, json);
			failed.remove(file);
		} catch (IOException e) {
			ProgressionMaster.LOGGER.error("Could not save {}", file, e);
			// Keep the text unless something newer is already waiting; the next save or the shutdown tries again.
			failed.putIfAbsent(file, json);
		}
	}

	@Override
	public void close() {
		// Runs after everything already queued, so a write that is failing right now is retried too.
		executor.execute(() -> failed.forEach((file, json) -> {
			if (failed.remove(file, json) && !pending.containsKey(file)) {
				try {
					JsonStore.write(file, json);
				} catch (IOException e) {
					ProgressionMaster.LOGGER.error("Gave up saving {}", file, e);
				}
			}
		}));
		executor.shutdown();
		try {
			if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
				ProgressionMaster.LOGGER.warn("Timed out while saving ProgressionMaster data");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
