package dev.progressionmaster.price;

import dev.progressionmaster.ProgressionMaster;
import dev.progressionmaster.storage.JsonStore;
import dev.progressionmaster.storage.SaveQueue;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;

/**
 * Refreshes market prices in the background and publishes immutable snapshots. Never touches the network unless
 * {@link #refreshIfNeeded} or {@link #refreshNow} is called, and backs off after failures.
 */
public final class PriceService implements AutoCloseable {
	public enum AuctionSource {
		/** One small request to a community mirror of the lowest BINs. */
		COMMUNITY,
		/** Every page of Hypixel's public auction listing; large, but first-party. */
		OFFICIAL,
		OFF
	}

	public enum Status { IDLE, LOADING, FAILED }

	public interface Fetcher {
		String get(URI uri) throws IOException, InterruptedException;
	}

	static final class Cache {
		int schemaVersion = 1;
		Map<String, Double> bazaar = new HashMap<>();
		long bazaarAt;
		Map<String, Double> lowestBin = new HashMap<>();
		long lowestBinAt;
	}

	static final URI BAZAAR = URI.create("https://api.hypixel.net/v2/skyblock/bazaar");
	static final URI COMMUNITY_BIN = URI.create("https://lb.tricked.pro/lowestbins");
	static final String AUCTIONS = "https://api.hypixel.net/v2/skyblock/auctions?page=";
	private static final long MANUAL_COOLDOWN = 60_000;
	private static final long MAX_BACKOFF = 60 * 60_000;
	private static final int MAX_AUCTION_PAGES = 200;

	private final Path file;
	private final SaveQueue queue;
	private final Fetcher fetcher;
	private final Set<String> wanted = new HashSet<>();
	private final JsonStore<Cache> store = new JsonStore<>(Cache.class, 1, List.of());
	private final AtomicBoolean running = new AtomicBoolean();
	private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "ProgressionMaster-Prices");
		t.setDaemon(true);
		t.setPriority(Thread.MIN_PRIORITY);
		return t;
	});

	private volatile PriceBook book = PriceBook.EMPTY;
	private volatile Status status = Status.IDLE;
	private volatile @Nullable String error;
	private volatile long nextAttempt;
	private volatile long lastAttempt;
	private volatile int failures;

	public PriceService(Set<String> wanted, Path file, SaveQueue queue, Fetcher fetcher) {
		this.file = file;
		this.queue = queue;
		this.fetcher = fetcher;
		this.wanted.addAll(wanted);
	}

	public void loadCache() {
		Cache c = store.load(file);
		if (c != null && c.bazaar != null && c.lowestBin != null) {
			c.bazaar.values().removeIf(v -> v == null || !Double.isFinite(v) || v <= 0);
			c.lowestBin.values().removeIf(v -> v == null || !Double.isFinite(v) || v <= 0);
			book = new PriceBook(c.bazaar, c.bazaarAt, c.lowestBin, c.lowestBinAt);
		}
	}

	public PriceBook book() {
		return book;
	}

	public Status status() {
		return status;
	}

	public @Nullable String error() {
		return error;
	}

	public static boolean isStale(long updatedAt, long now, long maxAge) {
		return updatedAt != 0 && now - updatedAt > 2 * maxAge;
	}

	/** Refreshes sources older than {@code maxAge}. Cheap enough to call every tick. */
	public void refreshIfNeeded(long now, long maxAge, AuctionSource auctions) {
		PriceBook b = book;
		boolean due = now - b.bazaarAt() > maxAge || auctions != AuctionSource.OFF && now - b.lowestBinAt() > maxAge;
		if (due && now >= nextAttempt) {
			start(now, maxAge, auctions);
		}
	}

	/** @return false when the last attempt was too recent, or the server asked us to wait */
	public boolean refreshNow(long now, AuctionSource auctions) {
		if (now - lastAttempt < MANUAL_COOLDOWN || now < nextAttempt && failures > 0) {
			return false;
		}
		return start(now, 0, auctions);
	}

	private boolean start(long now, long maxAge, AuctionSource auctions) {
		if (!running.compareAndSet(false, true)) {
			return false;
		}
		lastAttempt = now;
		status = Status.LOADING;
		executor.execute(() -> {
			try {
				refresh(now, maxAge, auctions);
			} finally {
				running.set(false);
			}
		});
		return true;
	}

	void refresh(long now, long maxAge, AuctionSource auctions) {
		String problem = null;
		long wait = 0;
		// Sources are independent: a failing one must not discard the other's fresh data.
		for (boolean bin : new boolean[] {false, true}) {
			long age = now - (bin ? book.lowestBinAt() : book.bazaarAt());
			if (age <= maxAge || bin && auctions == AuctionSource.OFF) {
				continue;
			}
			try {
				if (bin) {
					Map<String, Double> prices = auctions == AuctionSource.OFFICIAL ? official()
							: MarketParsers.lowestBinMap(fetcher.get(COMMUNITY_BIN), wanted);
					book = book.withLowestBin(prices, now);
				} else {
					book = book.withBazaar(MarketParsers.bazaar(fetcher.get(BAZAAR), wanted), now);
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				status = Status.IDLE;
				return;
			} catch (HttpFetcher.RateLimited e) {
				wait = Math.max(wait, e.retryAfterMillis);
				problem = (bin ? "Auction" : "Bazaar") + " prices: rate limited";
			} catch (IOException e) {
				problem = (bin ? "Auction" : "Bazaar") + " prices: " + e.getMessage();
				ProgressionMaster.LOGGER.warn("Price refresh failed: {}", e.toString());
			}
		}
		failures = problem == null ? 0 : failures + 1;
		long backoff = problem == null ? 0 : Math.min(MAX_BACKOFF, 60_000L << Math.min(6, failures - 1));
		nextAttempt = now + Math.max(backoff, wait);
		error = problem;
		status = problem == null ? Status.IDLE : Status.FAILED;
		Cache c = new Cache();
		c.bazaar = book.bazaar();
		c.bazaarAt = book.bazaarAt();
		c.lowestBin = book.lowestBin();
		c.lowestBinAt = book.lowestBinAt();
		queue.save(file, store.serialize(c));
	}

	private Map<String, Double> official() throws IOException, InterruptedException {
		Map<String, Double> prices = new HashMap<>();
		int pages = 1;
		for (int page = 0; page < Math.min(pages, MAX_AUCTION_PAGES); page++) {
			pages = MarketParsers.auctions(fetcher.get(URI.create(AUCTIONS + page)), wanted, prices).totalPages();
			Thread.sleep(150);
		}
		return prices;
	}

	@Override
	public void close() {
		executor.shutdownNow();
	}
}
