package dev.progressionmaster.calendar;

import dev.progressionmaster.data.Recurring;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Availability of repeatable tasks. Daily tasks reset at midnight on Hypixel's clock, which is US Eastern Time. */
public final class Resets {
	private static final ZoneId HYPIXEL = ZoneId.of("America/New_York");

	private Resets() {
	}

	public static long startOfDay(long now) {
		return ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), HYPIXEL).with(LocalTime.MIDNIGHT).toInstant().toEpochMilli();
	}

	public static long nextDay(long now) {
		return ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), HYPIXEL).toLocalDate().plusDays(1).atStartOfDay(HYPIXEL).toInstant().toEpochMilli();
	}

	/** Completions that still count in the current period. */
	public static int used(Recurring r, @Nullable List<Long> done, long now) {
		if (done == null) {
			return 0;
		}
		long since = r.daily() ? startOfDay(now) : now - (long) (r.hours() * 3_600_000);
		return (int) done.stream().filter(t -> t >= since && t <= now).count();
	}

	/** When the task can be done again; {@code now} when it is available. */
	public static long availableAt(Recurring r, @Nullable List<Long> done, long now) {
		if (used(r, done, now) < r.count()) {
			return now;
		}
		if (r.daily()) {
			return nextDay(now);
		}
		long oldest = done.stream().filter(t -> t >= now - (long) (r.hours() * 3_600_000)).min(Long::compare).orElse(now);
		return oldest + (long) (r.hours() * 3_600_000);
	}
}
