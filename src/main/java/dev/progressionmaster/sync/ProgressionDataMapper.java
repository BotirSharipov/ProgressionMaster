package dev.progressionmaster.sync;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.progressionmaster.data.ApiMap;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.profile.OwnedItem;
import dev.progressionmaster.track.Reading;
import dev.progressionmaster.util.Text;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * Turns an imported profile into the same {@link Reading} that menus produce, following the rules in the dataset. A
 * field that is not in the answer yields nothing, never zero. The one exception is a missing key inside a map that is
 * present and known to leave out zeros.
 */
public final class ProgressionDataMapper {
	/** @param gear items by place */
	public record Result(Reading reading, Map<String, List<OwnedItem>> gear, SyncReport report) {
	}

	private static final List<String> RARITIES = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC");
	private static final List<String> TROPHIES = List.of("bronze", "silver", "gold", "diamond");
	private static final String HIDDEN = "Not in the answer. The API setting may be off, or this was never used.";

	private final Dataset data;

	public ProgressionDataMapper(Dataset data) {
		this.data = data;
	}

	public Result map(ProfilePayload p) {
		Reading out = new Reading();
		SyncReport report = new SyncReport();
		report.fetchedAt = p.fetchedAt();
		report.cached = p.cached();
		report.profileName = p.profile().name();
		if (p.profile().mode() == null) {
			report.notes.add("Unknown game mode \"" + p.profile().rawMode() + "\". Choose the mode in Settings.");
		}
		Map<String, int[]> counts = new LinkedHashMap<>();
		for (ApiMap.Rule r : data.api().rules()) {
			JsonElement root = root(p, r);
			if (r.task() != null) {
				task(r, root, out);
				continue;
			}
			Objective o = data.objective(r.obj());
			int[] c = counts.computeIfAbsent(r.section(), k -> new int[2]);
			if (o == null) {
				continue;
			}
			c[0]++;
			int before = out.values.size() + out.tiers.size();
			try {
				read(r, o, root, out);
			} catch (IllegalStateException | UnsupportedOperationException | NumberFormatException | ClassCastException e) {
				// One field of an unexpected type must not lose the rest.
				report.notes.add("Unexpected value for " + o.name());
			}
			c[1] += out.values.size() + out.tiers.size() > before ? 1 : 0;
		}
		balances(p, out);
		int sb = whole(ProfilePayload.at(p.member(), "leveling.experience"));
		out.skyblockXp = sb;
		out.coop = p.profile().members() > 1;
		if (ProfilePayload.at(p.member(), "shards.owned") instanceof JsonArray a) {
			shards(a, out);
		}
		if (ProfilePayload.at(p.member(), "player_data.visited_zones") instanceof JsonArray a) {
			zones(ProfilePayload.strings(a), out);
		}
		Map<String, List<OwnedItem>> gear = gear(p, report);
		accessories(gear, out, counts);
		for (var e : counts.entrySet()) {
			int[] c = e.getValue();
			String reason = c[1] >= c[0] ? null : switch (e.getKey()) {
				case "Garden" -> p.garden() == null ? p.reasons().getOrDefault("garden", HIDDEN) : HIDDEN;
				case "Museum" -> p.museum() == null ? p.reasons().getOrDefault("museum", HIDDEN) : HIDDEN;
				default -> HIDDEN;
			};
			report.sections.put(e.getKey(), new SyncReport.Section(c[0], c[1], reason));
		}
		if (gear.isEmpty()) {
			report.notes.add("No inventories in the answer. Turn on the inventory API in SkyBlock's settings to include equipment.");
		}
		report.objectives = (int) java.util.stream.Stream.concat(out.values.stream().map(Reading.Value::objective), out.tiers.keySet().stream()).distinct().count();
		report.items = gear.values().stream().mapToInt(List::size).sum();
		Set<String> known = new HashSet<>();
		data.api().rules().forEach(r -> known.add(r.path().split("[.:]")[0]));
		data.api().balances().forEach(b -> known.add(b.get(1).split("\\.")[0]));
		data.api().inventories().forEach(b -> known.add(b.get(1).split("\\.")[0]));
		known.addAll(List.of("leveling", "shards"));
		p.member().keySet().stream().filter(k -> !known.contains(k)).sorted().forEach(report.unmapped::add);
		return new Result(out, gear, report);
	}

	private static @Nullable JsonElement root(ProfilePayload p, ApiMap.Rule r) {
		return r.path().startsWith("garden.") ? wrap("garden", p.garden()) : r.path().startsWith("museum.") ? wrap("museum", p.museum())
				: r.shared() ? r.path().startsWith("player_data.") ? wrap("player_data", p.shared()) : p.shared() : p.member();
	}

	private static @Nullable JsonObject wrap(String key, @Nullable JsonObject o) {
		if (o == null) {
			return null;
		}
		JsonObject w = new JsonObject();
		w.add(key, o);
		return w;
	}

	private static double number(@Nullable JsonElement e) {
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : Double.NaN;
	}

	private static int whole(@Nullable JsonElement e) {
		double v = number(e);
		return Double.isNaN(v) ? -1 : (int) Math.floor(v);
	}

	/** The value at the path; zero when only the last key is missing and the rule allows it; NaN when unknown. */
	private static double number(ApiMap.Rule r, @Nullable JsonElement root, String path) {
		double v = number(ProfilePayload.at(root, path));
		if (!Double.isNaN(v)) {
			return v;
		}
		if (r.zero() && ProfilePayload.at(root, path) == null && present(root, path)) {
			return 0;
		}
		return Double.NaN;
	}

	/** Whether the map that would hold the last key exists. */
	private static boolean present(@Nullable JsonElement root, String path) {
		int dot = path.lastIndexOf('.');
		if (dot < 0) {
			return root instanceof JsonObject;
		}
		JsonElement parent = ProfilePayload.at(root, path.substring(0, dot));
		// slayer_bosses.zombie is missing as a whole until the first quest, so look one level further up as well.
		return parent instanceof JsonObject || parent == null && path.startsWith("slayer.") && ProfilePayload.at(root, "slayer.slayer_bosses") instanceof JsonObject
				|| parent == null && path.startsWith("dungeons.player_classes.") && ProfilePayload.at(root, "dungeons.player_classes") instanceof JsonObject;
	}

	private void read(ApiMap.Rule r, Objective o, @Nullable JsonElement root, Reading out) {
		if (root == null) {
			return;
		}
		String path = r.path();
		switch (r.op()) {
			case "num", "flag", "offset" -> {
				double v = number(r, root, path);
				if (!Double.isNaN(v)) {
					v += r.op().equals("offset") && r.key() != null ? Integer.parseInt(r.key()) : 0;
					put(r, o, r.op().equals("flag") ? Math.min(1, v) : v, out);
				}
			}
			case "xp" -> {
				double v = number(r, root, path);
				if (!Double.isNaN(v)) {
					put(r, o, level(o, v), out);
				}
			}
			case "powder" -> {
				double now = number(ProfilePayload.at(root, path));
				if (!Double.isNaN(now)) {
					double spent = number(ProfilePayload.at(root, path.replace("powder_", "powder_spent_")));
					double total = number(ProfilePayload.at(root, path + "_total"));
					out.atLeast(o.id(), Math.max(now + (Double.isNaN(spent) ? 0 : spent), Double.isNaN(total) ? 0 : total));
				}
			}
			case "size" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					put(r, o, a.size(), out);
				}
			}
			case "stack" -> {
				double v = number(r, root, path);
				if (!Double.isNaN(v)) {
					put(r, o, stacked(o, v), out);
				}
			}
			case "kills" -> {
				if (present(root, path + "0")) {
					int run = 0;
					while (run < o.tiers().size() && number(r, root, path + run) > 0) {
						run++;
					}
					put(r, o, run, out);
				}
			}
			case "run" -> {
				JsonElement e = ProfilePayload.at(root, path);
				if (e instanceof JsonObject m) {
					int run = 0;
					for (int i = 0; i < r.keys().size(); i++) {
						// A higher floor proves the lower ones: each is unlocked by the one before.
						run = number(m.get(r.keys().get(i))) > 0 ? i + 1 : run;
					}
					put(r, o, run, out);
				} else if (r.zero() && present(root, path)) {
					put(r, o, 0, out);
				}
			}
			case "weighted" -> {
				if (ProfilePayload.at(root, path) instanceof JsonObject m) {
					double sum = 0;
					for (var w : r.weights().entrySet()) {
						double v = number(ProfilePayload.at(m, w.getKey()));
						sum += Double.isNaN(v) ? 0 : v * w.getValue();
					}
					put(r, o, sum, out);
				}
			}
			case "sum", "total" -> {
				if (ProfilePayload.at(root, path) instanceof JsonObject m) {
					double sum = 0;
					for (String k : r.keys()) {
						double v = number(m.get(k));
						sum += Double.isNaN(v) ? 0 : v;
					}
					put(r, o, Math.min(sum, r.op().equals("total") ? o.max() : sum), out);
				}
			}
			case "tree" -> tree(r, o, root, out);
			case "list" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					List<String> have = ProfilePayload.strings(a);
					int run = 0;
					while (run < r.keys().size() && have.contains(r.keys().get(run))) {
						run++;
					}
					put(r, o, run, out);
				}
			}
			case "songs" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					long n = ProfilePayload.strings(a).stream().filter(s -> s.startsWith(r.key() + "_")).distinct().count();
					put(r, o, Math.min(o.max(), n), out);
				}
			}
			case "tutorial" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					int best = 0;
					for (String s : ProfilePayload.strings(a)) {
						String n = s.startsWith(r.key()) ? s.substring(r.key().length()) : "";
						best = n.matches("\\d{1,2}") ? Math.max(best, Integer.parseInt(n)) : best;
					}
					if (best > 0 && best <= o.tiers().size()) {
						out.atLeast(o.id(), o.tiers().get(best - 1).at());
					}
				}
			}
			case "status" -> {
				// Objectives the player never started are not listed, so a missing one stays unknown.
				if (ProfilePayload.at(root, path + ".status") instanceof JsonElement e && e.isJsonPrimitive()) {
					put(r, o, e.getAsString().equals("COMPLETE") ? 1 : 0, out);
				}
			}
			case "upgrade" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					int best = 0;
					for (JsonElement e : a) {
						if (e instanceof JsonObject u && u.has("upgrade") && u.get("upgrade").getAsString().equals(r.key())) {
							best = Math.max(best, whole(u.get("tier")));
						}
					}
					put(r, o, Math.min(o.max(), best), out);
				}
			}
			case "minion" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					Set<Integer> tiers = new TreeSet<>();
					for (String s : ProfilePayload.strings(a)) {
						String n = s.startsWith(r.key() + "_") ? s.substring(r.key().length() + 1) : "";
						if (n.matches("\\d{1,2}")) {
							tiers.add(Integer.parseInt(n));
						}
					}
					out.tiers.put(o.id(), tiers);
				}
			}
			case "trophy" -> {
				int dot = path.lastIndexOf('.');
				if (ProfilePayload.at(root, path.substring(0, dot)) instanceof JsonObject m) {
					Set<Integer> tiers = new TreeSet<>();
					for (int i = 0; i < TROPHIES.size(); i++) {
						if (number(m.get(path.substring(dot + 1) + "_" + TROPHIES.get(i))) > 0) {
							tiers.add(i + 1);
						}
					}
					out.tiers.put(o.id(), tiers);
				}
			}
			case "medal" -> {
				if (ProfilePayload.at(root, path) instanceof JsonObject m) {
					boolean gold = false;
					for (String b : List.of("gold", "platinum", "diamond")) {
						gold |= ProfilePayload.strings(m.get(b)).contains(r.key());
					}
					put(r, o, gold ? 1 : 0, out);
				}
			}
			case "chip" -> {
				double v = number(r, root, path);
				if (!Double.isNaN(v)) {
					// The number proves the chip is unlocked. Its rarity comes from redeemed duplicates and is not derived.
					if (v > 0) {
						out.atLeast(o.id(), 1);
					} else {
						out.set(o.id(), 0);
					}
				}
			}
			case "charm" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					boolean have = false;
					for (JsonElement e : a) {
						have |= e instanceof JsonObject c && c.has("type") && c.get("type").getAsString().equals(r.key());
					}
					put(r, o, have ? 1 : 0, out);
				}
			}
			case "contact" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					boolean have = ProfilePayload.strings(a).stream().anyMatch(s -> Text.key(s.replace('_', ' ')).equals(Text.key(r.key().replace('_', ' '))));
					// Contact ids do not always equal the display name, so an absent one is not proof.
					if (have) {
						out.set(o.id(), 1);
					}
				}
			}
			case "pet" -> pet(r, o, root, out);
			case "museum" -> {
				if (ProfilePayload.at(root, path) instanceof JsonArray a) {
					put(r, o, ProfilePayload.strings(a).contains(r.key()) ? 1 : 0, out);
				}
			}
			default -> throw new IllegalStateException("Unknown rule " + r.op());
		}
	}

	private static void put(ApiMap.Rule r, Objective o, double v, Reading out) {
		if (r.minimum()) {
			out.atLeast(o.id(), v);
		} else {
			out.set(o.id(), v);
		}
	}

	/** Level with its fraction from total experience. */
	static double level(Objective o, double xp) {
		double[] curve = o.curve();
		if (curve == null) {
			return 0;
		}
		int n = Math.min(curve.length, o.tiers().size());
		int level = 0;
		while (level < n && xp >= curve[level]) {
			level++;
		}
		if (level >= n) {
			return n;
		}
		double from = level == 0 ? 0 : curve[level - 1];
		return level + Math.min(0.9999, (xp - from) / (curve[level] - from));
	}

	/** Attribute level from the number of shards syphoned into it. */
	private static double stacked(Objective o, double shards) {
		double need = 0;
		int level = 0;
		for (Tier t : o.tiers()) {
			need += t.cost() == null || t.cost().items() == null ? Double.MAX_VALUE : t.cost().items().getFirst().amount();
			if (shards < need) {
				break;
			}
			level++;
		}
		return level;
	}

	/** Perk levels are kept per preset ("mining", "mining_2"); the highest one shows what was unlocked. */
	private static void tree(ApiMap.Rule r, Objective o, JsonElement root, Reading out) {
		int colon = r.path().indexOf(':');
		int dot = r.path().lastIndexOf('.', colon);
		String kind = r.path().substring(dot + 1, colon);
		String perk = r.path().substring(colon + 1);
		if (!(ProfilePayload.at(root, r.path().substring(0, dot)) instanceof JsonObject nodes)) {
			return;
		}
		boolean any = false;
		double best = 0;
		for (String k : nodes.keySet()) {
			if ((k.equals(kind) || k.matches(kind + "_\\d")) && nodes.get(k) instanceof JsonObject levels) {
				any = true;
				double v = number(levels.get(perk));
				best = Double.isNaN(v) ? best : Math.max(best, v);
			}
		}
		if (any) {
			out.set(o.id(), Math.min(o.max(), best));
		}
	}

	private static void pet(ApiMap.Rule r, Objective o, JsonElement root, Reading out) {
		if (!(ProfilePayload.at(root, r.path()) instanceof JsonArray a)) {
			return;
		}
		int best = 0;
		for (JsonElement e : a) {
			if (e instanceof JsonObject p && p.has("type") && p.get("type").getAsString().equals(r.key()) && p.has("tier")) {
				best = Math.max(best, RARITIES.indexOf(p.get("tier").getAsString()) + 1);
			}
		}
		// Whether the pet is at its maximum level depends on per-rarity experience tables, so that last step is left to menus.
		if (best >= o.max() - 1 && best > 0) {
			out.atLeast(o.id(), Math.min(best, o.max() - 1));
		} else {
			out.set(o.id(), best);
		}
	}

	private static void task(ApiMap.Rule r, @Nullable JsonElement root, Reading out) {
		JsonElement e = ProfilePayload.at(root, r.path());
		double units = switch (r.op()) {
			case "size" -> e instanceof JsonArray a ? a.size() : Double.NaN;
			case "prefix" -> e instanceof JsonArray a ? ProfilePayload.strings(a).stream().filter(s -> s.startsWith(r.key())).distinct().count() : Double.NaN;
			default -> number(e);
		};
		if (!Double.isNaN(units)) {
			out.tasks.put(r.task(), new Reading.Xp((int) units * r.xp(), 0));
		}
	}

	private void balances(ProfilePayload p, Reading out) {
		for (List<String> b : data.api().balances()) {
			double v = number(ProfilePayload.at(b.get(1).startsWith("banking.") ? p.shared() : p.member(), b.get(1)));
			if (!Double.isNaN(v) && !b.get(0).equals("Accessory Power")) {
				out.balances.put(b.get(0), v);
			}
		}
		if (ProfilePayload.at(p.member(), "currencies.essence") instanceof JsonObject m) {
			for (var e : m.entrySet()) {
				double v = number(ProfilePayload.at(e.getValue(), "current"));
				if (!Double.isNaN(v)) {
					String k = e.getKey().toLowerCase(Locale.ROOT);
					out.balances.put(Character.toUpperCase(k.charAt(0)) + k.substring(1) + " Essence", v);
				}
			}
		}
	}

	private void shards(JsonArray owned, Reading out) {
		Map<String, String> byType = new HashMap<>();
		data.shards().shards().values().forEach(s -> byType.put(s.internalId().replace("SHARD_", ""), s.internalId()));
		for (JsonElement e : owned) {
			if (e instanceof JsonObject s && s.has("type")) {
				String id = byType.get(s.get("type").getAsString().toUpperCase(Locale.ROOT).replace("SHARD_", ""));
				int n = whole(s.get("amount_owned"));
				if (id != null && n >= 0) {
					out.shards.put(id, n);
				}
			}
		}
	}

	/** Visiting an island proves that it is unlocked. */
	private void zones(List<String> zones, Reading out) {
		Set<String> seen = new HashSet<>();
		zones.forEach(z -> seen.add(Text.key(z.replace('_', ' '))));
		for (Objective o : data.objectives().values()) {
			if (o.id().startsWith("area.") && seen.contains(Text.key(o.name()))) {
				out.set(o.id(), 1);
			}
		}
	}

	private Map<String, List<OwnedItem>> gear(ProfilePayload p, SyncReport report) {
		Map<String, List<OwnedItem>> out = new LinkedHashMap<>();
		for (List<String> i : data.api().inventories()) {
			List<JsonElement> found = new ArrayList<>();
			expand(p.member(), i.get(1), found);
			List<OwnedItem> items = new ArrayList<>();
			boolean any = false;
			for (JsonElement e : found) {
				if (ProfilePayload.at(e, "data") instanceof JsonElement d && d.isJsonPrimitive()) {
					try {
						any = true;
						for (OwnedItem o : InventoryDecoder.decode(d.getAsString())) {
							ItemInfo info = data.item(o.id());
							if (info != null && info.category() != null) {
								items.add(o);
							}
						}
					} catch (IOException | RuntimeException x) {
						report.notes.add(i.get(0) + " could not be decoded");
					}
				}
			}
			if (any) {
				out.put(i.get(0), items);
			}
		}
		return out;
	}

	private static void expand(@Nullable JsonElement from, String path, List<JsonElement> out) {
		if (from == null) {
			return;
		}
		int star = path.indexOf('*');
		if (star < 0) {
			JsonElement e = path.isEmpty() ? from : ProfilePayload.at(from, path);
			if (e != null) {
				out.add(e);
			}
			return;
		}
		JsonElement e = star == 0 ? from : ProfilePayload.at(from, path.substring(0, star - 1));
		String rest = path.substring(Math.min(path.length(), star + 2));
		if (e instanceof JsonObject o) {
			o.entrySet().forEach(x -> expand(x.getValue(), rest, out));
		}
	}

	/** The Accessory Bag is complete in the API, so lines without an item there and in the inventory are not owned. */
	private void accessories(Map<String, List<OwnedItem>> gear, Reading out, Map<String, int[]> counts) {
		int[] c = counts.computeIfAbsent("Accessories", k -> new int[2]);
		List<OwnedItem> bag = gear.get("Accessory Bag");
		Set<String> ids = new HashSet<>();
		gear.values().forEach(l -> l.forEach(i -> ids.add(i.id())));
		for (Objective o : data.in(Category.ACCESSORIES)) {
			if (!o.id().startsWith("accessory.")) {
				continue;
			}
			c[0]++;
			int best = 0;
			for (int i = 0; i < o.items().size(); i++) {
				best = ids.contains(o.items().get(i)) ? i + 1 : best;
			}
			if (bag != null || best > 0) {
				c[1]++;
				if (bag != null) {
					out.set(o.id(), best);
				} else {
					out.atLeast(o.id(), best);
				}
			}
		}
	}
}
