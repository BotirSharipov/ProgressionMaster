package dev.progressionmaster.profile;

import com.google.gson.JsonObject;
import dev.progressionmaster.storage.JsonStore;
import dev.progressionmaster.storage.SaveQueue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * One file per Minecraft account and SkyBlock profile.
 *
 * <p>The game announces a profile by its fruit name and shortly after by its permanent id. Names can be used again after
 * a profile is deleted, so the id decides once it is known. Data recorded under a name before any id was seen is adopted
 * by the first id announced for that name, and handed back if the profile turns out to be a different one. Two profiles
 * are never merged.
 */
public final class ProfileManager {
	/** An adopted profile whose real SkyBlock XP is this far below the stored value is a different profile. */
	private static final double ADOPTION_LIMIT = 0.5;

	/** Schema 1 stored ownership as one flat list, schema 2 keeps the place it was seen in, schema 3 adds the profile id. */
	static final List<UnaryOperator<JsonObject>> MIGRATIONS = List.of(o -> {
		if (o.has("owned") && o.get("owned").isJsonArray()) {
			JsonObject storage = new JsonObject();
			storage.add("Earlier version", o.remove("owned"));
			o.add("storage", storage);
		}
		return o;
	}, o -> o);

	private final Path root;
	private final SaveQueue queue;
	private final JsonStore<ProfileData> store = new JsonStore<>(ProfileData.class, ProfileData.SCHEMA, MIGRATIONS);
	private final Map<String, ProfileData> loaded = new LinkedHashMap<>();
	private String account = "unknown";
	private @Nullable String detected;
	/** Several stored profiles share the announced name; nothing is recorded until the id arrives. */
	private boolean ambiguous;
	private ProfileData active = new ProfileData();
	private long generation;

	public ProfileManager(Path root, SaveQueue queue) {
		this.root = root;
		this.queue = queue;
	}

	public void setAccount(String id) {
		String safe = id.replaceAll("[^A-Za-z0-9-]", "");
		if (safe.equals(account)) {
			return;
		}
		// Belongs to the old account's folder, so it has to be written before the switch.
		save();
		account = safe;
		loaded.clear();
		detected = null;
		ambiguous = false;
		active = new ProfileData();
		generation++;
		if (Files.isDirectory(folder())) {
			try (Stream<Path> files = Files.list(folder())) {
				for (Path f : files.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList()) {
					ProfileData d = store.load(f);
					if (d != null) {
						d.repaired();
						String key = f.getFileName().toString().replaceFirst("\\.json$", "");
						d.key = key;
						d.name = d.name.isBlank() ? key : d.name;
						loaded.put(key, d);
					}
				}
			} catch (IOException e) {
				dev.progressionmaster.ProgressionMaster.LOGGER.error("Could not list profiles", e);
			}
		}
		loaded.values().stream().max(java.util.Comparator.comparingLong(d -> d.skyblockXpAt)).ifPresent(d -> active = d);
	}

	public String account() {
		return account;
	}

	private Path folder() {
		return root.resolve("profiles").resolve(account);
	}

	public ProfileContext context() {
		return new ProfileContext(account, active.key, active.profileId, generation);
	}

	private void activate(ProfileData next) {
		if (next == active) {
			return;
		}
		save();
		active = next;
		generation++;
	}

	private List<ProfileData> named(String name) {
		String key = key(name);
		return loaded.values().stream().filter(d -> key(d.name).equals(key)).toList();
	}

	/** Whether the confirmed profile already has this name. */
	public boolean names(String name) {
		return detected != null && detected.equals(active.key) && key(active.name).equals(key(name));
	}

	/** Called when the server announces a profile by name. */
	public void detected(String name) {
		String key = key(name);
		if (key.isEmpty() || names(name)) {
			return;
		}
		List<ProfileData> known = named(name);
		ambiguous = known.size() > 1;
		ProfileData next = known.isEmpty() ? create(key, name) : known.stream().max(java.util.Comparator.comparingLong(d -> d.skyblockXpAt)).orElseThrow();
		loaded.putIfAbsent(next.key, next);
		activate(next);
		detected = next.key;
	}

	/** Called when the server announces the permanent id of the profile it just named. */
	public void identified(String id) {
		String clean = normalize(id);
		if (clean == null || detected == null || !detected.equals(active.key)) {
			return;
		}
		ProfileData owner = byId(clean);
		if (owner != null) {
			activate(owner);
			detected = owner.key;
		} else if (active.profileId == null && !ambiguous) {
			active.profileId = clean;
			active.adopted = active.skyblockXp > 0;
			save();
		} else {
			fresh(active.name, clean);
		}
		ambiguous = false;
	}

	/** Same name, different profile: start a separate file. */
	private void fresh(String name, String id) {
		ProfileData d = create(key(name) + "-" + id.substring(0, 8), name);
		d.profileId = id;
		loaded.put(d.key, d);
		activate(d);
		detected = d.key;
	}

	/**
	 * Undoes an adoption when the announced total is far below what was stored, which happens when a deleted profile's name
	 * is in use again.
	 */
	public void checkAdoption(int skyblockXp) {
		if (!active.adopted || !tracking()) {
			return;
		}
		String id = active.profileId;
		active.adopted = false;
		if (id != null && active.skyblockXp > 500 && skyblockXp < active.skyblockXp * ADOPTION_LIMIT) {
			active.profileId = null;
			fresh(active.name, id);
		}
	}

	public @Nullable ProfileData byId(String id) {
		String clean = normalize(id);
		return clean == null ? null : loaded.values().stream().filter(d -> clean.equals(d.profileId)).findFirst().orElse(null);
	}

	/** Dashed lower-case form of a UUID, or null when the text is not one. */
	public static @Nullable String normalize(@Nullable String id) {
		String s = id == null ? "" : id.replace("-", "").toLowerCase(Locale.ROOT);
		if (!s.matches("[0-9a-f]{32}")) {
			return null;
		}
		return s.substring(0, 8) + "-" + s.substring(8, 12) + "-" + s.substring(12, 16) + "-" + s.substring(16, 20) + "-" + s.substring(20);
	}

	/** The profile the server confirmed, or null while it is unknown. */
	public @Nullable String detected() {
		return detected;
	}

	public void forgetDetected() {
		detected = null;
		ambiguous = false;
	}

	/** Whether observations may be stored right now. */
	public boolean tracking() {
		return detected != null && !ambiguous && detected.equals(active.key);
	}

	public boolean ambiguous() {
		return ambiguous;
	}

	/** Shows another profile without affecting tracking, which follows the server again after the next message. */
	public void view(String key) {
		ProfileData d = loaded.get(key);
		if (d != null) {
			activate(d);
		}
	}

	/** Lets the player name a profile when the server has not. */
	public ProfileData createManually(String name) {
		String key = key(name);
		if (key.isEmpty()) {
			return active;
		}
		List<ProfileData> known = named(name);
		ProfileData next = known.isEmpty() ? create(key, name) : known.getFirst();
		loaded.putIfAbsent(next.key, next);
		activate(next);
		save();
		return active;
	}

	/** Finds or creates the profile an import belongs to and makes it active. */
	public ProfileData forImport(String id, String name) {
		return forImport(id, name, -1);
	}

	/** @param xp total SkyBlock XP of the import, or -1; tells a re-used name from the same profile */
	public ProfileData forImport(String id, String name, int xp) {
		String clean = normalize(id);
		if (clean == null) {
			throw new IllegalArgumentException("Not a profile id");
		}
		ProfileData known = byId(clean);
		if (known == null) {
			List<ProfileData> unbound = named(name).stream().filter(d -> d.profileId == null).toList();
			// Exactly one local profile of that name without an id: this is the ordinary upgrade path.
			boolean same = xp < 0 || unbound.isEmpty() || unbound.getFirst().skyblockXp <= 500 || xp >= unbound.getFirst().skyblockXp * ADOPTION_LIMIT;
			if (same && unbound.size() == 1 && named(name).size() == 1) {
				known = unbound.getFirst();
				known.profileId = clean;
				known.adopted = xp < 0 && known.skyblockXp > 0;
			} else {
				known = create(loaded.containsKey(key(name)) ? key(name) + "-" + clean.substring(0, 8) : key(name), name);
				known.profileId = clean;
				loaded.put(known.key, known);
			}
		}
		activate(known);
		save();
		return known;
	}

	public ProfileData active() {
		return active;
	}

	public boolean hasProfile() {
		return !active.key.isEmpty();
	}

	public List<ProfileData> all() {
		return new ArrayList<>(loaded.values());
	}

	private static ProfileData create(String key, String name) {
		ProfileData d = new ProfileData();
		d.key = key;
		d.name = name.isEmpty() ? key : Character.toUpperCase(name.charAt(0)) + name.substring(1);
		return d;
	}

	private static String key(String name) {
		return name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
	}

	public void save() {
		if (hasProfile()) {
			queue.save(folder().resolve(active.key + ".json"), store.serialize(active));
		}
	}

	public String serialize(ProfileData d) {
		return store.serialize(d);
	}
}
