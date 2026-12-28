package dev.progressionmaster.sync;

import dev.progressionmaster.data.Dataset;
import dev.progressionmaster.profile.Origin;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.profile.ProfileManager;
import dev.progressionmaster.profile.Tracked;
import dev.progressionmaster.track.Reading;
import dev.progressionmaster.track.Tracker;
import java.util.HashSet;
import java.util.Set;

/** Stores a finished import. Runs on the thread that owns the profile and creates no milestones or session progress. */
public final class ProfileImport {
	private ProfileImport() {
	}

	/** Profile of someone else, built from nothing but the answer. It is never stored. */
	static ProfileData detached(Dataset data, ProfilePayload payload, ProgressionDataMapper.Result result, long now) {
		ProfileData p = new ProfileData();
		p.name = payload.profile().name();
		p.profileId = payload.profile().id();
		if (payload.profile().mode() != null) {
			p.mode = payload.profile().mode();
			p.modeConfirmed = true;
		}
		long at = Math.min(payload.fetchedAt(), now);
		Tracker tracker = new Tracker(data);
		tracker.apply(p, result.reading(), Origin.API, at);
		tracker.gear(p, result.gear(), at);
		p.sync = result.report();
		return p;
	}

	public static SyncReport apply(ProfileManager profiles, Tracker tracker, ProfilePayload payload, ProgressionDataMapper.Result result, long now) {
		long before = profiles.context().generation();
		Reading r = result.reading();
		ProfileData p = profiles.forImport(payload.profile().id(), payload.profile().name(), r.skyblockXp);
		if (profiles.context().generation() != before) {
			tracker.resetSession();
		}
		// A server clock that runs ahead must not make an import look newer than what happens next in game.
		long at = Math.min(payload.fetchedAt(), now);
		if (payload.profile().mode() != null) {
			p.mode = payload.profile().mode();
			p.modeConfirmed = true;
		}
		Set<String> ids = new HashSet<>(r.tiers.keySet());
		r.values.forEach(v -> ids.add(v.objective()));
		var old = new java.util.HashMap<String, Tracked>();
		var extra = new java.util.HashMap<String, Set<Integer>>();
		for (String id : ids) {
			old.put(id, p.value(id));
			extra.put(id, p.extraTiers.getOrDefault(id, Set.of()));
		}
		if (p.skyblockXp < 0 && r.skyblockXp >= 0) {
			// Earlier days only held what was known then, so comparing them with the real total would look like a gain.
			p.history.clear();
		}
		tracker.takeConflicts();
		tracker.apply(p, r, Origin.API, at);
		tracker.gear(p, result.gear(), at);
		SyncReport report = result.report();
		report.at = now;
		report.conflicts.addAll(tracker.takeConflicts());
		report.updated = (int) ids.stream().filter(id -> {
			Tracked a = old.get(id);
			Tracked b = p.value(id);
			return b != null && (a == null || a.value() != b.value()) || !extra.get(id).equals(p.extraTiers.getOrDefault(id, Set.of()));
		}).count();
		p.sync = report;
		profiles.save();
		return report;
	}
}
