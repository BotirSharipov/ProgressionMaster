package dev.progressionmaster.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Normalises text shown by the game. */
public final class Text {
	private static final Pattern SPACES = Pattern.compile("\\s+");
	private static final Pattern NOT_KEY = Pattern.compile("[^a-z0-9]+");
	private static final Pattern MARKS = Pattern.compile("\\p{M}+");
	private static final Pattern NUMBER = Pattern.compile("-?\\d[\\d,]*(?:\\.\\d+)?[kKmMbB]?");

	private Text() {
	}

	/** Removes formatting codes, resource pack glyphs and surplus whitespace. */
	public static String clean(String raw) {
		StringBuilder out = new StringBuilder(raw.length());
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			if (c == '\u00a7') {
				i++;
			} else if (c < '\ue000' || c > '\uf8ff') {
				out.append(Character.isWhitespace(c) || c == '\u00a0' || c == '\u3000' ? ' ' : c);
			}
		}
		return SPACES.matcher(out).replaceAll(" ").strip();
	}

	/** Lower-case key made of letters and digits, for comparing names. */
	public static String key(String s) {
		String plain = MARKS.matcher(Normalizer.normalize(clean(s), Normalizer.Form.NFD)).replaceAll("");
		return NOT_KEY.matcher(plain.toLowerCase(Locale.ROOT).replace("'", "").replace("\u2019", "")).replaceAll(" ").strip();
	}

	/** Parses "1,234", "202k" or "4.8M"; NaN when the text is not a number. */
	public static double number(String text) {
		String v = text.strip();
		if (v.startsWith("+")) {
			v = v.substring(1);
		}
		if (!NUMBER.matcher(v).matches()) {
			return Double.NaN;
		}
		double scale = switch (Character.toLowerCase(v.charAt(v.length() - 1))) {
			case 'k' -> 1e3;
			case 'm' -> 1e6;
			case 'b' -> 1e9;
			default -> 1;
		};
		return Double.parseDouble((scale == 1 ? v : v.substring(0, v.length() - 1)).replace(",", "")) * scale;
	}

	/** First number after a label, or NaN. */
	public static double numberAfter(String line, String label) {
		int at = line.indexOf(label);
		if (at < 0) {
			return Double.NaN;
		}
		Matcher m = NUMBER.matcher(line);
		return m.find(at + label.length()) ? number(m.group()) : Double.NaN;
	}
}
