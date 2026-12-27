package dev.progressionmaster.profile;

import org.jspecify.annotations.Nullable;

/**
 * Identifies which profile was active at a moment. Background results and network answers carry the context they were
 * started in and are dropped when it no longer matches.
 *
 * @param generation increases with every switch, so returning to a profile does not revive old results
 */
public record ProfileContext(String account, String key, @Nullable String profileId, long generation) {
}
