package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.View;

/** One page. It draws itself every frame inside the given area. */
interface Page {
	void draw(View v, int x, int y, int w, int h);

	/** Called when the page becomes visible. */
	default void opened() {
	}
}
