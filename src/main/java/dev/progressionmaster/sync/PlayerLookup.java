package dev.progressionmaster.sync;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.price.HttpFetcher;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.ProfileManager;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Looks up another player's progression when asked to: Mojang turns the name into an account id, the backend answers
 * with what that player's API settings share. Results live in memory only and never touch the player's own profiles.
 * All methods belong to the game thread.
 */
public final class PlayerLookup implements AutoCloseable {
	public enum Phase {
		IDLE, FINDING_PLAYER, FINDING_PROFILE, DOWNLOADING, READING, DONE, FAILED
	}

	/** @param player name in its real spelling */
	public record Found(String player, List<ProfilePayload.Listed> profiles, ProfilePayload.Listed profile, ProfileData data, SyncReport report) {
	}

	private record Known(String player, String account, List<ProfilePayload.Listed> profiles, long at) {
	}

	private record Kept(Found found, long at) {
	}

	/** Public name lookup of Mojang; needs no key. */
	static final String NAMES = "https://api.mojang.com/users/profiles/minecraft/";
	private static final long KEEP = 10 * 60_000;
	private static final int KEPT = 20;
	/** The backend allows ten requests a minute and a lookup needs up to two. */
	private static final int PER_MINUTE = 5;

	private final Dataset data;
	private final ProgressionDataMapper mapper;
	private final ProfileSyncService.Transport transport;
	private final Executor game;
	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "ProgressionMaster-Lookup");
		t.setDaemon(true);
		return t;
	});
	private final Map<String, Known> players = bounded();
	private final Map<String, Kept> results = bounded();
	private final Deque<Long> started = new ArrayDeque<>();
	private Phase phase = Phase.IDLE;
	private @Nullable SyncException error;
	private long blockedUntil;
	/** Number of the newest lookup; older ones stop at their next step. */
	private volatile int current;

	public PlayerLookup(Dataset data, ProfileSyncService.Transport transport, Executor game) {
		this.data = data;
		mapper = new ProgressionDataMapper(data);
		this.transport = transport;
		this.game = game;
	}

	private static <V> Map<String, V> bounded() {
		return new LinkedHashMap<>() {
			private static final long serialVersionUID = 1L;

			@Override
			protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
				return size() > KEPT;
			}
		};
	}

	public static boolean validName(String name) {
		return name.matches("[A-Za-z0-9_]{1,16}");
	}

	public Phase phase() {
		return phase;
	}

	public boolean running() {
		return switch (phase) {
			case FINDING_PLAYER, FINDING_PROFILE, DOWNLOADING, READING -> true;
			default -> false;
		};
	}

	public @Nullable SyncException error() {
		return error;
	}

	/** Profiles of a player that was looked up a moment ago, for choosing between them. */
	public List<ProfilePayload.Listed> profiles(String player) {
		Known k = players.get(key(player));
		return k == null ? List.of() : k.profiles;
	}

	/** Gives up on the running lookup. */
	public void cancel() {
		current++;
		phase = Phase.IDLE;
		error = null;
	}

	/**
	 * Starts a lookup and replaces one that is still running. Problems are reported through {@link #error()}.
	 *
	 * @param account id when it is already known, otherwise Mojang is asked
	 * @param profile fruit name, or null for the profile the player has selected on Hypixel
	 */
	public void start(String url, String player, @Nullable String account, @Nullable String profile, Consumer<Found> receiver, long now) {
		cancel();
		int id = current;
		if (!validName(player)) {
			fail(new SyncException(SyncException.Code.INVALID_REQUEST, "That is not a Minecraft name."));
			return;
		}
		URI base = ProfileSyncService.base(url);
		if (base == null) {
			fail(new SyncException(SyncException.Code.DISABLED, "Looking up players needs an import address. Hypixel only answers services with an approved API key, so set one on the Sync page."));
			return;
		}
		String name = key(player);
		Kept kept = results.get(slot(name, profile));
		if (kept != null && now - kept.at < KEEP) {
			phase = Phase.DONE;
			receiver.accept(kept.found);
			return;
		}
		while (!started.isEmpty() && now - started.getFirst() >= 60_000) {
			started.removeFirst();
		}
		long wait = Math.max(blockedUntil - now, started.size() < PER_MINUTE ? 0 : started.getFirst() + 60_000 - now);
		if (wait > 0) {
			fail(new SyncException(SyncException.Code.RATE_LIMITED, "Too many lookups in a short time.", wait));
			return;
		}
		started.addLast(now);
		Known old = players.get(name);
		Known fresh = old != null && now - old.at < KEEP ? old : null;
		phase = fresh == null && account == null ? Phase.FINDING_PLAYER : Phase.FINDING_PROFILE;
		worker.execute(() -> {
			try {
				Known known = fresh;
				if (known == null) {
					String real = player;
					String uuid = ProfileManager.normalize(account);
					if (uuid == null) {
						JsonObject o = account(player);
						real = o.get("name").getAsString();
						uuid = ProfileManager.normalize(o.get("id").getAsString());
						if (uuid == null) {
							throw new SyncException(SyncException.Code.MALFORMED, "The name lookup sent an answer that could not be read.");
						}
					}
					if (!step(id, Phase.FINDING_PROFILE)) {
						return;
					}
					known = new Known(real, uuid, ProfilePayload.profiles(transport.get(URI.create(base + "/v1/profiles/" + uuid))), now);
					Known k = known;
					game.execute(() -> players.put(name, k));
				}
				ProfilePayload.Listed wanted = ProfileSyncService.choose(known.profiles, profile);
				if (!step(id, Phase.DOWNLOADING)) {
					return;
				}
				ProfilePayload payload = ProfilePayload.parse(transport.get(URI.create(base + "/v1/sync/" + known.account + "/" + wanted.id())));
				if (!payload.account().equals(known.account) || !payload.profile().id().equals(wanted.id())) {
					throw new SyncException(SyncException.Code.MALFORMED, "The backend answered for a different profile.");
				}
				if (!step(id, Phase.READING)) {
					return;
				}
				ProgressionDataMapper.Result r = mapper.map(payload);
				Found found = new Found(known.player, known.profiles, payload.profile(), ProfileImport.detached(data, payload, r, now), r.report());
				game.execute(() -> {
					Kept k = new Kept(found, now);
					results.put(slot(name, profile), k);
					results.put(slot(name, wanted.name()), k);
					if (id == current) {
						phase = Phase.DONE;
						receiver.accept(found);
					}
				});
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (SyncException e) {
				failed(id, e);
			} catch (HttpFetcher.RateLimited e) {
				failed(id, new SyncException(SyncException.Code.RATE_LIMITED, "Too many requests right now.", e.retryAfterMillis));
			} catch (IOException e) {
				failed(id, new SyncException(SyncException.Code.UNREACHABLE, "The lookup service could not be reached. Try again later."));
			} catch (RuntimeException e) {
				dev.progressionmaster.ProgressionMaster.LOGGER.error("Could not read a looked-up profile", e);
				failed(id, new SyncException(SyncException.Code.MALFORMED, "The answer could not be read."));
			}
		});
	}

	private JsonObject account(String player) throws IOException, InterruptedException {
		String json = transport.get(URI.create(NAMES + player));
		JsonObject o = null;
		try {
			o = json.isBlank() ? null : JsonParser.parseString(json).getAsJsonObject();
		} catch (JsonParseException | IllegalStateException e) {
			throw new SyncException(SyncException.Code.MALFORMED, "The name lookup sent an answer that could not be read.");
		}
		if (o != null && o.has("id") && o.has("name")) {
			return o;
		}
		if (o == null || o.has("errorMessage") && o.get("errorMessage").getAsString().startsWith("Couldn't find")) {
			throw new SyncException(SyncException.Code.NOT_FOUND, "There is no Minecraft player called " + player + ".");
		}
		throw new SyncException(SyncException.Code.UPSTREAM, "Mojang's name lookup did not answer. Try again later.");
	}

	private static String key(String s) {
		return s.toLowerCase(Locale.ROOT);
	}

	private static String slot(String player, @Nullable String profile) {
		return player + "/" + (profile == null ? "" : key(profile));
	}

	/** @return false when a newer lookup took over */
	private boolean step(int id, Phase p) {
		game.execute(() -> {
			if (id == current) {
				phase = p;
			}
		});
		return id == current;
	}

	private void failed(int id, SyncException e) {
		game.execute(() -> {
			if (e.retryAfterMillis() > 0) {
				blockedUntil = Math.max(blockedUntil, System.currentTimeMillis() + e.retryAfterMillis());
			}
			if (id == current) {
				fail(e);
			}
		});
	}

	private void fail(SyncException e) {
		phase = Phase.FAILED;
		error = e;
	}

	@Override
	public void close() {
		worker.shutdownNow();
	}
}
