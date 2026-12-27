package dev.progressionmaster.data;

import java.io.IOException;

public final class DatasetException extends IOException {
	private static final long serialVersionUID = 1L;

	public DatasetException(String message) {
		super(message);
	}

	public DatasetException(String message, Throwable cause) {
		super(message, cause);
	}
}
