package dev.progressionmaster.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Reads a dataset. Every file must match the checksum in the manifest, and data is only ever parsed, never executed. */
public final class DatasetLoader {
	public static final int SCHEMA = 2;
	private static final String ROOT = "/assets/progressionmaster/data/";
	private static final int MAX_FILE = 32 * 1024 * 1024;

	@FunctionalInterface
	public interface Opener {
		@Nullable InputStream open(String path) throws IOException;
	}

	static final Gson GSON = new GsonBuilder()
			.registerTypeAdapter(Ingredient.class, (JsonDeserializer<Ingredient>) (j, t, c) -> {
				JsonArray a = j.getAsJsonArray();
				return new Ingredient(a.get(0).getAsString(), a.get(1).getAsDouble());
			})
			.registerTypeAdapter(GuideStage.Ref.class, (JsonDeserializer<GuideStage.Ref>) (j, t, c) -> {
				JsonArray a = j.getAsJsonArray();
				return new GuideStage.Ref(a.get(0).getAsString(), a.get(1).getAsDouble());
			})
			.registerTypeAdapter(ItemInfo.Recipe.class, (JsonDeserializer<ItemInfo.Recipe>) (j, t, c) -> {
				JsonArray a = j.getAsJsonArray();
				List<Ingredient> in = c.deserialize(a.get(2), new TypeToken<List<Ingredient>>() { }.getType());
				return new ItemInfo.Recipe(a.get(0).getAsString(), a.get(1).getAsInt(), in, a.size() > 3 ? a.get(3).getAsInt() : 0);
			})
			.create();

	private DatasetLoader() {
	}

	public static Dataset bundled() throws DatasetException {
		return load(p -> DatasetLoader.class.getResourceAsStream(ROOT + p));
	}

	public static Dataset directory(Path dir) throws DatasetException {
		Path base = dir.toAbsolutePath().normalize();
		return load(p -> {
			Path f = base.resolve(p).normalize();
			// A manifest must not be able to point outside its own folder.
			return f.startsWith(base) && Files.isRegularFile(f) ? Files.newInputStream(f) : null;
		});
	}

	public static Dataset load(Opener opener) throws DatasetException {
		try {
			Manifest m = GSON.fromJson(text(opener, "manifest.json", null), Manifest.class);
			if (m == null || m.files() == null || m.version() == null) {
				throw new DatasetException("The dataset manifest is incomplete");
			}
			if (m.schema() != SCHEMA) {
				throw new DatasetException("Dataset schema " + m.schema() + " is not supported by this version");
			}
			Map<String, String> files = new HashMap<>();
			for (var e : m.files().entrySet()) {
				files.put(e.getKey(), text(opener, e.getKey(), e.getValue()));
			}
			Dataset d = parse(m, files);
			List<String> problems = DatasetValidator.validate(d);
			if (!problems.isEmpty()) {
				throw new DatasetException(problems.size() + " problems, first: " + problems.getFirst());
			}
			return d;
		} catch (IOException e) {
			throw e instanceof DatasetException x ? x : new DatasetException("The dataset could not be read", e);
		} catch (JsonParseException | IllegalArgumentException | IllegalStateException | NullPointerException | IndexOutOfBoundsException e) {
			throw new DatasetException("The dataset is malformed: " + e.getMessage(), e);
		}
	}

	private static String text(Opener opener, String path, @Nullable String sha) throws IOException {
		try (InputStream in = opener.open(path)) {
			if (in == null) {
				throw new DatasetException("Missing dataset file " + path);
			}
			byte[] b = in.readNBytes(MAX_FILE + 1);
			if (b.length > MAX_FILE) {
				throw new DatasetException(path + " is too large");
			}
			if (sha != null && !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)).equals(sha)) {
				throw new DatasetException(path + " does not match its checksum");
			}
			return new String(b, StandardCharsets.UTF_8);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static <T> T read(Map<String, String> files, String name, TypeToken<T> type) throws DatasetException {
		String s = files.get(name);
		T v = s == null ? null : GSON.fromJson(s, type);
		if (v == null) {
			throw new DatasetException("Missing dataset file " + name);
		}
		return v;
	}

	private static Dataset parse(Manifest m, Map<String, String> files) throws DatasetException {
		List<Objective> objectives = new ArrayList<>(m.objectives());
		for (Category c : Category.values()) {
			String name = "objectives/" + c.id() + ".json";
			if (files.containsKey(name)) {
				for (RawObjective r : read(files, name, new TypeToken<List<RawObjective>>() { })) {
					objectives.add(new Objective(r));
				}
			}
		}
		Map<String, ItemInfo> items = read(files, "items.json", new TypeToken<LinkedHashMap<String, ItemInfo>>() { });
		items.forEach((id, i) -> i.id = id);
		JsonObject ev = GSON.fromJson(files.get("events.json"), JsonObject.class);
		List<EventDef> events = GSON.fromJson(ev.get("events"), new TypeToken<List<EventDef>>() { }.getType());
		List<Dataset.LevelReward> rewards = new ArrayList<>();
		for (JsonElement e : GSON.fromJson(files.get("levels.json"), JsonObject.class).getAsJsonArray("features")) {
			rewards.add(new Dataset.LevelReward(e.getAsJsonArray().get(0).getAsInt(), e.getAsJsonArray().get(1).getAsString()));
		}
		return new Dataset(m, objectives, read(files, "tasks.json", new TypeToken<List<XpTask>>() { }),
				read(files, "guide.json", new TypeToken<List<GuideStage>>() { }), items, events, ev.get("epoch").getAsLong(),
				read(files, "recurring.json", new TypeToken<List<Recurring>>() { }), read(files, "advice.json", new TypeToken<Advice>() { }),
				read(files, "sources.json", new TypeToken<List<SourceInfo>>() { }), shards(files), rewards,
				read(files, "api_map.json", new TypeToken<ApiMap>() { }),
				read(files, "upgrades.json", new TypeToken<UpgradeData>() { }));
	}

	private static ShardData shards(Map<String, String> files) throws DatasetException {
		Map<String, ShardData.Shard> shards = new LinkedHashMap<>();
		for (ShardData.Shard s : read(files, "shards.json", new TypeToken<List<ShardData.Shard>>() { })) {
			shards.put(s.id(), s);
		}
		Map<String, List<ShardData.Fusion>> fusions = new HashMap<>();
		// One line per result and amount: "C1 2 C4:U1,U2;C5:U1"
		for (String line : files.getOrDefault("shard_recipes.txt", "").split("\n")) {
			if (line.isBlank()) {
				continue;
			}
			String[] parts = line.strip().split("[ ;]");
			List<ShardData.Fusion> out = fusions.computeIfAbsent(parts[0], k -> new ArrayList<>());
			int amount = Integer.parseInt(parts[1]);
			for (int i = 2; i < parts.length; i++) {
				int colon = parts[i].indexOf(':');
				String first = parts[i].substring(0, colon).intern();
				for (String second : parts[i].substring(colon + 1).split(",")) {
					if (!shards.containsKey(first) || !shards.containsKey(second)) {
						throw new DatasetException("Fusion for " + parts[0] + " uses an unknown shard");
					}
					out.add(new ShardData.Fusion(first, shards.get(second).id(), amount));
				}
			}
		}
		return new ShardData(shards, fusions);
	}
}
