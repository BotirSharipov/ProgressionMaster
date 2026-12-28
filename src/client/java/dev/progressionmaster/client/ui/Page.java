package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;
import org.jspecify.annotations.Nullable;

/** One page. It draws itself every frame inside the given area. */
interface Page {
	void draw(View v, int x, int y, int w, int h);

	/** The result this page shows; the own one unless the page says otherwise. */
	default @Nullable View view(@Nullable View own) {
		return own;
	}

	/** Whether {@link #draw} copes with a missing result. */
	default boolean drawsWithoutView() {
		return false;
	}

	/** Enter was pressed in a text field. */
	default void submitted(String field) {
		opened();
	}

	/** Called when the page becomes visible. */
	default void opened() {
	}
}
