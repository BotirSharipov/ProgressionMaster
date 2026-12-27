package dev.progressionmaster.search;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.data.ItemInfo;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/** Finds objectives and items by name, alias, SkyBlock id or section. */
public final class SearchIndex {
	/** Exactly one of the two is set. */
	public record Hit(@Nullable Objective objective, @Nullable ItemInfo item) {
	}

	private record Entry(String name, String extra, String text, Hit hit) {
	}

	private final List<Entry> entries = new ArrayList<>();

	public SearchIndex(Dataset data) {
		for (Objective o : data.objectives().values()) {
			StringBuilder extra = new StringBuilder(o.id().toLowerCase(Locale.ROOT)).append(' ').append(Text.key(o.category().label() + " " + o.sub()));
			o.aliases().forEach(a -> extra.append(' ').append(Text.key(a)));
			for (String i : o.items()) {
				extra.append(' ').append(i.toLowerCase(Locale.ROOT)).append(' ').append(Text.key(data.itemName(i)));
			}
			if (o.wiki() != null) {
				extra.append(' ').append(Text.key(o.wiki()));
			}
			// Instructions mention many other things, so a match there counts least.
			entries.add(new Entry(Text.key(o.name()), extra.toString(), Text.key(String.join(" ", o.how())), new Hit(o, null)));
		}
		for (ItemInfo i : data.items().values()) {
			// Items that already are an objective would only repeat it.
			if (i.category() != null && !i.category().equals("ACCESSORY") && data.ofItem(i.id()).isEmpty()) {
				entries.add(new Entry(Text.key(i.name()), i.id().toLowerCase(Locale.ROOT), "", new Hit(null, i)));
			}
		}
	}

	public List<Hit> find(String query, int limit) {
		String raw = query.strip().toLowerCase(Locale.ROOT);
		String[] words = Text.key(query).split(" ");
		if (raw.isEmpty() || words[0].isEmpty()) {
			return List.of();
		}
		record Scored(Entry e, int score) {
		}
		List<Scored> found = new ArrayList<>();
		String whole = String.join(" ", words);
		for (Entry e : entries) {
			int score = 0;
			boolean all = true;
			for (String w : words) {
				int at = e.name.indexOf(w);
				if (at >= 0) {
					score += at == 0 || e.name.charAt(at - 1) == ' ' ? 30 : 12;
				} else if (e.extra.contains(w)) {
					score += 4;
				} else if (w.length() > 2 && e.text.contains(w)) {
					score -= 2;
				} else {
					all = false;
					break;
				}
			}
			if (!all && !e.extra.contains(raw)) {
				continue;
			}
			if (e.name.equals(whole)) {
				score += 100;
			} else if (e.name.startsWith(whole)) {
				score += 40;
			}
			score -= Math.min(10, e.name.length() / 6);
			found.add(new Scored(e, score));
		}
		found.sort(Comparator.comparingInt(Scored::score).reversed().thenComparing(s -> s.e.name));
		return found.stream().limit(limit).map(s -> s.e.hit).toList();
	}
}
