package dev.progressionmaster.data;

import org.jspecify.annotations.Nullable;

/**
 * When an event runs on the SkyBlock calendar.
 *
 * @param from      first [month, day], both starting at 1
 * @param to        last [month, day]
 * @param monthly   first and last day of every month
 * @param everyDays repeats every so many SkyBlock days
 * @param perk      mayor or minister perk that enables the event
 * @param extend    perk that makes the event last all year
 * @param manual    the schedule cannot be calculated
 */
public record EventDef(String id, String name, int @Nullable [] from, int @Nullable [] to, int @Nullable [] monthly, int everyDays,
		int offset, boolean always, @Nullable String perk, @Nullable String extend, boolean manual, String cat, String wiki, String tip) {
}
