package dev.progressionmaster.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** All game data, immutable after loading. */
public final class Dataset {
	private final Manifest manifest;
	private final Map<String, Objective> objectives;
	private final Map<String, XpTask> tasks;
	private final List<GuideStage> guide;
	private final Map<String, ItemInfo> items;
	private final List<EventDef> events;
	private final long epoch;
	private final List<Recurring> recurring;
	private final Advice advice;
	private final List<SourceInfo> sources;
	private final ShardData shards;
	private final List<LevelReward> levelRewards;
	private final ApiMap api;
	private final UpgradeData upgrades;
	private final Map<Category, List<Objective>> byCategory = new EnumMap<>(Category.class);
	private final Map<String, List<Objective>> byTask = new HashMap<>();
	private final Map<String, List<Objective>> byItem = new HashMap<>();

	public record LevelReward(int level, String text) {
	}

	Dataset(Manifest manifest, List<Objective> objectives, List<XpTask> tasks, List<GuideStage> guide, Map<String, ItemInfo> items,
			List<EventDef> events, long epoch, List<Recurring> recurring, Advice advice, List<SourceInfo> sources, ShardData shards,
			List<LevelReward> levelRewards, ApiMap api, UpgradeData upgrades) {
		this.api = api;
		this.upgrades = upgrades;
		this.manifest = manifest;
		Map<String, Objective> byId = new LinkedHashMap<>();
		for (Category c : Category.values()) {
			byCategory.put(c, new ArrayList<>());
		}
		for (Objective o : objectives) {
			byId.put(o.id(), o);
			byCategory.get(o.category()).add(o);
			if (o.task() != null) {
				byTask.computeIfAbsent(o.task(), k -> new ArrayList<>()).add(o);
			}
			for (String item : o.items()) {
				byItem.computeIfAbsent(item, k -> new ArrayList<>()).add(o);
			}
		}
		this.objectives = Collections.unmodifiableMap(byId);
		Map<String, XpTask> t = new LinkedHashMap<>();
		tasks.forEach(x -> t.put(x.id(), x));
		this.tasks = Collections.unmodifiableMap(t);
		this.guide = List.copyOf(guide);
		this.items = Collections.unmodifiableMap(items);
		this.events = List.copyOf(events);
		this.epoch = epoch;
		this.recurring = List.copyOf(recurring);
		this.advice = advice;
		this.sources = List.copyOf(sources);
		this.shards = shards;
		this.levelRewards = List.copyOf(levelRewards);
	}

	public Manifest manifest() {
		return manifest;
	}

	public Map<String, Objective> objectives() {
		return objectives;
	}

	public @Nullable Objective objective(String id) {
		return objectives.get(id);
	}

	public List<Objective> in(Category category) {
		return byCategory.get(category);
	}

	public List<Objective> ofTask(String task) {
		return byTask.getOrDefault(task, List.of());
	}

	/** Objectives that an item id counts for. */
	public List<Objective> ofItem(String item) {
		return byItem.getOrDefault(item, List.of());
	}

	public Map<String, XpTask> tasks() {
		return tasks;
	}

	public List<GuideStage> guide() {
		return guide;
	}

	public Map<String, ItemInfo> items() {
		return items;
	}

	public @Nullable ItemInfo item(String id) {
		return items.get(id);
	}

	public String itemName(String id) {
		ItemInfo i = items.get(id);
		if (i != null) {
			return i.name();
		}
		if (id.startsWith("ENCHANTMENT_")) {
			String s = id.substring(12).replace("ULTIMATE_", "").replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
			return Character.toUpperCase(s.charAt(0)) + s.substring(1) + " book";
		}
		if (id.startsWith("ESSENCE_")) {
			String s = id.substring(8).toLowerCase(java.util.Locale.ROOT);
			return Character.toUpperCase(s.charAt(0)) + s.substring(1) + " Essence";
		}
		StringBuilder out = new StringBuilder();
		for (String w : id.toLowerCase(java.util.Locale.ROOT).split("[_;:-]+")) {
			if (!w.isEmpty()) {
				out.append(out.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
			}
		}
		return out.toString();
	}

	public List<EventDef> events() {
		return events;
	}

	/** Unix time in seconds at which SkyBlock year 1 began. */
	public long epoch() {
		return epoch;
	}

	public List<Recurring> recurring() {
		return recurring;
	}

	public Advice advice() {
		return advice;
	}

	public List<SourceInfo> sources() {
		return sources;
	}

	public ShardData shards() {
		return shards;
	}

	public UpgradeData upgrades() {
		return upgrades;
	}

	public ApiMap api() {
		return api;
	}

	public List<LevelReward> levelRewards() {
		return levelRewards;
	}
}
