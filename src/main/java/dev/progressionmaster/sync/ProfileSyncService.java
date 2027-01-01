package dev.progressionmaster.sync;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.profile.ProfileContext;
import dev.progressionmaster.profile.ProfileManager;
import dev.progressionmaster.price.HttpFetcher;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Imports a profile through ProgressionMaster's own backend, when the player asks for it and once for each new profile. Hypixel does not
 * allow polling profiles, so nothing here runs on a timer. The game thread starts a sync and receives the result; an
 * answer for a context that is no longer active is dropped.
 */
public final class ProfileSyncService implements AutoCloseable {
	public enum Phase {
		IDLE, FINDING_PROFILE, DOWNLOADING, READING, DONE, FAILED
	}

	@FunctionalInterface
	public interface Transport {
		String get(URI uri) throws IOException, InterruptedException;
	}

	/** Receives a finished import on the game thread. */
	@FunctionalInterface
	public interface Receiver {
		void accept(ProfilePayload payload, ProgressionDataMapper.Result result);
	}

	private static final long COOLDOWN = 60_000;

	private final ProgressionDataMapper mapper;
	private final Transport transport;
	private final Executor game;
	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "ProgressionMaster-Sync");
		t.setDaemon(true);
		return t;
	});
	private Phase phase = Phase.IDLE;
	private @Nullable SyncException error;
	private long nextAt;

	public ProfileSyncService(Dataset data, Transport transport, Executor game) {
		mapper = new ProgressionDataMapper(data);
		this.transport = transport;
		this.game = game;
	}

	public Phase phase() {
		return phase;
	}

	public boolean running() {
		return phase == Phase.FINDING_PROFILE || phase == Phase.DOWNLOADING || phase == Phase.READING;
	}

	public @Nullable SyncException error() {
		return error;
	}

	/** When the next sync may start, in epoch milliseconds. */
	public long nextAt() {
		return nextAt;
	}

	/** Checks a backend address: HTTPS, or plain HTTP on this computer for testing. Null when it is not usable. */
	public static @Nullable URI base(String url) {
		try {
			URI u = URI.create(url.strip().replaceAll("/+$", ""));
			String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
			boolean local = host.equals("localhost") || host.equals("127.0.0.1");
			return !host.isEmpty() && u.getUserInfo() == null && u.getQuery() == null && ("https".equals(u.getScheme()) || local && "http".equals(u.getScheme())) ? u : null;
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	/**
	 * Starts an import.
	 *
	 * @param name    fruit name to look for when the id is not known, or null for the profile selected on Hypixel
	 * @param context supplies the context that is active when the answer arrives
	 * @return null when it started, otherwise the reason why not
	 */
	public @Nullable SyncException start(String url, String account, @Nullable String name, Supplier<ProfileContext> context, Receiver receiver, long now) {
		URI base = base(url);
		if (base == null) {
			return new SyncException(SyncException.Code.DISABLED, url.isBlank() ? "Profile import is off: no backend address is set." : "The backend address must start with https://");
		}
		if (running()) {
			return new SyncException(SyncException.Code.RATE_LIMITED, "A synchronisation is already running.");
		}
		if (now < nextAt) {
			return new SyncException(SyncException.Code.RATE_LIMITED, "Synchronised a moment ago.", nextAt - now);
		}
		String id = ProfileManager.normalize(account);
		if (id == null) {
			return new SyncException(SyncException.Code.INVALID_REQUEST, "This Minecraft account has no valid id.");
		}
		ProfileContext started = context.get();
		phase = Phase.FINDING_PROFILE;
		error = null;
		nextAt = now + COOLDOWN;
		worker.execute(() -> {
			try {
				String profile = started.profileId();
				if (profile == null) {
					List<ProfilePayload.Listed> all = ProfilePayload.profiles(fetch(base, "/v1/profiles/" + id));
					profile = choose(all, name).id();
				}
				String wanted = profile;
				step(Phase.DOWNLOADING);
				ProfilePayload payload = ProfilePayload.parse(fetch(base, "/v1/sync/" + id + "/" + profile));
				if (!payload.account().equals(id) || !payload.profile().id().equals(wanted)) {
					throw new SyncException(SyncException.Code.MALFORMED, "The backend answered for a different profile.");
				}
				step(Phase.READING);
				ProgressionDataMapper.Result result = mapper.map(payload);
				game.execute(() -> {
					if (!started.equals(context.get())) {
						fail(new SyncException(SyncException.Code.CONTEXT_CHANGED, "You switched profiles, so the import was discarded."));
						return;
					}
					phase = Phase.DONE;
					receiver.accept(payload, result);
				});
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (SyncException e) {
				game.execute(() -> fail(e));
			} catch (HttpFetcher.RateLimited e) {
				game.execute(() -> fail(new SyncException(SyncException.Code.RATE_LIMITED, "Too many requests right now.", e.retryAfterMillis)));
			} catch (IOException e) {
				game.execute(() -> fail(new SyncException(SyncException.Code.UNREACHABLE, "The backend could not be reached. Your saved progress is unchanged.")));
			} catch (RuntimeException e) {
				dev.progressionmaster.ProgressionMaster.LOGGER.error("Could not read an imported profile", e);
				game.execute(() -> fail(new SyncException(SyncException.Code.MALFORMED, "The answer could not be read. Your saved progress is unchanged.")));
			}
		});
		return null;
	}

	private void step(Phase p) {
		game.execute(() -> phase = p);
	}

	private void fail(SyncException e) {
		phase = Phase.FAILED;
		error = e;
		if (e.retryAfterMillis() > 0) {
			nextAt = Math.max(nextAt, System.currentTimeMillis() + e.retryAfterMillis());
		}
	}

	private String fetch(URI base, String path) throws IOException, InterruptedException {
		return transport.get(URI.create(base + path));
	}

	static ProfilePayload.Listed choose(List<ProfilePayload.Listed> all, @Nullable String name) throws SyncException {
		if (all.isEmpty()) {
			throw new SyncException(SyncException.Code.NO_PROFILES, "Hypixel lists no SkyBlock profiles for this account.");
		}
		if (name != null) {
			List<ProfilePayload.Listed> same = all.stream().filter(p -> p.name().equalsIgnoreCase(name)).toList();
			if (same.size() == 1) {
				return same.getFirst();
			}
			throw new SyncException(SyncException.Code.NOT_FOUND, "Hypixel lists no profile called " + name + ". It lists " + String.join(", ", all.stream().map(ProfilePayload.Listed::name).toList()) + ".");
		}
		return all.stream().filter(ProfilePayload.Listed::selected).findFirst().orElse(all.getFirst());
	}

	@Override
	public void close() {
		worker.shutdownNow();
	}
}
