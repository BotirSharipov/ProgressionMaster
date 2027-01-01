package dev.progressionmaster.track;

import dev.progressionmaster.data.Category;
import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.util.Roman;
import dev.progressionmaster.util.Text;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Reads chat, the action bar, the tab list and the sidebar. Chat patterns match whole lines from their first character,
 * so another player quoting a message cannot trigger them.
 */
public final class TextParser {
	private static final Pattern PROFILE = Pattern.compile("^(?:You are playing on profile|Your profile was changed to): ([A-Za-z]+)( \\(Co-op\\))?$");
	private static final Pattern PROFILE_ID = Pattern.compile("^Profile ID: ([0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12})$");
	private static final Pattern SKILL = Pattern.compile("^(SKILL|DUNGEON|COLLECTION|BESTIARY|GARDEN) (?:LEVEL UP|MILESTONE)? ?(.+?) (?:(\\w+) ?\u279c ?)?([IVXLC]+|\\d+)$");
	/** Family line of a Bestiary message, for example "Zealot XI\u27a1XII". */
	private static final Pattern FAMILY = Pattern.compile("^(.+?) (?:\\w+ ?[\u279c\u27a1] ?)?([IVXLC]+|\\d+)$");
	/** A Bestiary message that never ended is given up after this many lines. */
	private static final int BLOCK = 15;
	private static final Pattern SLAYER = Pattern.compile("^LVL UP! ?\\W? ?(\\w+) Slayer LVL (\\d+)!?$");
	private static final Pattern LEVEL_UP = Pattern.compile("^SKYBLOCK LEVEL UP(?:! | )(?:Level )?(?:\\d+ ?\u279c ?)?(\\d+)$");
	private static final Pattern DONATED = Pattern.compile("^You donated your (.+) to the Museum!$");
	private static final Pattern TROPHY = Pattern.compile("^TROPHY FISH! You caught (?:an? )?(.+) (BRONZE|SILVER|GOLD|DIAMOND)!$");
	private static final Pattern XP_GAIN = Pattern.compile("\\+(\\d+) SkyBlock XP \\(([^()]+)\\) \\((\\d+)/100\\)");
	private static final Pattern TAB_PROFILE = Pattern.compile("^Profile: ([A-Za-z]+)(.*)$");
	/** Profile names are capitalised, so a capital at the end instead of the start means the name is reversed. */
	private static final Pattern TAB_MIRRORED = Pattern.compile("^Profile: [a-z][A-Za-z]*[A-Z](?![A-Za-z]).*$");
	private static final Pattern TAB_AREA = Pattern.compile("^(?:Area|Dungeon): (.+)$");
	private static final Pattern TAB_LEVEL = Pattern.compile("^SB Level: \\[(\\d+)] (\\d+)/100 XP$");
	private static final Pattern TAB_SKILL = Pattern.compile("^(\\w+) (\\d+): ([\\d.]+)%$");
	private static final Pattern TAB_GARDEN = Pattern.compile("^Garden Level: ([IVX]+|\\d+)(?: .*)?$");
	private static final List<String> RARITIES = List.of("BRONZE", "SILVER", "GOLD", "DIAMOND");

	private final Dataset data;
	private final Names names;
	/** Island from the tab list, which tells apart families that share a name. */
	private String island = "";
	/** Lines left in which the family of a Bestiary message may follow its title. */
	private int bestiaryLines;

	public TextParser(Dataset data) {
		this.data = data;
		names = new Names(data);
	}

	public Reading chat(String message) {
		Reading out = new Reading();
		for (String raw : message.split("\n")) {
			line(Text.clean(raw), out);
		}
		return out;
	}

	private void line(String s, Reading out) {
		if (s.equals("BESTIARY")) {
			bestiaryLines = BLOCK;
			return;
		}
		if (bestiaryLines > 0) {
			bestiaryLines = s.startsWith("\u25ac") ? 0 : bestiaryLines - 1;
			Matcher f = FAMILY.matcher(s);
			if (f.matches() && family(f.group(1)) != null) {
				bestiaryLines = 0;
				levelUp("BESTIARY", f.group(1), Roman.parse(f.group(2)), out);
				return;
			}
		}
		Matcher m = PROFILE.matcher(s);
		if (m.matches()) {
			out.profile = m.group(1);
			out.coop = m.group(2) != null;
			return;
		}
		m = PROFILE_ID.matcher(s);
		if (m.matches()) {
			out.profileId = m.group(1);
			return;
		}
		m = LEVEL_UP.matcher(s);
		if (m.matches()) {
			out.skyblockXp = Integer.parseInt(m.group(1)) * 100;
			return;
		}
		m = SLAYER.matcher(s);
		if (m.matches()) {
			Objective o = data.objective("slayer." + m.group(1).toLowerCase(Locale.ROOT));
			if (o != null) {
				out.atLeast(o.id(), Integer.parseInt(m.group(2)));
			}
			return;
		}
		m = DONATED.matcher(s);
		if (m.matches()) {
			Objective o = names.find(m.group(1), "museum.");
			if (o != null) {
				out.set(o.id(), 1);
			}
			return;
		}
		m = TROPHY.matcher(s);
		if (m.matches()) {
			Objective o = names.find(m.group(1), "fishing.trophy.");
			if (o != null) {
				out.tiers.put(o.id(), java.util.Set.of(-(RARITIES.indexOf(m.group(2)) + 1)));
			}
			return;
		}
		m = SKILL.matcher(s);
		if (m.matches()) {
			levelUp(m.group(1), m.group(2).strip(), Roman.parse(m.group(4)), out);
		}
	}

	private void levelUp(String kind, String name, int level, Reading out) {
		if (level < 1) {
			return;
		}
		Objective o = switch (kind) {
			case "SKILL" -> data.objective("skill." + Text.key(name));
			case "DUNGEON" -> Text.key(name).endsWith("catacombs") ? data.objective("dungeon.catacombs") : data.objective("dungeon.class." + Text.key(name));
			case "COLLECTION" -> names.find(name, "collection.", "boss.");
			case "BESTIARY" -> family(name);
			case "GARDEN" -> names.find(name + " milestone", "garden.milestone.");
			default -> null;
		};
		if (o != null && level <= o.tiers().size()) {
			out.atLeast(o.id(), o.tiers().get(level - 1).at());
		}
	}

	private @Nullable Objective family(String name) {
		Objective only = names.find(name, "bestiary.");
		if (only != null || island.isEmpty()) {
			return only;
		}
		return data.in(Category.BESTIARY).stream().filter(o -> Text.key(o.name()).equals(Text.key(name)) && Text.key(o.sub()).equals(island)).findFirst().orElse(null);
	}

	/** Action bar text such as "+5 SkyBlock XP (Combat Level) (45/100)". */
	public Reading actionBar(String text) {
		Reading out = new Reading();
		Matcher m = XP_GAIN.matcher(Text.clean(text));
		if (m.find()) {
			out.gainedXp = Integer.parseInt(m.group(1));
			out.levelXp = Integer.parseInt(m.group(3));
		}
		return out;
	}

	/** Whether this is the tab list of the Rift, which prints the profile name backwards: "iwiK" instead of "Kiwi". */
	public static boolean mirrored(List<String> lines) {
		return lines.stream().anyMatch(l -> TAB_MIRRORED.matcher(Text.clean(l)).matches());
	}

	/** One line of the tab list. The Rift prints names backwards there, so callers skip it while in the Rift. */
	public void tab(String raw, Reading out) {
		String s = Text.clean(raw);
		Matcher m = TAB_PROFILE.matcher(s);
		if (m.matches()) {
			out.profile = m.group(1);
			out.mode = mode(m.group(2));
			return;
		}
		m = TAB_AREA.matcher(s);
		if (m.matches()) {
			area(m.group(1), out);
			return;
		}
		m = TAB_LEVEL.matcher(s);
		if (m.matches()) {
			out.skyblockXp = Integer.parseInt(m.group(1)) * 100 + Integer.parseInt(m.group(2));
			return;
		}
		m = TAB_GARDEN.matcher(s);
		if (m.matches()) {
			out.atLeast("garden.level", Math.min(15, Roman.parse(m.group(1))));
			return;
		}
		m = TAB_SKILL.matcher(s);
		if (m.matches()) {
			Objective o = data.objective("skill." + m.group(1).toLowerCase(Locale.ROOT));
			int level = Integer.parseInt(m.group(2));
			if (o != null && level <= o.max()) {
				out.set(o.id(), Math.min(o.max(), level + Math.min(0.9999, Double.parseDouble(m.group(3)) / 100)));
			}
		}
	}

	/** Profile symbols: recycling arrows for Ironman, a circled B for Bingo and a sun for Stranded. */
	public static GameMode mode(String s) {
		return s.contains("\u2672") ? GameMode.IRONMAN : s.contains("\u24b7") ? GameMode.BINGO : s.contains("\u2600") ? GameMode.STRANDED : GameMode.CLASSIC;
	}

	private void area(String name, Reading out) {
		island = Text.key(name).replaceFirst("^the catacombs", "catacombs");
		Objective o = names.find(name, "area.");
		if (o != null) {
			out.set(o.id(), 1);
		} else if (Text.key(name).equals("the farming islands")) {
			out.set("area.the_barn", 1);
		}
	}
}
