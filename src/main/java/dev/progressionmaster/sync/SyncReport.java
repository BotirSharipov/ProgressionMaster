package dev.progressionmaster.sync;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** What the last import did. Stored with the profile so it can be shown later. */
public final class SyncReport {
	/**
	 * @param expected  mapped objectives of the area
	 * @param imported  objectives the response had a value for
	 * @param reason    why something is missing, or null
	 */
	public record Section(int expected, int imported, @Nullable String reason) {
		public String state() {
			return imported == 0 ? "Unavailable" : imported < expected ? "Partly imported" : "Imported";
		}
	}

	/** @param kept the value that stays; {@code other} is what the import said */
	public record Conflict(String objective, double kept, String keptFrom, double other, long at) {
	}

	/** When Hypixel's data was fetched, in epoch milliseconds. */
	public long fetchedAt;
	/** When it was imported. */
	public long at;
	public boolean cached;
	public String profileName = "";
	/** Objectives the response had a value for. */
	public int objectives;
	/** Objectives whose stored value changed. */
	public int updated;
	/** Items found in inventories. */
	public int items;
	public Map<String, Section> sections = new LinkedHashMap<>();
	public List<Conflict> conflicts = new ArrayList<>();
	/** Problems that did not stop the import. */
	public List<String> notes = new ArrayList<>();
	/** Top-level fields the mod does not know, for diagnostics. */
	public List<String> unmapped = new ArrayList<>();

	/** Drops parts a damaged file left out. */
	public SyncReport repaired() {
		sections = sections == null ? new LinkedHashMap<>() : sections;
		sections.values().removeIf(java.util.Objects::isNull);
		conflicts = conflicts == null ? new ArrayList<>() : conflicts;
		conflicts.removeIf(c -> c == null || c.objective() == null);
		notes = notes == null ? new ArrayList<>() : notes;
		unmapped = unmapped == null ? new ArrayList<>() : unmapped;
		profileName = profileName == null ? "" : profileName;
		return this;
	}
}
