package dev.progressionmaster.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.progressionmaster.ProgressionMaster;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Versioned JSON files with atomic replacement. The previous good copy is kept as .bak; unreadable files are moved
 * aside, never deleted, and the backup is used instead.
 */
public final class JsonStore<T> {
	public static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

	private final Class<T> type;
	private final int schema;
	/** migrations.get(n) upgrades schema n + 1 to n + 2. */
	private final List<UnaryOperator<JsonObject>> migrations;

	public JsonStore(Class<T> type, int schema, List<UnaryOperator<JsonObject>> migrations) {
		if (migrations.size() != schema - 1) {
			throw new IllegalArgumentException("Schema " + schema + " needs " + (schema - 1) + " migrations");
		}
		this.type = type;
		this.schema = schema;
		this.migrations = List.copyOf(migrations);
	}

	public @Nullable T load(Path file) {
		T loaded = tryLoad(file);
		return loaded != null ? loaded : tryLoad(backup(file));
	}

	private @Nullable T tryLoad(Path file) {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			JsonElement parsed = JsonParser.parseString(Files.readString(file));
			if (!parsed.isJsonObject()) {
				throw new JsonParseException("Expected a JSON object");
			}
			JsonObject root = parsed.getAsJsonObject();
			int found = root.has("schemaVersion") ? root.get("schemaVersion").getAsInt() : 1;
			if (found > schema) {
				// Written by a newer version: keep an untouched copy before this version rewrites it.
				Files.copy(file, sibling(file, ".v" + found), StandardCopyOption.REPLACE_EXISTING);
				ProgressionMaster.LOGGER.warn("{} uses newer schema {}; a copy was kept", file.getFileName(), found);
			}
			for (int v = Math.max(1, found); v < schema; v++) {
				root = migrations.get(v - 1).apply(root);
			}
			root.addProperty("schemaVersion", schema);
			return GSON.fromJson(root, type);
		} catch (JsonParseException | IllegalStateException | UnsupportedOperationException | NumberFormatException
				| ClassCastException e) {
			quarantine(file, e);
		} catch (IOException e) {
			ProgressionMaster.LOGGER.error("Could not read {}", file, e);
		}
		return null;
	}

	private static void quarantine(Path file, Exception cause) {
		Path target = sibling(file, ".corrupt-" + System.currentTimeMillis());
		ProgressionMaster.LOGGER.error("{} is damaged; moved to {}", file, target.getFileName(), cause);
		try {
			Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			ProgressionMaster.LOGGER.error("Could not move damaged file {}", file, e);
		}
	}

	/** Serialises on the calling thread so the object can keep changing while the text is written elsewhere. */
	public String serialize(T value) {
		return GSON.toJson(value);
	}

	public static void write(Path file, String json) throws IOException {
		Files.createDirectories(file.getParent());
		Path tmp = sibling(file, ".tmp");
		Files.writeString(tmp, json);
		if (Files.isRegularFile(file)) {
			Files.copy(file, backup(file), StandardCopyOption.REPLACE_EXISTING);
		}
		try {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static Path backup(Path file) {
		return sibling(file, ".bak");
	}

	private static Path sibling(Path file, String suffix) {
		return file.resolveSibling(file.getFileName() + suffix);
	}
}
