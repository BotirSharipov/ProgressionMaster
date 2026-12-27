package dev.progressionmaster.engine;

public enum State {
	COMPLETED("Completed"), IN_PROGRESS("In progress"), AVAILABLE("Available"), LOCKED("Locked"), UNKNOWN("Not synced"),
	NOT_APPLICABLE("Not on this profile"), EVENT_UNAVAILABLE("Event not running"), UNVERIFIED("Unverified data");

	private final String label;

	State(String label) {
		this.label = label;
	}

	public String label() {
		return label;
	}

	/** The player can work on it right now. */
	public boolean open() {
		return this == IN_PROGRESS || this == AVAILABLE;
	}
}
