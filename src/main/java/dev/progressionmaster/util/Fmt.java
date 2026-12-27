package dev.progressionmaster.util;

import java.util.Locale;

public final class Fmt {
	private Fmt() {
	}

	public static String whole(double v) {
		return v == Math.rint(v) ? String.format(Locale.ROOT, "%,d", (long) v) : String.format(Locale.ROOT, "%,.1f", v);
	}

	/** "950", "12.4k", "3.1M". */
	public static String compact(double v) {
		double a = Math.abs(v);
		if (a < 10_000) {
			return whole(Math.rint(v));
		}
		String[] units = {"k", "M", "B", "T"};
		int u = -1;
		while (a >= 999.5 && u < units.length - 1) {
			a /= 1000;
			v /= 1000;
			u++;
		}
		String s = String.format(Locale.ROOT, a < 100 ? "%.1f" : "%.0f", v);
		return (s.endsWith(".0") ? s.substring(0, s.length() - 2) : s) + units[u];
	}

	public static String percent(double fraction) {
		double p = Math.clamp(fraction, 0, 1) * 100;
		// Never round an unfinished task up to 100%.
		if (p > 99.9 && p < 100) {
			p = 99.9;
		}
		return p == Math.rint(p) ? (int) p + "%" : String.format(Locale.ROOT, "%.1f%%", p);
	}

	public static String duration(double hours) {
		if (hours < 1) {
			return Math.max(1, Math.round(hours * 60)) + " min";
		}
		return hours < 48 ? String.format(Locale.ROOT, "%.1f h", hours) : String.format(Locale.ROOT, "%.0f days", hours / 24);
	}

	public static String ago(long millis) {
		long s = Math.max(0, millis / 1000);
		if (s < 60) {
			return "just now";
		}
		if (s < 3600) {
			return s / 60 + " min ago";
		}
		return s < 86400 ? s / 3600 + " h ago" : s / 86400 + " d ago";
	}
}
