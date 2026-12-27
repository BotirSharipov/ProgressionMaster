package dev.progressionmaster.track;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.data.Tier;
import dev.progressionmaster.data.XpTask;
import dev.progressionmaster.util.Roman;
import dev.progressionmaster.util.Text;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Reads SkyBlock menus. Each menu has its own small reader; anything that does not match its expected shape is skipped,
 * so a changed layout loses information instead of storing wrong numbers.
 */
public final class MenuParser {
	private static final Pattern PAGE = Pattern.compile("^\\((\\d+)/(\\d+)\\) | \\((\\d+)/(\\d+)\\)$");
	private static final Pattern RATIO = Pattern.compile("([\\d,.]+[kKmMbB]?) ?/ ?([\\d,.]+[kKmMbB]?)");
	private static final Pattern XP_RATIO = Pattern.compile("([\\d,]+) ?/ ?([\\d,]+) XP\\b");
	private static final Pattern TASK_XP = Pattern.compile("XP Gained from Task: ([\\d,]+) XP");
	private static final Pattern MARK = Pattern.compile("^([\u2714\u2716]) (.+?)(?: \\((\\d+)/(\\d+)\\))?$");
	private static final Pattern PROGRESS_TO = Pattern.compile("^Progress to (?:Level |Tier |LVL )?.*?: ?([\\d.]+)%");
	private static final Pattern TOTAL_COLLECTED = Pattern.compile("^Total [Cc]ollected: ([\\d,]+)");
	private static final Pattern KILLS = Pattern.compile("^Kills: ([\\d,]+)");
	private static final Pattern SLAYER_LEVEL = Pattern.compile("(Zombie|Spider|Wolf|Enderman|Blaze|Vampire) Slayer:? LVL (\\d+)");
	private static final Pattern MINION_TIER = Pattern.compile("^([\u2714\u2716]) Tier ([IVX]+)$");
	private static final Pattern PET = Pattern.compile("^\\[Lvl ([\\d,]+)] .+");
	private static final Pattern OWNED_SHARDS = Pattern.compile("^Owned: ([\\d,]+) Shards?");
	private static final Pattern ATTRIBUTE_LINE = Pattern.compile("^(.+?) \\(\\w+\\)$");
	private static final Pattern POWER = Pattern.compile("^(?:Total|Accessory Power): ([\\d,.]+)(?: Accessory Power)?$");
	private static final Pattern PERK_LEVEL = Pattern.compile("^Level (\\d+)(?:/\\d+)?.*");
	private static final Pattern BALANCE = Pattern.compile("^(?:Your )?(Mithril Powder|Gemstone Powder|Glacite Powder|Forest Whispers|Desert Whispers|\\w+ Essence): ([\\d,]+)$");
	private static final Pattern MUSEUM = Pattern.compile("^Museum ?[^\\w\\s]+ ?(.+)$");
	private static final Pattern OTHER_MUSEUM = Pattern.compile("^(?:.+['\u2019]s? Museum|Museum Browser)$");
	private static final Pattern CONTACT_COUNT = Pattern.compile("^Your contacts: (\\d+)/\\d+");
	private static final Pattern TROPHY = Pattern.compile("^(Bronze|Silver|Gold|Diamond):? ?([\u2714\u2716]|[\\d,]+)");
	private static final List<String> RARITIES = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC");
	private static final Set<String> CLASSES = Set.of("healer", "mage", "berserk", "archer", "tank");

	private final Names names;
	private final Dataset data;
	private final Map<String, String> shardByInternal = new HashMap<>();
	private boolean ownMuseum;
	private final PageCollector accessories = new PageCollector();
	private final PageCollector pets = new PageCollector();

	/** Collects ids over the pages of a menu, so an absence can be told from an unopened page. */
	private static final class PageCollector {
		private final Map<Integer, Map<String, Double>> pages = new HashMap<>();
		private int count;
		/** Contents of the page being read. */
		Map<String, Double> now = new HashMap<>();

		/** Starts reading a page. Opening it again replaces what it held before, in whatever order pages are visited. */
		void open(int page, int count) {
			if (count != this.count) {
				pages.clear();
				this.count = count;
			}
			now = new HashMap<>();
			pages.put(page, now);
		}

		boolean complete() {
			return pages.size() >= count;
		}

		Map<String, Double> seen() {
			Map<String, Double> all = new HashMap<>();
			pages.values().forEach(p -> p.forEach((k, v) -> all.merge(k, v, Math::max)));
			return all;
		}

		void clear() {
			pages.clear();
			count = 0;
		}
	}

	public MenuParser(Dataset data) {
		this.data = data;
		names = new Names(data);
		data.shards().shards().values().forEach(s -> shardByInternal.put(Text.key(s.name()), s.internalId()));
	}

	/** Forget half-read menus when the profile changes. */
	public void reset() {
		ownMuseum = false;
		accessories.clear();
		pets.clear();
	}

	public Reading parse(MenuSnapshot menu) {
		Reading out = new Reading();
		String title = Text.clean(menu.title());
		int page = 1;
		int pages = 1;
		Matcher p = PAGE.matcher(title);
		if (p.find()) {
			page = Integer.parseInt(p.group(1) != null ? p.group(1) : p.group(3));
			pages = Integer.parseInt(p.group(2) != null ? p.group(2) : p.group(4));
			title = p.replaceAll("").strip();
		}
		balances(menu, out);
		if (title.equals("Ways to Level Up") || title.startsWith("Tasks \u279c") || title.equals("Skill Related Tasks") || taskGroup(title)) {
			tasks(menu, title, out);
		} else if (title.equals("SkyBlock Leveling") || title.equals("SkyBlock Menu")) {
			level(menu, out);
		} else if (title.equals("Your Skills") || title.equals("Dungeoneering") || title.equals("Dungeon Classes") || title.equals("Catacombs Gate")) {
			levels(menu, out);
		} else if (title.equals("Crafted Minions")) {
			minions(menu, out);
		} else if (title.endsWith("Collections") || title.endsWith("Collection") && !title.startsWith("Hoppity")) {
			collections(menu, title, out);
		} else if (title.contains("Bestiary")) {
			bestiary(menu, title, out);
		} else if (title.equals("Slayer") || title.endsWith(" Slayer") || title.equals("Slayer Leveling")) {
			slayers(menu, title, out);
		} else if (title.contains("Museum")) {
			museum(menu, title, out);
		} else if (title.equals("Pets") || title.startsWith("Pets:")) {
			pets(menu, title.equals("Pets") ? pages : Integer.MAX_VALUE, page, out);
		} else if (title.equals("Accessory Bag")) {
			accessories(menu, page, pages, out);
		} else if (title.equals("Heart of the Mountain")) {
			tree(menu, "mining.perk.", "mining.hotm", "mining.potm", "Core of the Mountain", out);
		} else if (title.equals("Heart of the Forest")) {
			tree(menu, "foraging.perk.", "foraging.hotf", "foraging.cotf", "Center of the Forest", out);
		} else if (title.equals("Hunting Box") || title.equals("Attribute Menu")) {
			attributes(menu, title.equals("Hunting Box"), out);
		} else if (title.endsWith(" Essence Shop")) {
			essence(menu, title, out);
		} else if (title.equals("Crop Milestones")) {
			named(menu, "garden.milestone.", " milestone", out);
		} else if (title.equals("Crop Upgrades")) {
			named(menu, "garden.upgrade.", " upgrade", out);
		} else if (title.equals("Garden Desk") || title.startsWith("Garden Level")) {
			garden(menu, out);
		} else if (title.startsWith("Abiphone")) {
			contacts(menu, out);
		} else if (title.equals("Trophy Fish")) {
			trophies(menu, out);
		}
		return out;
	}

	private static boolean taskGroup(String title) {
		int arrow = title.indexOf(" \u279c ");
		return arrow > 0 && Set.of("Core", "Event", "Dungeon", "Essence Shop", "Slaying", "Skill Related", "Mining", "Farming", "Fishing", "Foraging", "Miscellaneous",
				"Story", "Consumables").contains(title.substring(0, arrow));
	}

	private static double value(String s) {
		return Text.number(s);
	}

	private static double @Nullable [] ratio(List<String> lore) {
		for (String l : lore) {
			Matcher m = RATIO.matcher(l);
			if (m.find()) {
				double a = value(m.group(1));
				double b = value(m.group(2));
				if (!Double.isNaN(a) && b > 0) {
					return new double[] {a, b};
				}
			}
		}
		return null;
	}

	// ---- SkyBlock XP tasks: the one menu family that covers almost everything

	private void tasks(MenuSnapshot menu, String title, Reading out) {
		int arrow = title.indexOf(" \u279c ");
		XpTask scope = arrow < 0 ? null : names.task(title.substring(arrow + 3));
		for (MenuSnapshot.Slot s : menu.slots()) {
			int[] xp = taskXp(s.lore());
			XpTask t = names.task(s.name());
			if (t != null && xp != null) {
				out.tasks.put(t.id(), new Reading.Xp(xp[0], xp[1]));
				List<Objective> only = data.ofTask(t.id());
				if (only.size() == 1) {
					fromXp(only.getFirst(), xp[0], out);
				}
			}
			Objective self = names.inTask(s.name(), scope);
			if (self != null && xp != null && data.ofTask(self.task()).size() > 1) {
				fromXp(self, xp[0], out);
			}
			marks(s.lore(), t, self, out);
		}
	}

	private static int @Nullable [] taskXp(List<String> lore) {
		boolean total = false;
		for (String l : lore) {
			total |= l.startsWith("Total Progress");
			Matcher m = XP_RATIO.matcher(l);
			if (total && m.find()) {
				return new int[] {(int) value(m.group(1)), (int) value(m.group(2))};
			}
			m = TASK_XP.matcher(l);
			if (m.find()) {
				return new int[] {(int) value(m.group(1)), 0};
			}
		}
		return null;
	}

	/** Lines such as "✔ One Punch 1" or "✖ Defeat Sven Packmaster (3/4)". */
	private void marks(List<String> lore, @Nullable XpTask task, @Nullable Objective self, Reading out) {
		int own = 0;
		boolean ownSeen = false;
		for (String l : lore) {
			Matcher m = MARK.matcher(l);
			if (!m.matches()) {
				continue;
			}
			boolean done = m.group(1).equals("\u2714");
			Names.Leveled n = Names.split(m.group(2));
			if (self != null && (Text.key(n.base()).equals(Text.key(self.name())) || self.menuNames().stream().anyMatch(x -> Text.key(x).equals(Text.key(n.base())))) && n.level() > 0) {
				ownSeen = true;
				own += done ? 1 : 0;
				continue;
			}
			Objective o = task == null ? null : names.inTask(m.group(2), task);
			if (o == null) {
				continue;
			}
			if (m.group(3) != null) {
				int count = Integer.parseInt(m.group(3));
				if (count <= o.tiers().size() && Integer.parseInt(m.group(4)) == o.tiers().size()) {
					reached(o, count, false, out);
				}
			} else if (done) {
				reached(o, o.tiers().size(), false, out);
			} else if (o.single()) {
				reached(o, 0, false, out);
			}
		}
		if (ownSeen && own <= self.tiers().size()) {
			reached(self, own, false, out);
		}
	}

	/** Stores a number of finished tiers. Counters may have passed the tier already, so they only get a lower bound. */
	private static void reached(Objective o, int count, boolean minimum, Reading out) {
		double at = count == 0 ? 0 : o.tiers().get(count - 1).at();
		boolean open = count < o.tiers().size() && (o.type() == Objective.Type.COUNTER || o.type() == Objective.Type.LEVEL);
		if (minimum || open) {
			out.atLeast(o.id(), at);
		} else {
			out.set(o.id(), at);
		}
	}

	/** Works backwards from earned XP when it matches the end of a tier exactly. */
	private static void fromXp(Objective o, int earned, Reading out) {
		int sum = 0;
		int count = 0;
		for (Tier t : o.tiers()) {
			if (sum + t.xp() > earned || t.xp() == 0) {
				break;
			}
			sum += t.xp();
			count++;
		}
		if (sum == earned) {
			reached(o, count, false, out);
		} else if (sum < earned && count == o.tiers().size()) {
			reached(o, count, true, out);
		}
	}

	private static void level(MenuSnapshot menu, Reading out) {
		for (MenuSnapshot.Slot s : menu.slots()) {
			int level = -1;
			int xp = -1;
			for (String l : s.lore()) {
				if (l.startsWith("Your SkyBlock Level: [")) {
					level = (int) Text.numberAfter(l, "[");
				} else if (l.startsWith("Your level: ")) {
					level = (int) Text.numberAfter(l, ":");
				} else if (l.startsWith("You have: ") && l.endsWith("XP")) {
					xp = (int) Text.numberAfter(l, ":");
				} else if (level >= 0 && xp < 0) {
					Matcher m = Pattern.compile("(\\d+)/100 XP").matcher(l);
					xp = m.find() ? Integer.parseInt(m.group(1)) : -1;
				}
			}
			if (level >= 0 && xp >= 0) {
				// "You have" may show the total or only the progress inside the level.
				out.skyblockXp = xp >= level * 100 && level > 0 ? xp : level * 100 + xp;
				return;
			}
		}
	}

	// ---- skills, collections, slayers, bestiary

	private void levels(MenuSnapshot menu, Reading out) {
		for (MenuSnapshot.Slot s : menu.slots()) {
			Names.Leveled n = Names.split(s.name());
			String base = Text.key(n.base()).replaceFirst("^the ", "");
			Objective o = base.equals("catacombs") || base.equals("dungeoneering") ? data.objective("dungeon.catacombs")
					: CLASSES.contains(base) ? data.objective("dungeon.class." + base) : data.objective("skill." + base);
			if (o == null || s.lore().isEmpty()) {
				continue;
			}
			boolean max = s.lore().stream().anyMatch(l -> l.startsWith("Max Skill level reached") || l.startsWith("Max level reached"));
			double percent = percent(s.lore());
			if (n.level() < 0 && Double.isNaN(percent)) {
				continue;
			}
			int level = Math.max(0, n.level());
			out.set(o.id(), max || Double.isNaN(percent) ? level : level + Math.min(0.9999, percent / 100));
		}
	}

	private static double percent(List<String> lore) {
		for (String l : lore) {
			Matcher m = PROGRESS_TO.matcher(l);
			if (m.find()) {
				return Double.parseDouble(m.group(1));
			}
		}
		return Double.NaN;
	}

	private void collections(MenuSnapshot menu, String title, Reading out) {
		boolean boss = title.startsWith("Boss");
		for (MenuSnapshot.Slot s : menu.slots()) {
			Names.Leveled n = Names.split(s.name());
			String[] in = boss ? new String[] {"boss."} : new String[] {"collection."};
			Objective o = names.find(n.base(), in);
			if (o == null) {
				o = names.find(s.name(), in);
			}
			if (o == null) {
				continue;
			}
			double amount = Double.NaN;
			boolean started = false;
			for (String l : s.lore()) {
				Matcher m = TOTAL_COLLECTED.matcher(l);
				if (m.find()) {
					amount = value(m.group(1));
				}
				started |= l.startsWith("Progress to ");
				out.coop |= l.startsWith("Co-op Contributions");
			}
			if (Double.isNaN(amount) && started) {
				double[] r = ratio(s.lore());
				amount = r == null ? Double.NaN : r[0];
			}
			if (!Double.isNaN(amount)) {
				out.set(o.id(), amount);
			} else if (n.level() > 0 && n.level() <= o.tiers().size()) {
				reached(o, n.level(), true, out);
			}
		}
	}

	private void slayers(MenuSnapshot menu, String title, Reading out) {
		for (MenuSnapshot.Slot s : menu.slots()) {
			for (int i = -1; i < s.lore().size(); i++) {
				Matcher m = SLAYER_LEVEL.matcher(i < 0 ? s.name() : s.lore().get(i));
				if (!m.find()) {
					continue;
				}
				Objective o = data.objective("slayer." + m.group(1).toLowerCase(java.util.Locale.ROOT));
				int level = Integer.parseInt(m.group(2));
				double[] curve = o == null ? null : o.curve();
				if (curve == null || level > curve.length) {
					break;
				}
				double[] r = ratio(s.lore());
				// The menu shows total Slayer XP against the total needed for the next level.
				if (r != null && level < curve.length && r[1] == curve[level]) {
					double from = level == 0 ? 0 : curve[level - 1];
					out.set(o.id(), level + Math.clamp((r[0] - from) / (curve[level] - from), 0, 0.9999));
				} else {
					out.set(o.id(), level);
				}
				break;
			}
		}
	}

	private void bestiary(MenuSnapshot menu, String title, Reading out) {
		String area = title.contains("\u279c") ? Text.key(title.substring(title.lastIndexOf('\u279c') + 1)) : "";
		for (MenuSnapshot.Slot s : menu.slots()) {
			double kills = Double.NaN;
			for (String l : s.lore()) {
				Matcher m = KILLS.matcher(l);
				if (m.find()) {
					kills = value(m.group(1));
				}
			}
			if (Double.isNaN(kills)) {
				continue;
			}
			String base = Names.split(s.name()).base();
			Objective found = null;
			int matches = 0;
			for (Objective o : data.in(dev.progressionmaster.data.Category.BESTIARY)) {
				if (Text.key(o.name()).equals(Text.key(base))) {
					String sub = Text.key(o.sub());
					if (!area.isEmpty() && (sub.equals(area) || sub.endsWith(" " + area) || area.endsWith(sub))) {
						found = o;
						matches = 1;
						break;
					}
					found = o;
					matches++;
				}
			}
			if (matches == 1) {
				out.set(found.id(), kills);
			}
		}
	}

	private void minions(MenuSnapshot menu, Reading out) {
		for (MenuSnapshot.Slot s : menu.slots()) {
			String name = s.name();
			Objective o = names.find(name, "minion.");
			if (o == null) {
				o = names.find(name + " Minion", "minion.");
			}
			if (o == null) {
				continue;
			}
			Set<Integer> done = new java.util.TreeSet<>();
			int listed = 0;
			for (String l : s.lore()) {
				Matcher m = MINION_TIER.matcher(l);
				if (m.matches()) {
					listed++;
					int tier = Roman.parse(m.group(2));
					if (m.group(1).equals("\u2714") && tier > 0 && tier <= o.tiers().size()) {
						done.add(tier);
					}
				}
			}
			if (listed > 0) {
				out.tiers.put(o.id(), done);
			}
		}
	}

	// ---- museum, pets, accessories

	private void museum(MenuSnapshot menu, String title, Reading out) {
		if (title.equals("Your Museum")) {
			ownMuseum = true;
			return;
		}
		Matcher m = MUSEUM.matcher(title);
		if (!m.matches()) {
			if (OTHER_MUSEUM.matcher(title).matches()) {
				ownMuseum = false;
			}
			return;
		}
		// Category pages look the same in other players' museums.
		if (!ownMuseum) {
			return;
		}
		for (MenuSnapshot.Slot s : menu.slots()) {
			int row = s.index() / 9;
			int column = s.index() % 9;
			if (row < 1 || row > 4 || column < 1 || column > 7 || s.name().isBlank() || s.item().endsWith("glass_pane")) {
				continue;
			}
			String lore = Text.key(String.join(" ", s.lore()));
			boolean prompt = lore.contains("in your inventory to add it to your museum") || lore.contains("to donate the full set to your museum");
			boolean dye = s.item().endsWith("_dye");
			Boolean donated = s.item().equals("lime_dye") || !dye && !prompt ? Boolean.TRUE : s.item().equals("gray_dye") && prompt ? Boolean.FALSE : null;
			Objective o = donated == null ? null : museumItem(s);
			if (o != null) {
				out.set(o.id(), donated ? 1 : 0);
			}
		}
	}

	private @Nullable Objective museumItem(MenuSnapshot.Slot s) {
		// Donated items keep reforge prefixes and stars, so the item id is the better key.
		if (s.id() != null) {
			List<Objective> l = data.ofItem(s.id()).stream().filter(o -> o.type() == Objective.Type.DONATION).toList();
			if (l.size() == 1) {
				return l.getFirst();
			}
		}
		return names.find(s.name(), "museum.");
	}

	private void pets(MenuSnapshot menu, int pages, int page, Reading out) {
		pets.open(page, pages);
		boolean all = pages != Integer.MAX_VALUE && pets.complete();
		boolean any = false;
		for (MenuSnapshot.Slot s : menu.slots()) {
			Matcher m = PET.matcher(s.name());
			if (s.pet() == null || !m.matches()) {
				continue;
			}
			any = true;
			Objective o = data.objective("pet." + s.pet().type().toLowerCase(java.util.Locale.ROOT));
			int rarity = RARITIES.indexOf(s.pet().rarity());
			if (o == null || rarity < 0) {
				continue;
			}
			double score = rarity + 1;
			boolean top = o.tiers().size() < 2 || score >= o.tiers().get(o.tiers().size() - 2).at();
			int level = (int) value(m.group(1));
			// Only a maxed pet of the best rarity finishes the line; 200 is the cap of the dragon pets.
			if (top && level >= (o.name().matches("(?:Golden|Jade|Rose) Dragon Pet") ? 200 : 100)) {
				score = o.max();
			}
			pets.now.merge(o.id(), score, Math::max);
		}
		Map<String, Double> seen = pets.seen();
		seen.forEach(all ? out::set : out::atLeast);
		if (all && !seen.isEmpty()) {
			for (Objective o : data.in(dev.progressionmaster.data.Category.PETS)) {
				if (o.type() == Objective.Type.PET && !seen.containsKey(o.id())) {
					out.set(o.id(), 0);
				}
			}
		}
	}

	private void accessories(MenuSnapshot menu, int page, int pages, Reading out) {
		accessories.open(page, pages);
		boolean all = accessories.complete();
		for (MenuSnapshot.Slot s : menu.slots()) {
			if (s.id() == null) {
				continue;
			}
			for (Objective o : data.ofItem(s.id())) {
				if (o.id().startsWith("accessory.")) {
					accessories.now.merge(o.id(), o.items().indexOf(s.id()) + 1.0, Math::max);
				}
			}
		}
		Map<String, Double> seen = accessories.seen();
		seen.forEach(all ? out::set : out::atLeast);
		if (all && !seen.isEmpty()) {
			for (Objective o : data.in(dev.progressionmaster.data.Category.ACCESSORIES)) {
				if (o.id().startsWith("accessory.") && !seen.containsKey(o.id())) {
					out.set(o.id(), 0);
				}
			}
		}
	}

	// ---- skill trees, attributes, garden and the rest

	private void balances(MenuSnapshot menu, Reading out) {
		for (MenuSnapshot.Slot s : menu.slots()) {
			for (String l : s.lore()) {
				Matcher m = BALANCE.matcher(l);
				if (m.matches()) {
					out.balances.put(m.group(1), value(m.group(2)));
				}
				m = POWER.matcher(l);
				if (m.matches() && (l.startsWith("Accessory Power") || l.endsWith("Accessory Power"))) {
					out.balances.put("Accessory Power", value(m.group(1)));
				}
			}
		}
	}

	private void tree(MenuSnapshot menu, String perks, String tierObjective, String core, String coreName, Reading out) {
		int unlocked = 0;
		boolean tiersSeen = false;
		for (MenuSnapshot.Slot s : menu.slots()) {
			Names.Leveled n = Names.split(s.name());
			if (n.base().equals("Tier") && n.level() > 0) {
				tiersSeen = true;
				if (s.lore().stream().anyMatch(l -> l.equals("UNLOCKED"))) {
					unlocked = Math.max(unlocked, n.level());
				}
				continue;
			}
			int level = -1;
			for (String l : s.lore()) {
				Matcher m = PERK_LEVEL.matcher(l);
				if (level < 0 && m.matches()) {
					level = Integer.parseInt(m.group(1));
				}
				if (l.equals("Click to unlock!") || l.startsWith("Requires ")) {
					level = 0;
				}
			}
			if (level < 0) {
				continue;
			}
			if (Text.key(s.name()).equals(Text.key(coreName))) {
				out.set(core, Math.min(level, data.objective(core).max()));
			}
			Objective o = names.find(s.name(), perks);
			if (o != null) {
				out.set(o.id(), Math.min(level, o.max()));
			}
		}
		if (tiersSeen && unlocked > 0) {
			// The page may be scrolled, so higher tiers can be out of view.
			out.atLeast(tierObjective, unlocked);
		}
	}

	private void attributes(MenuSnapshot menu, boolean box, Reading out) {
		for (MenuSnapshot.Slot s : menu.slots()) {
			Objective o = null;
			int level = 0;
			if (box) {
				int owned = -1;
				for (String l : s.lore()) {
					Matcher m = OWNED_SHARDS.matcher(l);
					if (m.find()) {
						owned = (int) value(m.group(1));
					}
					m = ATTRIBUTE_LINE.matcher(l);
					if (o == null && m.matches()) {
						Names.Leveled n = Names.split(m.group(1));
						o = attribute(m.group(1), n);
						level = o != null && n.level() > 0 && !Text.key(o.name()).equals(Text.key(m.group(1))) ? n.level() : 0;
					}
				}
				String id = shardByInternal.get(Text.key(s.name().replaceFirst(" Shard$", "")));
				if (owned >= 0 && id != null) {
					out.shards.put(id, owned);
				}
				if (owned < 0) {
					continue;
				}
			} else {
				Names.Leveled n = Names.split(s.name());
				o = attribute(s.name(), n);
				level = o != null && n.level() > 0 && !Text.key(o.name()).equals(Text.key(s.name())) ? n.level() : 0;
			}
			if (o != null && level <= 10) {
				out.set(o.id(), level);
			}
		}
	}

	/** An attribute name may itself end in a numeral, so the full name is tried first. */
	private @Nullable Objective attribute(String full, Names.Leveled n) {
		Objective o = names.find(full, "attribute.");
		return o != null ? o : names.find(n.base(), "attribute.");
	}

	private void essence(MenuSnapshot menu, String title, Reading out) {
		String kind = Text.key(title.replace(" Essence Shop", ""));
		for (MenuSnapshot.Slot s : menu.slots()) {
			Names.Leveled n = Names.split(s.name());
			Objective o = names.find(n.base(), "essence." + kind + ".");
			if (o == null || n.level() > o.tiers().size()) {
				continue;
			}
			boolean unlocked = s.lore().stream().anyMatch(l -> l.equals("UNLOCKED") || l.equals("MAXED OUT!"));
			// The item is named after the tier that is for sale.
			int level = Math.max(1, n.level());
			out.set(o.id(), unlocked ? level : level - 1);
		}
	}

	/** Items named "Wheat 12" or "Wheat XII" where the number is the finished tier. */
	private void named(MenuSnapshot menu, String prefix, String suffix, Reading out) {
		for (MenuSnapshot.Slot s : menu.slots()) {
			Names.Leveled n = Names.split(s.name());
			Objective o = names.find(n.base() + suffix, prefix);
			if (o == null) {
				continue;
			}
			double total = Double.NaN;
			for (String l : s.lore()) {
				if (l.startsWith("Total: ")) {
					total = Text.numberAfter(l, "Total:");
				}
			}
			if (!Double.isNaN(total) && o.type() == Objective.Type.COUNTER) {
				out.set(o.id(), total);
			} else if (n.level() >= 0 && n.level() <= o.tiers().size()) {
				reached(o, n.level(), o.type() == Objective.Type.COUNTER, out);
			}
		}
	}

	private void garden(MenuSnapshot menu, Reading out) {
		for (MenuSnapshot.Slot s : menu.slots()) {
			Names.Leveled n = Names.split(s.name());
			if (n.base().equals("Garden Level") && n.level() >= 0) {
				double percent = percent(s.lore());
				out.set("garden.level", n.level() + (Double.isNaN(percent) ? 0 : Math.min(0.9999, percent / 100)));
			}
		}
	}

	private void contacts(MenuSnapshot menu, Reading out) {
		boolean list = menu.slots().stream().flatMap(s -> s.lore().stream()).anyMatch(l -> CONTACT_COUNT.matcher(l).find());
		if (!list) {
			return;
		}
		for (MenuSnapshot.Slot s : menu.slots()) {
			Objective o = names.find(s.name(), "abiphone.");
			if (o != null) {
				out.set(o.id(), 1);
			}
		}
	}

	private void trophies(MenuSnapshot menu, Reading out) {
		List<String> order = List.of("Bronze", "Silver", "Gold", "Diamond");
		for (MenuSnapshot.Slot s : menu.slots()) {
			Objective o = names.find(s.name(), "fishing.trophy.");
			if (o == null) {
				continue;
			}
			boolean[] have = new boolean[4];
			int lines = 0;
			for (String l : s.lore()) {
				Matcher m = TROPHY.matcher(l);
				if (m.find()) {
					lines++;
					have[order.indexOf(m.group(1))] = m.group(2).equals("\u2714") || !m.group(2).equals("\u2716") && value(m.group(2)) > 0;
				}
			}
			if (lines == 4) {
				Set<Integer> tiers = new java.util.TreeSet<>();
				for (int i = 0; i < 4; i++) {
					if (have[i]) {
						tiers.add(i + 1);
					}
				}
				out.tiers.put(o.id(), tiers);
			}
		}
	}

	/** Whether an item can be worn, held or socketed and is worth remembering. */
	public boolean tracksItem(String id) {
		ItemInfo i = data.item(id);
		return i != null && i.category() != null;
	}
}
