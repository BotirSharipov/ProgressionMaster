package dev.progressionmaster.sync;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.ProfileManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * One normalised answer of the backend. Sections that are missing stay null; nothing is filled with defaults.
 *
 * @param member  fields of the requested player
 * @param shared  co-op totals and profile upgrades
 * @param reasons why a part is missing, by part name
 */
public record ProfilePayload(String account, Listed profile, long fetchedAt, boolean cached, JsonObject member, JsonObject shared, @Nullable JsonObject garden, @Nullable JsonObject museum,
		Map<String, String> reasons) {
	static final int SCHEMA = 1;

	/** @param mode null when the game mode is not known to this version */
	public record Listed(String id, String name, @Nullable GameMode mode, @Nullable String rawMode, boolean selected, int members) {
	}

	public static List<Listed> profiles(String json) throws SyncException {
		JsonObject root = root(json);
		List<Listed> out = new ArrayList<>();
		try {
			for (JsonElement e : root.getAsJsonArray("profiles")) {
				out.add(listed(e.getAsJsonObject()));
			}
		} catch (IllegalStateException | NullPointerException | ClassCastException | UnsupportedOperationException e) {
			throw malformed();
		}
		return out;
	}

	public static ProfilePayload parse(String json) throws SyncException {
		JsonObject root = root(json);
		try {
			if (root.get("schema").getAsInt() != SCHEMA) {
				throw new SyncException(SyncException.Code.MALFORMED, "The backend uses a newer format. Update ProgressionMaster.");
			}
			String account = ProfileManager.normalize(root.get("account").getAsString());
			if (account == null || !(root.get("member") instanceof JsonObject member)) {
				throw malformed();
			}
			Map<String, String> reasons = new TreeMap<>();
			if (root.get("unavailable") instanceof JsonObject u) {
				u.entrySet().forEach(e -> reasons.put(e.getKey(), e.getValue().getAsString()));
			}
			return new ProfilePayload(account, listed(root.getAsJsonObject("profile")), root.get("fetchedAt").getAsLong(), root.has("cached") && root.get("cached").getAsBoolean(), member,
					root.get("shared") instanceof JsonObject s ? s : new JsonObject(), root.get("garden") instanceof JsonObject g ? g : null, root.get("museum") instanceof JsonObject m ? m : null, reasons);
		} catch (IllegalStateException | NullPointerException | ClassCastException | UnsupportedOperationException | NumberFormatException e) {
			throw malformed();
		}
	}

	private static Listed listed(JsonObject o) throws SyncException {
		String id = ProfileManager.normalize(o.get("id").getAsString());
		if (id == null) {
			throw malformed();
		}
		String raw = o.get("mode") == null || o.get("mode").isJsonNull() ? null : o.get("mode").getAsString();
		GameMode mode = raw == null ? GameMode.CLASSIC : switch (raw) {
			case "ironman" -> GameMode.IRONMAN;
			case "island" -> GameMode.STRANDED;
			case "bingo" -> GameMode.BINGO;
			default -> null;
		};
		return new Listed(id, o.get("name").getAsString(), mode, raw, o.has("selected") && o.get("selected").getAsBoolean(), o.has("members") ? o.get("members").getAsInt() : 1);
	}

	private static SyncException malformed() {
		return new SyncException(SyncException.Code.MALFORMED, "The backend sent an answer that could not be read.");
	}

	/** Checks the envelope and turns the backend's error codes into exceptions. */
	private static JsonObject root(String json) throws SyncException {
		JsonObject o;
		try {
			o = JsonParser.parseString(json).getAsJsonObject();
		} catch (JsonParseException | IllegalStateException e) {
			throw malformed();
		}
		if (o.get("ok") != null && o.get("ok").isJsonPrimitive() && o.get("ok").getAsBoolean()) {
			return o;
		}
		if (o.get("error") instanceof JsonObject e && e.has("code")) {
			long retry = e.has("retryAfter") ? e.get("retryAfter").getAsLong() * 1000 : 0;
			throw switch (e.get("code").getAsString()) {
				case "rate_limited" -> new SyncException(SyncException.Code.RATE_LIMITED, "Too many requests right now.", Math.max(1000, retry));
				case "not_found" -> new SyncException(SyncException.Code.NOT_FOUND, "That profile was not found.");
				case "no_profiles" -> new SyncException(SyncException.Code.NO_PROFILES, "Hypixel lists no SkyBlock profiles for this account.");
				case "invalid_request" -> new SyncException(SyncException.Code.INVALID_REQUEST, "The backend rejected the request.");
				case "not_configured" -> new SyncException(SyncException.Code.NOT_CONFIGURED, "The backend has no Hypixel API key yet.");
				default -> new SyncException(SyncException.Code.UPSTREAM, "Hypixel's API did not answer. Try again later.", retry);
			};
		}
		throw malformed();
	}

	/** Finds a nested element. Path parts are separated by dots; an exact key wins over a split one. */
	static @Nullable JsonElement at(@Nullable JsonElement from, String path) {
		JsonElement now = from;
		String rest = path;
		while (!rest.isEmpty()) {
			if (!(now instanceof JsonObject o)) {
				return null;
			}
			if (o.has(rest)) {
				now = o.get(rest);
				break;
			}
			int dot = rest.indexOf('.');
			if (dot < 0) {
				return null;
			}
			now = o.get(rest.substring(0, dot));
			rest = rest.substring(dot + 1);
		}
		return now == null || now.isJsonNull() ? null : now;
	}

	static List<String> strings(JsonElement e) {
		List<String> out = new ArrayList<>();
		if (e instanceof JsonArray a) {
			a.forEach(x -> {
				if (x.isJsonPrimitive()) {
					out.add(x.getAsString());
				}
			});
		}
		return out;
	}
}
