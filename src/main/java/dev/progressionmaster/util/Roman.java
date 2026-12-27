package dev.progressionmaster.util;

public final class Roman {
	private static final int[] VALUES = {100, 90, 50, 40, 10, 9, 5, 4, 1};
	private static final String[] SYMBOLS = {"C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};

	private Roman() {
	}

	public static String of(int n) {
		if (n <= 0 || n >= 400) {
			return Integer.toString(n);
		}
		StringBuilder s = new StringBuilder();
		for (int i = 0; i < VALUES.length; i++) {
			while (n >= VALUES[i]) {
				s.append(SYMBOLS[i]);
				n -= VALUES[i];
			}
		}
		return s.toString();
	}

	/** Reads a canonical numeral or a plain number; -1 for anything else. */
	public static int parse(String s) {
		if (s.isEmpty() || s.length() > 9) {
			return -1;
		}
		if (s.chars().allMatch(c -> c >= '0' && c <= '9')) {
			return Integer.parseInt(s);
		}
		int total = 0;
		int at = 0;
		for (int i = 0; i < VALUES.length; i++) {
			while (s.startsWith(SYMBOLS[i], at)) {
				total += VALUES[i];
				at += SYMBOLS[i].length();
			}
		}
		return at == s.length() && of(total).equals(s) ? total : -1;
	}
}
