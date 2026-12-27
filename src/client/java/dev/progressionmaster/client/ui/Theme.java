package dev.progressionmaster.client.ui;

import dev.progressionmaster.engine.State;

/** Colours of the interface. Accents come from the category on screen; everything else stays neutral. */
final class Theme {
	static final int BACKDROP = 0xF50B0D11;
	static final int BASE = 0xFF12151A;
	static final int PANEL = 0xFF191D24;
	static final int RAISED = 0xFF222731;
	static final int HOVER = 0xFF2B323E;
	static final int WELL = 0xFF0D0F13;
	static final int LINE = 0xFF2A303B;
	static final int TEXT = 0xFFE9ECF1;
	static final int MUTED = 0xFFA4ADBC;
	static final int FAINT = 0xFF727C8C;
	static final int ACCENT = 0xFF7FD8B4;
	static final int DONE = 0xFF6CCB8F;
	static final int WARN = 0xFFE8B45A;
	static final int BAD = 0xFFE2806C;

	private Theme() {
	}

	static int mix(int a, int b, double t) {
		t = Math.clamp(t, 0, 1);
		int out = 0;
		for (int shift = 0; shift < 32; shift += 8) {
			int x = a >>> shift & 0xFF;
			int y = b >>> shift & 0xFF;
			out |= (int) Math.round(x + (y - x) * t) << shift;
		}
		return out;
	}

	static int alpha(int color, double alpha) {
		return (int) Math.round((color >>> 24) * Math.clamp(alpha, 0, 1)) << 24 | color & 0xFFFFFF;
	}

	static int state(State s, int accent) {
		return switch (s) {
			case COMPLETED -> DONE;
			case IN_PROGRESS -> accent;
			case AVAILABLE -> TEXT;
			case LOCKED -> BAD;
			case EVENT_UNAVAILABLE -> WARN;
			case UNKNOWN, UNVERIFIED -> FAINT;
			case NOT_APPLICABLE -> LINE;
		};
	}

	static int rarity(String rarity) {
		return switch (rarity) {
			case "UNCOMMON" -> 0xFF7BE07B;
			case "RARE" -> 0xFF7A9BFF;
			case "EPIC" -> 0xFFC77DFF;
			case "LEGENDARY" -> 0xFFFFC04D;
			case "MYTHIC" -> 0xFFFF8AE2;
			case "DIVINE" -> 0xFF7DEBFF;
			case "SPECIAL", "VERY_SPECIAL", "SUPREME", "ULTIMATE" -> 0xFFFF7A7A;
			default -> TEXT;
		};
	}
}
