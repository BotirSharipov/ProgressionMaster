package dev.progressionmaster.track;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * One menu saved for a bug report and usable as a parser test. Player names, ids, coordinates and co-op contributions
 * are removed before it is written; it stays on the player's computer.
 *
 * @param values what the parser understood
 */
public record MenuCapture(int schema, String dataset, String game, String mode, int skyblockXp, String title, List<MenuSnapshot.Slot> slots, Map<String, Double> values,
		Map<String, Set<Integer>> tiers, Map<String, Integer> tasks) {
	private static final Pattern RANKED = Pattern.compile("\\[(?:VIP|MVP|YOUTUBE|ADMIN|GM|\\d+)\\+*]\\s*\\w+(?:\\s*\\[(?:VIP|MVP)\\+*]\\s*\\w+)?");
	private static final Pattern UUID = Pattern.compile("(?i)[0-9a-f]{8}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{4}-?[0-9a-f]{12}");
	private static final Pattern COORDINATES = Pattern.compile("-?\\d+(?:\\.\\d+)?[, ]\\s*-?\\d+(?:\\.\\d+)?[, ]\\s*-?\\d+(?:\\.\\d+)?(?![\\d,])");

	public static MenuCapture of(MenuSnapshot m, Reading r, Collection<String> names, String mode, int skyblockXp, String dataset, String game) {
		List<MenuSnapshot.Slot> slots = new ArrayList<>();
		for (MenuSnapshot.Slot s : m.slots()) {
			List<String> lore = new ArrayList<>();
			boolean contributions = false;
			for (String line : s.lore()) {
				if (line.toLowerCase(java.util.Locale.ROOT).startsWith("co-op contributions")) {
					contributions = true;
					lore.add(line);
				} else if (contributions && !line.isBlank()) {
					lore.add("Player: 0");
				} else {
					contributions = false;
					lore.add(clean(line, names));
				}
			}
			slots.add(new MenuSnapshot.Slot(s.index(), s.item(), s.id(), s.pet(), clean(s.name(), names), lore));
		}
		Map<String, Double> values = new TreeMap<>();
		r.values.forEach(v -> values.put(v.objective(), v.value()));
		Map<String, Integer> tasks = new TreeMap<>();
		r.tasks.forEach((k, v) -> tasks.put(k, v.earned()));
		return new MenuCapture(1, dataset, game, mode, skyblockXp, clean(Text.clean(m.title()), names), slots, values, new TreeMap<>(r.tiers), tasks);
	}

	private static String clean(String s, Collection<String> names) {
		String out = UUID.matcher(RANKED.matcher(s).replaceAll("Player")).replaceAll("ID");
		// "1,234,567" is an amount, not a position.
		if (!out.matches(".*\\d{1,3}(?:,\\d{3})+.*")) {
			out = COORDINATES.matcher(out).replaceAll("X Y Z");
		}
		for (String n : names) {
			if (n.length() >= 3) {
				out = out.replaceAll("(?i)(?<!\\w)" + Pattern.quote(n) + "(?!\\w)", "Player");
			}
		}
		return out;
	}

	public String json() {
		return new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create().toJson(this);
	}

	public static MenuCapture read(String json) throws JsonParseException {
		return new GsonBuilder().create().fromJson(JsonParser.parseString(json), MenuCapture.class);
	}

	public MenuSnapshot snapshot() {
		return new MenuSnapshot(title, slots);
	}
}
