package dev.progressionmaster.price;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.progressionmaster.ProgressionMaster;
import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jspecify.annotations.Nullable;

/** Active mayor and minister from Hypixel's public resource. No key is needed and nothing about the player is sent. */
public final class ElectionService implements AutoCloseable {
	/** @param perks names of every active perk, minister included */
	public record Mayor(String name, @Nullable String minister, Set<String> perks) {
	}

	static final URI ELECTION = URI.create("https://api.hypixel.net/v2/resources/skyblock/election");
	private static final long INTERVAL = 60 * 60_000;
	private static final long RETRY = 10 * 60_000;
	private final PriceService.Fetcher fetcher;
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "ProgressionMaster-Election");
		t.setDaemon(true);
		return t;
	});
	private volatile @Nullable Mayor mayor;
	private long nextAt;

	public ElectionService(PriceService.Fetcher fetcher) {
		this.fetcher = fetcher;
	}

	public @Nullable Mayor mayor() {
		return mayor;
	}

	/** Call from one thread only. */
	public void refreshIfNeeded(long now, Runnable changed) {
		if (now < nextAt) {
			return;
		}
		nextAt = now + (mayor == null ? RETRY : INTERVAL);
		executor.execute(() -> {
			try {
				Mayor m = parse(fetcher.get(ELECTION));
				if (!m.equals(mayor)) {
					mayor = m;
					changed.run();
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (IOException e) {
				ProgressionMaster.LOGGER.warn("Could not read the current mayor: {}", e.toString());
			}
		});
	}

	public static Mayor parse(String json) throws IOException {
		try {
			JsonObject root = JsonParser.parseString(json).getAsJsonObject();
			JsonObject m = root.getAsJsonObject("mayor");
			Set<String> perks = new LinkedHashSet<>();
			JsonArray list = m.getAsJsonArray("perks");
			if (list != null) {
				for (JsonElement e : list) {
					perks.add(e.getAsJsonObject().get("name").getAsString());
				}
			}
			String minister = null;
			if (m.get("minister") instanceof JsonObject x) {
				minister = x.get("name").getAsString();
				if (x.get("perk") instanceof JsonObject p) {
					perks.add(p.get("name").getAsString());
				}
			}
			return new Mayor(m.get("name").getAsString(), minister, Set.copyOf(perks));
		} catch (JsonParseException | IllegalStateException | NullPointerException | ClassCastException | UnsupportedOperationException e) {
			throw new IOException("Malformed election data", e);
		}
	}

	@Override
	public void close() {
		executor.shutdownNow();
	}
}
