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
 * One file per Minecraft account and SkyBlock profile. The game identifies a profile by its fruit name, which is unique
 * per account. Automatic tracking only runs while that name is confirmed, so progress can never end up in the wrong
 * profile.
 */
public final class ProfileManager {
	/** Schema 1 stored ownership as one flat list; schema 2 keeps the place it was seen in. */
	static final List<UnaryOperator<JsonObject>> MIGRATIONS = List.of(o -> {
		if (o.has("owned") && o.get("owned").isJsonArray()) {
			JsonObject storage = new JsonObject();
			storage.add("Earlier version", o.remove("owned"));
			o.add("storage", storage);
		}
		return o;
	});

	private final Path root;
	private final SaveQueue queue;
	private final JsonStore<ProfileData> store = new JsonStore<>(ProfileData.class, ProfileData.SCHEMA, MIGRATIONS);
	private final Map<String, ProfileData> loaded = new LinkedHashMap<>();
	private String account = "unknown";
	private @Nullable String detected;
	private ProfileData active = new ProfileData();

	public ProfileManager(Path root, SaveQueue queue) {
		this.root = root;
		this.queue = queue;
	}

	public void setAccount(String id) {
		String safe = id.replaceAll("[^A-Za-z0-9-]", "");
		if (safe.equals(account)) {
			return;
		}
		account = safe;
		loaded.clear();
		detected = null;
		active = new ProfileData();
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

	private Path folder() {
		return root.resolve("profiles").resolve(account);
	}

	/** Called when the server names the active profile. Returns whether the active profile changed. */
	public boolean detected(String name) {
		String key = key(name);
		if (key.isEmpty()) {
			return false;
		}
		boolean changed = !key.equals(detected) || !key.equals(active.key);
		detected = key;
		active = loaded.computeIfAbsent(key, k -> create(k, name));
		return changed;
	}

	/** The profile the server confirmed, or null while it is unknown. */
	public @Nullable String detected() {
		return detected;
	}

	public void forgetDetected() {
		detected = null;
	}

	/** Whether observations may be stored right now. */
	public boolean tracking() {
		return detected != null && detected.equals(active.key);
	}

	/** Shows another profile without affecting tracking, which follows the server again after the next message. */
	public void view(String key) {
		ProfileData d = loaded.get(key);
		if (d != null) {
			active = d;
		}
	}

	/** Lets the player name a profile when the server has not. */
	public ProfileData createManually(String name) {
		String key = key(name);
		if (key.isEmpty()) {
			return active;
		}
		active = loaded.computeIfAbsent(key, k -> create(k, name));
		save();
		return active;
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
