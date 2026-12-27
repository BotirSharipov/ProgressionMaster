package dev.progressionmaster.sync;

import java.io.IOException;

/** A synchronisation problem with a stable code and a message for the player. */
public final class SyncException extends IOException {
	private static final long serialVersionUID = 1L;

	public enum Code {
		DISABLED, INVALID_REQUEST, NOT_FOUND, NO_PROFILES, RATE_LIMITED, NOT_CONFIGURED, UPSTREAM, UNREACHABLE, MALFORMED, CONTEXT_CHANGED
	}

	private final Code code;
	private final long retryAfterMillis;

	public SyncException(Code code, String message) {
		this(code, message, 0);
	}

	public SyncException(Code code, String message, long retryAfterMillis) {
		super(message);
		this.code = code;
		this.retryAfterMillis = retryAfterMillis;
	}

	public Code code() {
		return code;
	}

	public long retryAfterMillis() {
		return retryAfterMillis;
	}
}
