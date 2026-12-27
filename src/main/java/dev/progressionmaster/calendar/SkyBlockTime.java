package dev.progressionmaster.calendar;

/** A moment on the SkyBlock calendar: 12 months of 31 days, 20 real minutes per day. */
public record SkyBlockTime(int year, int month, int day, int hour) {
	public static final long DAY = 20 * 60_000L;
	public static final long MONTH = 31 * DAY;
	public static final long YEAR = 12 * MONTH;
	private static final String[] SEASONS = {"Spring", "Summer", "Autumn", "Winter"};
	private static final String[] PARTS = {"Early ", "", "Late "};

	/** @param epoch start of year 1 in seconds */
	public static SkyBlockTime at(long millis, long epoch) {
		long t = Math.max(0, millis - epoch * 1000);
		return new SkyBlockTime((int) (t / YEAR) + 1, (int) (t % YEAR / MONTH) + 1, (int) (t % MONTH / DAY) + 1, (int) (t % DAY * 24 / DAY));
	}

	/** Real time at which the given day of a year starts. */
	public static long millis(long epoch, int year, int month, int day) {
		return epoch * 1000 + (year - 1) * YEAR + (month - 1) * MONTH + (day - 1) * DAY;
	}

	public String season() {
		return PARTS[(month - 1) % 3] + SEASONS[(month - 1) / 3];
	}

	@Override
	public String toString() {
		return season() + " " + day + ", Year " + year;
	}
}
