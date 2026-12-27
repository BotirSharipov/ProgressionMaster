package dev.progressionmaster.calendar;

import dev.progressionmaster.data.EventDef;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Works out which events are running. Events that depend on the mayor stay unknown until the mayor is known. */
public final class EventClock {
	public enum Phase {
		ACTIVE, UPCOMING, INACTIVE, UNKNOWN
	}

	/** @param from start in epoch milliseconds, or 0 when it cannot be calculated; {@code to} likewise */
	public record Window(EventDef event, Phase phase, long from, long to) {
		public boolean active() {
			return phase == Phase.ACTIVE;
		}
	}

	private EventClock() {
	}

	/** @param perks active mayor and minister perk names, or null while unknown */
	public static Map<String, Window> at(Collection<EventDef> events, long epoch, long now, @Nullable Set<String> perks) {
		Map<String, Window> out = new LinkedHashMap<>();
		for (EventDef e : events) {
			out.put(e.id(), window(e, epoch, now, perks));
		}
		return out;
	}

	static Window window(EventDef e, long epoch, long now, @Nullable Set<String> perks) {
		if (e.manual()) {
			return new Window(e, Phase.UNKNOWN, 0, 0);
		}
		if (e.perk() != null) {
			if (perks == null) {
				return new Window(e, Phase.UNKNOWN, 0, 0);
			}
			if (!perks.contains(e.perk())) {
				return new Window(e, Phase.INACTIVE, 0, 0);
			}
		}
		if (e.always() || e.extend() != null && perks != null && perks.contains(e.extend())) {
			return new Window(e, Phase.ACTIVE, now, 0);
		}
		SkyBlockTime t = SkyBlockTime.at(now, epoch);
		if (e.monthly() != null) {
			long month = SkyBlockTime.millis(epoch, t.year(), t.month(), 1);
			return next(e, now, month + (e.monthly()[0] - 1) * SkyBlockTime.DAY, month + e.monthly()[1] * SkyBlockTime.DAY, SkyBlockTime.MONTH);
		}
		if (e.everyDays() > 0) {
			// Contests start 15 real minutes past the hour and last 20 minutes, which is one SkyBlock day.
			long cycle = e.everyDays() * SkyBlockTime.DAY;
			long base = epoch * 1000 + e.offset() * SkyBlockTime.DAY;
			long from = base + Math.floorDiv(now - base, cycle) * cycle;
			return next(e, now, from, from + SkyBlockTime.DAY, cycle);
		}
		if (e.from() == null || e.to() == null) {
			return new Window(e, Phase.UNKNOWN, 0, 0);
		}
		return next(e, now, SkyBlockTime.millis(epoch, t.year(), e.from()[0], e.from()[1]),
				SkyBlockTime.millis(epoch, t.year(), e.to()[0], e.to()[1]) + SkyBlockTime.DAY, SkyBlockTime.YEAR);
	}

	private static Window next(EventDef e, long now, long from, long to, long period) {
		if (now >= to) {
			from += period;
			to += period;
		}
		return new Window(e, now >= from ? Phase.ACTIVE : Phase.UPCOMING, from, to);
	}

	public static Map<String, Window> none(Collection<EventDef> events) {
		Map<String, Window> out = new HashMap<>();
		events.forEach(e -> out.put(e.id(), new Window(e, Phase.UNKNOWN, 0, 0)));
		return out;
	}
}
