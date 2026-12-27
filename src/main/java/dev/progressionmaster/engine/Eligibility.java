package dev.progressionmaster.engine;

/** Whether an objective can be worked on, and what stands in the way when it cannot. */
public enum Eligibility {
	DONE("Completed"), AVAILABLE("Available now"), POTENTIAL("Potentially available"), LOCKED("Locked"), EVENT("Event unavailable"), NEEDS_SYNC("Requires synchronisation"),
	NOT_APPLICABLE("Not applicable"), UNVERIFIED("Unverified");

	private final String label;

	Eligibility(String label) {
		this.label = label;
	}

	public String label() {
		return label;
	}

	public static Eligibility of(Status s) {
		return switch (s.state()) {
			case COMPLETED -> DONE;
			case LOCKED -> LOCKED;
			case EVENT_UNAVAILABLE -> EVENT;
			case NOT_APPLICABLE -> NOT_APPLICABLE;
			case UNVERIFIED -> UNVERIFIED;
			case UNKNOWN -> NEEDS_SYNC;
			// Progress was made, so nothing blocks the start, but a requirement of the next step may be missing.
			case IN_PROGRESS, AVAILABLE -> !s.unsure().isEmpty() ? POTENTIAL : s.objective().verified() ? AVAILABLE : UNVERIFIED;
		};
	}
}
