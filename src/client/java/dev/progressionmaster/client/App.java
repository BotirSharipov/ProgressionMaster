package dev.progressionmaster.client;

import dev.progressionmaster.ProgressionMaster;
import dev.progressionmaster.calendar.EventClock;
import dev.progressionmaster.config.ModConfig;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.DatasetException;
import dev.progressionmaster.data.DatasetManager;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Recurring;
import dev.progressionmaster.engine.GoalPlanner;
import dev.progressionmaster.engine.ShardPlanner;
import dev.progressionmaster.price.ElectionService;
import dev.progressionmaster.price.HttpFetcher;
import dev.progressionmaster.price.PriceBook;
import dev.progressionmaster.price.PriceService;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Goal;
import dev.progressionmaster.profile.Milestone;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.OwnedItem;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.ProfileContext;
import dev.progressionmaster.profile.ProfileManager;
import dev.progressionmaster.profile.Snapshot;
import dev.progressionmaster.search.SearchIndex;
import dev.progressionmaster.storage.JsonStore;
import dev.progressionmaster.storage.SaveQueue;
import dev.progressionmaster.sync.PlayerLookup;
import dev.progressionmaster.sync.ProfileImport;
import dev.progressionmaster.sync.ProfilePayload;
import dev.progressionmaster.sync.ProfileSyncService;
import dev.progressionmaster.sync.ProgressionDataMapper;
import dev.progressionmaster.sync.SyncException;
import dev.progressionmaster.sync.SyncReport;
import dev.progressionmaster.track.MenuCapture;
import dev.progressionmaster.track.MenuParser;
import dev.progressionmaster.track.MenuSnapshot;
import dev.progressionmaster.track.Reading;
import dev.progressionmaster.track.Renames;
import dev.progressionmaster.track.TextParser;
import dev.progressionmaster.track.Tracker;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;

/**
 * Connects the core to the game. The client thread owns the profile and all mutable state here; a worker turns copies
 * of it into {@link View}s.
 */
public final class App implements AutoCloseable {
	private static final int SAVE_TICKS = 100;
	private static final int TAB_CONFIRMATIONS = 3;
	private static final long PRICE_AGE = 15 * 60_000;
	private static final long DAY = 24 * 3_600_000L;

	public final Dataset data;
	public final DatasetManager datasets;
	public final ProfileManager profiles;
	public final PriceService prices;
	public final ElectionService election;
	public final SearchIndex search;
	public final ProfileSyncService sync;
	public final PlayerLookup lookup;
	private final Path diagnostics;
	private final Tracker tracker;
	private final MenuParser menus;
	private final TextParser texts;
	private final SaveQueue saves = new SaveQueue();
	private final JsonStore<ModConfig> configStore = new JsonStore<>(ModConfig.class, ModConfig.SCHEMA, ModConfig.MIGRATIONS);
	private final Path configFile;
	private final ModConfig config;
	private final Executor client;
	private final BiConsumer<String, String> notifier;
	private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "ProgressionMaster-Engine");
		t.setDaemon(true);
		return t;
	});

	private @Nullable View view;
	private boolean dirty = true;
	private boolean computing;
	private boolean unsaved;
	private int ticks;
	private int revision;
	private @Nullable PriceBook usedPrices;
	private Set<String> activeEvents = Set.of();
	private @Nullable ShardPlanner shardPlanner;
	private @Nullable PriceBook shardPrices;
	private boolean shardsComputing;
	private String tabName = "";
	private int tabSeen;
	private String lastMenu = "";
	private long lastSync;
	private String lastRecognised = "none";
	private long captureUntil;
	/** Profiles whose automatic import was started since the game started; a failed one waits for the next start. */
	private final Set<String> autoImported = new HashSet<>();
	private @Nullable String checking;
	private @Nullable Checked checked;

	/** Another player's progression, evaluated like the own one but read-only. */
	public record Checked(PlayerLookup.Found found, View view) {
	}

	public App(Path configDir, Executor client, BiConsumer<String, String> notifier) throws DatasetException {
		this.client = client;
		this.notifier = notifier;
		Path dir = configDir.resolve(ProgressionMaster.MOD_ID);
		configFile = dir.resolve("config.json");
		ModConfig c = configStore.load(configFile);
		config = (c == null ? new ModConfig() : c).repaired();
		datasets = new DatasetManager(dir.resolve("dataset"));
		data = datasets.load();
		profiles = new ProfileManager(dir, saves);
		tracker = new Tracker(data);
		menus = new MenuParser(data);
		texts = new TextParser(data);
		search = new SearchIndex(data);
		HttpFetcher http = new HttpFetcher();
		sync = new ProfileSyncService(data, http::exchange, client);
		lookup = new PlayerLookup(data, http::exchange, client);
		diagnostics = dir.resolve("diagnostics");
		Set<String> wanted = new HashSet<>(data.items().keySet());
		for (String e : List.of("WITHER", "SPIDER", "UNDEAD", "DRAGON", "GOLD", "DIAMOND", "ICE", "CRIMSON", "FOREST", "FOSSIL", "SAFARI")) {
			wanted.add("ESSENCE_" + e);
		}
		data.upgrades().maxEnchant().forEach((e, n) -> wanted.add("ENCHANTMENT_" + e.toUpperCase(java.util.Locale.ROOT) + "_" + n));
		data.upgrades().reforges().stream().filter(r -> r.stone() != null).forEach(r -> wanted.add(r.stone()));
		wanted.addAll(List.of("HOT_POTATO_BOOK", "FUMING_POTATO_BOOK", "RECOMBOBULATOR_3000", "FIRST_MASTER_STAR", "SECOND_MASTER_STAR", "THIRD_MASTER_STAR", "FOURTH_MASTER_STAR", "FIFTH_MASTER_STAR"));
		prices = new PriceService(wanted, dir.resolve("prices.json"), saves, http::get);
		prices.loadCache();
		election = new ElectionService(http::get);
	}

	public ModConfig config() {
		return config;
	}

	public void saveConfig() {
		saves.save(configFile, configStore.serialize(config));
	}

	public ProfileData profile() {
		return profiles.active();
	}

	/** Latest finished result, or null during the first moments after start. */
	public @Nullable View view() {
		return view;
	}

	public int sessionXp() {
		return tracker.sessionXp();
	}

	/** Title of the last SkyBlock menu that contained readable progress. */
	public String lastMenu() {
		return lastMenu;
	}

	public long lastSync() {
		return lastSync;
	}

	public void setAccount(UUID id) {
		profiles.setAccount(id.toString());
		profiles.all().forEach(p -> Renames.apply(p, data));
		contextChanged();
	}

	// ---- game input, always on the client thread

	/** Runs every client tick. {@code online} is true on SkyBlock or while the interface is open. */
	public void tick(boolean online) {
		ticks++;
		if (online && ticks % 20 == 0) {
			long now = System.currentTimeMillis();
			if (config.prices) {
				prices.refreshIfNeeded(now, PRICE_AGE, config.auctions);
			}
			if (config.election) {
				election.refreshIfNeeded(now, () -> client.execute(this::invalidate));
			}
			Set<String> active = new HashSet<>();
			events().values().stream().filter(EventClock.Window::active).forEach(w -> active.add(w.event().id()));
			if (!active.equals(activeEvents)) {
				activeEvents = active;
				dirty = true;
			}
			if (usedPrices != prices.book()) {
				dirty = true;
			}
			importOnce(now);
		}
		if (dirty && !computing && ticks % 4 == 0) {
			compute();
		}
		if (unsaved && ticks % SAVE_TICKS == 0) {
			unsaved = false;
			profiles.save();
		}
	}

	public Map<String, EventClock.Window> events() {
		ElectionService.Mayor m = election.mayor();
		return EventClock.at(data.events(), data.epoch(), System.currentTimeMillis(), m == null ? null : m.perks());
	}

	private void compute() {
		dirty = false;
		computing = true;
		int id = ++revision;
		ProfileContext context = profiles.context();
		ProfileData copy = profile().copy();
		PriceBook book = config.prices ? prices.book() : PriceBook.EMPTY;
		usedPrices = prices.book();
		var events = events();
		var weights = config.weights();
		var focus = config.focus;
		worker.execute(() -> {
			View v = null;
			try {
				v = new View(id, data, copy, events, book, weights, focus);
			} catch (RuntimeException e) {
				ProgressionMaster.LOGGER.error("Could not evaluate the profile", e);
			}
			View done = v;
			client.execute(() -> {
				computing = false;
				// The player may have switched profiles while this was being worked out.
				if (!context.equals(profiles.context())) {
					dirty = true;
				} else if (done != null) {
					publish(done);
				}
			});
		});
	}

	private void publish(View v) {
		view = v;
		long now = System.currentTimeMillis();
		for (GoalPlanner.Plan p : v.plans) {
			// The view holds a copy; the stored goal is the one to update.
			Goal stored = profile().goals.stream().filter(g -> g.id.equals(p.goal().id) && g.completed == 0).findFirst().orElse(null);
			if (p.complete() && stored != null) {
				stored.completed = now;
				p.goal().completed = now;
				unsaved = true;
				// A goal that was already met when it was added is not news.
				if (now - p.goal().created > 10_000) {
					notice("Goal reached", p.goal().name);
				}
			}
		}
		if (v.progress.overall().tiersDone() > 0) {
			Map<String, Integer> done = new HashMap<>();
			for (Category c : Category.values()) {
				done.put(c.id(), v.progress.totals(c).tiersDone());
			}
			profile().addSnapshot(new Snapshot(now / DAY, v.progress.xp(), done));
		}
	}

	/** Recompute soon. */
	public void invalidate() {
		dirty = true;
	}

	private void edited() {
		dirty = true;
		unsaved = true;
	}

	private void apply(Reading r, Origin origin) {
		if (r.isEmpty()) {
			return;
		}
		long before = profiles.context().generation();
		if (r.profile != null) {
			profiles.detected(r.profile);
		}
		if (r.profileId != null) {
			profiles.identified(r.profileId);
		}
		if (r.skyblockXp >= 0) {
			profiles.checkAdoption(r.skyblockXp);
		}
		if (profiles.context().generation() != before) {
			contextChanged();
		}
		if (r.profile != null) {
			if (r.mode != null && profile().detectMode(r.mode)) {
				edited();
			}
		}
		if (!profiles.tracking()) {
			return;
		}
		Tracker.Change c = tracker.apply(profile(), r, origin, System.currentTimeMillis());
		if (c.changed()) {
			edited();
		}
		for (Milestone m : c.milestones()) {
			profile().addMilestone(m);
		}
		if (!c.milestones().isEmpty() && config.notifications) {
			Milestone m = c.milestones().getFirst();
			int more = c.milestones().size() - 1;
			notice(m.text(), (m.xp() > 0 ? "+" + m.xp() + " SkyBlock XP" : "Milestone reached") + (more > 0 ? ", and " + more + " more" : ""));
		}
	}

	private void notice(String title, String text) {
		if (config.notifications) {
			notifier.accept(title, text);
		}
	}

	public void onMenu(MenuSnapshot m) {
		onMenu(m, Set.of());
	}

	/** @param names players whose names must not end up in a saved menu */
	public void onMenu(MenuSnapshot m, Set<String> names) {
		Reading r = menus.parse(m);
		if (captureArmed()) {
			capture(m, r, names);
		}
		lastRecognised = dev.progressionmaster.util.Text.clean(m.title()) + ": " + (r.isEmpty() ? "nothing recognised" : r.size() + " values");
		if (!r.isEmpty() && profiles.tracking()) {
			lastMenu = dev.progressionmaster.util.Text.clean(m.title());
			lastSync = System.currentTimeMillis();
		}
		apply(r, Origin.MENU);
	}

	/** @return whether the message switched to another profile */
	public boolean onChat(String text) {
		long before = profiles.context().generation();
		apply(texts.chat(text), Origin.CHAT);
		return profiles.context().generation() != before;
	}

	/** Everything that belonged to the previous profile stops counting. */
	private void contextChanged() {
		view = null;
		dirty = true;
		unsaved = false;
		tracker.resetSession();
		menus.reset();
		lastMenu = "";
		lastSync = 0;
	}

	public void onActionBar(String text) {
		apply(texts.actionBar(text), Origin.DISPLAY);
	}

	public void onTab(List<String> lines) {
		if (TextParser.mirrored(lines)) {
			return;
		}
		Reading r = new Reading();
		lines.forEach(l -> texts.tab(l, r));
		if (r.profile != null && !profiles.names(r.profile)) {
			// The tab list lags behind a switch, so another name has to be shown repeatedly before it counts.
			tabSeen = r.profile.equals(tabName) ? tabSeen + 1 : 1;
			tabName = r.profile;
			if (tabSeen < TAB_CONFIRMATIONS) {
				return;
			}
		}
		tabSeen = 0;
		apply(r, Origin.DISPLAY);
	}

	public void onItems(String place, List<OwnedItem> items) {
		if (config.trackItems && profiles.tracking() && tracker.seen(profile(), place, items, System.currentTimeMillis())) {
			edited();
		}
	}

	public boolean tracksItem(String id) {
		return menus.tracksItem(id);
	}

	public void leftServer() {
		if (unsaved) {
			unsaved = false;
			profiles.save();
		}
		profiles.forgetDetected();
		menus.reset();
	}

	// ---- profile import and diagnostics

	/** Imports a profile once by itself: when the server has confirmed it and it was never imported before. */
	private void importOnce(long now) {
		ProfileData p = profile();
		// Without the id the import would be dropped as soon as the server sends it.
		if (!config.autoImport || config.syncUrl.isBlank() || !profiles.tracking() || p.profileId == null || p.sync != null || sync.running() || now < sync.nextAt()
				|| !autoImported.add(p.key)) {
			return;
		}
		SyncException e = syncNow();
		if (e != null) {
			ProgressionMaster.LOGGER.warn("Automatic import did not start: {}", e.getMessage());
		}
	}

	/** Starts an import because the player asked for one, or the first one of a profile. @return null when it started, otherwise why not */
	public @Nullable SyncException syncNow() {
		ProfileData p = profile();
		return sync.start(config.syncUrl, profiles.account(), profiles.hasProfile() ? p.name : null, profiles::context, this::imported, System.currentTimeMillis());
	}

	// ---- other players

	/** Name of the player being looked at, or null while the own progression is shown. */
	public @Nullable String checking() {
		return checking;
	}

	/** Finished lookup, or null while it is running or failed. */
	public @Nullable Checked checked() {
		return checked;
	}

	/**
	 * Looks up a player because the player asked for it.
	 *
	 * @param self    own name, whose account id is known without asking Mojang
	 * @param profile fruit name, or null for the profile selected on Hypixel
	 */
	public void check(String player, @Nullable String profile, String self) {
		checking = player;
		checked = null;
		lookup.start(config.syncUrl, player, player.equalsIgnoreCase(self) ? profiles.account() : null, profile, this::evaluateOther, System.currentTimeMillis());
	}

	private void evaluateOther(PlayerLookup.Found f) {
		checking = f.player();
		int id = ++revision;
		var events = events();
		PriceBook book = config.prices ? prices.book() : PriceBook.EMPTY;
		var weights = config.weights();
		var focus = config.focus;
		ProfileData copy = f.data().copy();
		worker.execute(() -> {
			View v;
			try {
				v = new View(id, data, copy, events, book, weights, focus);
			} catch (RuntimeException e) {
				ProgressionMaster.LOGGER.error("Could not evaluate a looked-up profile", e);
				client.execute(() -> {
					stopChecking();
					notifier.accept("Lookup failed", "The profile could not be evaluated");
				});
				return;
			}
			client.execute(() -> {
				// Another lookup may have started, and its view gets a higher number.
				if (f.player().equals(checking) && lookup.phase() == PlayerLookup.Phase.DONE && (checked == null || checked.view.revision < id)) {
					checked = new Checked(f, v);
				}
			});
		});
	}

	/** Back to the own progression. */
	public void stopChecking() {
		checking = null;
		checked = null;
		lookup.cancel();
	}

	/** Shows the own progression on the profile being played. Without a confirmed one, the last profile stays. */
	public void checkOwn() {
		stopChecking();
		String playing = profiles.detected();
		if (playing != null && !playing.equals(profile().key)) {
			viewProfile(playing);
		}
	}

	private void imported(ProfilePayload payload, ProgressionDataMapper.Result result) {
		long before = profiles.context().generation();
		SyncReport r = ProfileImport.apply(profiles, tracker, payload, result, System.currentTimeMillis());
		if (profiles.context().generation() != before) {
			contextChanged();
		}
		edited();
		notice("Profile synchronised", payload.profile().name() + ": " + r.objectives + " objectives read, " + r.updated + " updated");
	}

	public void resolve(SyncReport.Conflict c, boolean useImport) {
		SyncReport r = profile().sync;
		if (r != null && r.conflicts.remove(c)) {
			if (useImport) {
				tracker.accept(profile(), c);
			}
			edited();
		}
	}

	/** The next menu within a minute is saved for a bug report. False when diagnostics are turned off. */
	public boolean armCapture() {
		captureUntil = config.debug ? System.currentTimeMillis() + 60_000 : 0;
		return config.debug;
	}

	public boolean captureArmed() {
		return System.currentTimeMillis() < captureUntil;
	}

	public Path diagnosticsFolder() {
		return diagnostics;
	}

	private void capture(MenuSnapshot m, Reading r, Set<String> names) {
		captureUntil = 0;
		ProfileData p = profile();
		MenuCapture c = MenuCapture.of(m, r, names, p.mode.id(), p.skyblockXp, data.manifest().version(), data.manifest().game());
		Path file = diagnostics.resolve("menu-" + System.currentTimeMillis() + ".json");
		saves.save(file, c.json());
		notifier.accept("Menu saved for a bug report", file.getFileName() + " in config/progressionmaster/diagnostics");
	}

	// ---- edits from the interface

	public void setManually(Objective o, double value) {
		if (profiles.hasProfile()) {
			tracker.setManually(profile(), o, value, System.currentTimeMillis());
			edited();
		}
	}

	public void forget(Objective o) {
		profile().values.remove(o.id());
		edited();
	}

	public void setSkyBlockXp(int xp) {
		profile().skyblockXp = xp;
		profile().skyblockXpAt = System.currentTimeMillis();
		edited();
	}

	public void setMode(GameMode m) {
		profile().mode = m;
		profile().modeConfirmed = true;
		edited();
	}

	public void setBudget(double coins) {
		profile().budget = coins;
		edited();
	}

	public void setBudgetShare(double share) {
		profile().budgetShare = share;
		edited();
	}

	public void setMoneyRate(String method, double perHour) {
		if (perHour <= 0) {
			profile().moneyRates.remove(method);
		} else {
			profile().moneyRates.put(method, perHour);
		}
		edited();
	}

	public void createProfile(String name) {
		profiles.createManually(name);
		contextChanged();
	}

	public void viewProfile(String key) {
		profiles.view(key);
		contextChanged();
	}

	public Goal addGoal(Goal g) {
		g.id = UUID.randomUUID().toString();
		g.created = System.currentTimeMillis();
		profile().goals.add(g);
		edited();
		return g;
	}

	public void addGoal(Objective o, double target) {
		if (profile().goals.stream().anyMatch(g -> g.completed == 0 && o.id().equals(g.objective) && g.target == target)) {
			return;
		}
		Goal g = new Goal();
		g.objective = o.id();
		g.target = target;
		int n = o.tiersAt(target);
		g.name = o.single() || n == 0 ? o.name() : o.name() + ": " + o.tierName(n - 1);
		addGoal(g);
	}

	public void removeGoal(Goal g) {
		profile().goals.removeIf(x -> x.id.equals(g.id));
		edited();
	}

	public void togglePin(String id) {
		toggle(profile().pinned, id);
	}

	public void toggleBookmark(String id) {
		toggle(profile().bookmarks, id);
	}

	private void toggle(Set<String> set, String id) {
		if (!set.remove(id)) {
			set.add(id);
		}
		edited();
	}

	public void markRecurring(Recurring r, boolean done) {
		List<Long> l = profile().recurring.computeIfAbsent(r.id(), k -> new ArrayList<>());
		if (done) {
			l.add(System.currentTimeMillis());
			while (l.size() > Math.max(20, r.count())) {
				l.removeFirst();
			}
		} else if (!l.isEmpty()) {
			l.removeLast();
		}
		unsaved = true;
	}

	/** Shard costs for the current prices; null while they are being worked out. */
	public @Nullable ShardPlanner shardPlanner() {
		PriceBook book = prices.book();
		if (shardPrices != book && !shardsComputing) {
			shardsComputing = true;
			boolean market = profile().mode.market();
			worker.execute(() -> {
				ShardPlanner p = new ShardPlanner(data, book, market);
				client.execute(() -> {
					shardPlanner = p;
					shardPrices = book;
					shardsComputing = false;
				});
			});
		}
		return shardPlanner;
	}

	/** Diagnostics without names, ids or coordinates. */
	public List<String> diagnostics(String version, boolean onSkyBlock) {
		View v = view;
		ProfileData p = profile();
		return List.of("ProgressionMaster " + version + ", dataset " + data.manifest().version() + " (" + datasets.origin() + "), game data " + data.manifest().game(),
				"Objectives " + data.objectives().size() + ", items " + data.items().size() + ", events " + data.events().size(),
				"On SkyBlock " + onSkyBlock + ", profile confirmed " + profiles.tracking() + ", mode " + p.mode.label(),
				"Known values " + p.values.size() + ", XP tasks from menus " + p.taskXp.size() + ", places with items " + p.storage.size(),
				"Last menu " + lastRecognised,
				"Import " + (config.syncUrl.isBlank() ? "off" : sync.phase().name().toLowerCase(java.util.Locale.ROOT)) + (p.sync == null ? ", never done" : ", " + p.sync.objectives + " objectives, " + p.sync.conflicts.size() + " conflicts, unknown fields "
						+ (p.sync.unmapped.isEmpty() ? "none" : String.join(" ", p.sync.unmapped))),
				"Results revision " + (v == null ? "none" : v.revision) + ", prices " + prices.status() + ", mayor " + (election.mayor() == null ? "unknown" : "known"),
				datasets.problem() == null ? "Dataset without problems" : "Dataset update was rejected, see the log");
	}

	@Override
	public void close() {
		if (profiles.hasProfile()) {
			profiles.save();
		}
		saveConfig();
		worker.shutdownNow();
		sync.close();
		lookup.close();
		prices.close();
		election.close();
		saves.close();
	}
}
