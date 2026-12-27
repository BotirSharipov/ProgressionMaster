package dev.progressionmaster.profile;

/** How a value became known, strongest first. */
public enum Origin {
	API("Imported from Hypixel's API", 3), MENU("Read from a menu", 3), CHAT("Read from chat", 3), DISPLAY("Read from the tab list or sidebar", 3), ITEMS("Seen in your items", 2),
	IMPORT("Imported", 2), MANUAL("Entered by you", 2), DERIVED("Worked out from other progress", 1);

	private final String label;
	private final int confidence;

	Origin(String label, int confidence) {
		this.label = label;
		this.confidence = confidence;
	}

	public String label() {
		return label;
	}

	public String confidence() {
		return switch (confidence) {
			case 3 -> "High";
			case 2 -> "Medium";
			default -> "Low";
		};
	}

	public boolean automatic() {
		return this != MANUAL && this != IMPORT;
	}
}
