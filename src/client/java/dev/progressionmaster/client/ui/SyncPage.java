package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.App;
import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.engine.State;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.sync.MenuChecklist;
import dev.progressionmaster.sync.ProfileSyncService;
import dev.progressionmaster.sync.SyncException;
import dev.progressionmaster.sync.SyncReport;
import dev.progressionmaster.util.Fmt;
import java.util.List;
import java.util.Map;

/** Setup guide on the first start, afterwards the place to see and refresh what the mod knows. */
final class SyncPage implements Page {
	private static final int MAX_CONFLICTS = 12;
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private List<MenuChecklist.Entry> menus = List.of();
	private int revision = -1;

	SyncPage(MainScreen screen) {
		this.screen = screen;
		screen.field("backend", "Import address", "https://...", 200, s -> {
		});
	}

	@Override
	public void opened() {
		screen.setField("backend", screen.app.config().syncUrl);
	}

	/** One line about the import for the dashboard and commands. */
	static String status(App app) {
		SyncReport r = app.profile().sync;
		ProfileSyncService.Phase p = app.sync.phase();
		return switch (p) {
			case FINDING_PROFILE -> "Looking up your profiles...";
			case DOWNLOADING -> "Downloading your profile...";
			case READING -> "Reading your profile...";
			case FAILED -> app.sync.error() == null ? "The import failed" : app.sync.error().getMessage();
			case IDLE, DONE -> r != null ? "Imported " + Fmt.ago(System.currentTimeMillis() - r.fetchedAt) + (r.cached ? ", from cache" : "") + ": " + Fmt.whole(r.objectives) + " objectives"
					: app.config().syncUrl.isBlank() ? "Reading progress from the menus you open" : "Ready to import your profile";
		};
	}

	/** Starts an import or explains why it cannot start. */
	static void start(MainScreen screen) {
		if (screen.app.config().syncUrl.isBlank()) {
			screen.show(PageId.SYNC);
			return;
		}
		SyncException e = screen.app.syncNow();
		if (e != null) {
			screen.notice(e.getMessage() + (e.retryAfterMillis() > 0 ? " Try again in " + Fmt.duration(e.retryAfterMillis() / 3.6e6) + "." : ""));
		}
	}

	@Override
	public void draw(View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		if (revision != v.revision) {
			revision = v.revision;
			menus = MenuChecklist.of(v.progress);
		}
		screen.scrollArea(scroll, x, y, w, h);
		int top = ui.beginScroll(scroll, x, y, w, h);
		w -= 5;
		int cy = top;
		if (!screen.app.config().setupDone) {
			cy = welcome(x, cy, w);
		}
		boolean wide = w >= 400;
		int left = wide ? (w - 8) / 2 : w;
		int a = automatic(x, profile(x, cy, left), left);
		a = report(x, conflicts(v, x, a, left), left);
		int bx = wide ? x + left + 8 : x;
		int b = checklist(bx, wide ? cy : a, wide ? w - left - 8 : w);
		b = diagnostics(bx, b, wide ? w - left - 8 : w);
		ui.endScroll(scroll, x, y, w + 5, h, Math.max(a, b) - top + 4);
	}

	private int welcome(int x, int y, int w) {
		Ui ui = screen.ui;
		int end = ui.wrap("Welcome. ProgressionMaster needs to know your progress once. Join SkyBlock so your profile is recognised, then open the menus listed here. An import can do most of that for you if you have an import address.", x + 10, y + 9, w - 130, Theme.TEXT);
		ui.button("setup:done", "Open dashboard", x + w - 112, y + 9, 102, 16, true, "You can come back with /pm sync", () -> {
			screen.app.config().setupDone = true;
			screen.app.saveConfig();
			screen.show(PageId.OVERVIEW);
		});
		int h = Math.max(34, end - y + 6);
		ui.frame(x, y, w, h, Theme.ACCENT);
		return y + h + 7;
	}

	private int title(String s, int x, int y) {
		screen.ui.text(s, x + 1, y + 2, Theme.TEXT);
		return y + 14;
	}

	private int profile(int x, int y, int w) {
		Ui ui = screen.ui;
		ProfileData p = screen.app.profile();
		y = title("Profile", x, y);
		ui.card(x, y, w, 30);
		boolean has = screen.app.profiles.hasProfile();
		ui.mark(has ? State.COMPLETED : State.UNKNOWN, x + 9, y + 7, Theme.ACCENT);
		ui.text(has ? p.name + ", " + p.mode.label() + (p.coop ? ", co-op" : "") : "No profile yet", x + 20, y + 5, Theme.TEXT);
		ui.text(ui.fit(!has ? "Join SkyBlock so it is recognised" : screen.app.profiles.tracking() ? "Confirmed by the server" : "Shown from saved data. Join SkyBlock to continue reading.", w - 28), x + 20, y + 16, Theme.MUTED);
		return y + 37;
	}

	private int automatic(int x, int y, int w) {
		Ui ui = screen.ui;
		App app = screen.app;
		boolean on = !app.config().syncUrl.isBlank();
		y = title("Automatic import", x, y);
		int start = y;
		y += 8;
		boolean failed = app.sync.phase() == ProfileSyncService.Phase.FAILED;
		y = ui.wrap(on || app.profile().sync != null ? status(app) : "Off. An import reads your profile through a small ProgressionMaster service. No public one exists yet, but you can run your own. Everything else works without it.", x + 9, y, w - 18, failed ? Theme.WARN : Theme.MUTED) + 4;
		if (on) {
			long wait = app.sync.nextAt() - System.currentTimeMillis();
			String label = app.sync.running() ? "Working..." : wait > 0 ? "Again in " + Fmt.duration(wait / 3.6e6) : app.profile().sync == null ? "Import profile" : "Import again";
			ui.button("sync:now", label, x + 9, y, w - 18, 16, !app.sync.running() && wait <= 0, "Sends your Minecraft account id and profile id to the address below", () -> start(screen));
			y += 21;
		}
		screen.drawField("backend", x + 9, y, w - 62);
		ui.button("sync:url", "Save", x + w - 49, y, 40, 14, false, "New profiles are imported once by themselves; see Settings. Leave the field empty to turn the import off", () -> {
			String url = screen.fieldText("backend").strip();
			if (!url.isEmpty() && ProfileSyncService.base(url) == null) {
				screen.notice("The address must start with https://");
				return;
			}
			app.config().syncUrl = url;
			app.saveConfig();
			screen.notice(url.isEmpty() ? "Import turned off" : "Import address saved");
		});
		y += 20;
		ui.frame(x, start, w, y - start, Theme.LINE);
		return y + 7;
	}

	private int conflicts(View v, int x, int y, int w) {
		SyncReport r = screen.app.profile().sync;
		if (r == null || r.conflicts.isEmpty()) {
			return y;
		}
		Ui ui = screen.ui;
		y = title("Differences to check (" + r.conflicts.size() + ")", x, y);
		for (SyncReport.Conflict c : List.copyOf(r.conflicts.subList(0, Math.min(MAX_CONFLICTS, r.conflicts.size())))) {
			Objective o = screen.app.data.objective(c.objective());
			if (o == null) {
				continue;
			}
			ui.panel(x, y, w, 25, Theme.PANEL);
			ui.text(ui.fit(o.name(), w - 100), x + 8, y + 4, Theme.TEXT);
			ui.text(ui.fit("Kept " + Fmt.whole(c.kept()) + ", the import says " + Fmt.whole(c.other()), w - 100), x + 8, y + 14, Theme.MUTED);
			ui.button("keep:" + o.id(), "Keep", x + w - 89, y + 5, 36, 14, false, c.keptFrom(), () -> screen.app.resolve(c, false));
			ui.button("take:" + o.id(), "Use import", x + w - 50, y + 5, 45, 14, false, null, () -> screen.app.resolve(c, true));
			y += 28;
		}
		if (r.conflicts.size() > MAX_CONFLICTS) {
			ui.text("... and " + (r.conflicts.size() - MAX_CONFLICTS) + " more", x + 8, y, Theme.FAINT);
			y += 12;
		}
		return y + 5;
	}

	private int report(int x, int y, int w) {
		SyncReport r = screen.app.profile().sync;
		if (r == null) {
			return y;
		}
		Ui ui = screen.ui;
		y = title("Last import", x, y);
		y = ui.wrap(Fmt.whole(r.objectives) + " objectives read, " + Fmt.whole(r.updated) + " changed, " + r.items + " items found. Origin: Hypixel API" + (r.cached ? ", answered from the service's cache." : ", live answer."), x + 1, y, w - 2, Theme.MUTED) + 3;
		for (Map.Entry<String, SyncReport.Section> e : r.sections.entrySet()) {
			SyncReport.Section s = e.getValue();
			ui.mark(s.imported() == 0 ? State.UNKNOWN : s.imported() < s.expected() ? State.IN_PROGRESS : State.COMPLETED, x + 2, y + 1, Theme.ACCENT);
			ui.text(e.getKey(), x + 12, y, Theme.TEXT);
			ui.textRight(s.imported() == 0 ? s.state() : s.imported() + " of " + s.expected(), x + w - 2, y, Theme.FAINT);
			if (s.reason() != null && ui.hover(x, y - 1, w, 11)) {
				ui.tooltip(s.reason());
			}
			y += 11;
		}
		for (String n : r.notes.stream().distinct().limit(5).toList()) {
			y = ui.wrap(n, x + 1, y + 2, w - 2, Theme.WARN);
		}
		return y + 7;
	}

	private int checklist(int x, int y, int w) {
		Ui ui = screen.ui;
		long open = menus.stream().filter(m -> !m.done()).count();
		y = title(open == 0 ? "Every menu has been read" : "Menus to open once in game", x, y);
		for (MenuChecklist.Entry m : menus) {
			if (ui.visible(y, 11)) {
				ui.mark(m.done() ? State.COMPLETED : m.missing() < m.total() ? State.IN_PROGRESS : State.AVAILABLE, x + 2, y + 1, Theme.ACCENT);
				String right = m.done() ? "done" : m.missing() + " missing";
				String shown = m.menu().replace("SkyBlock Leveling > Ways to Level Up > ", "Ways to Level Up > ");
				ui.text(ui.fit(shown, w - 18 - ui.font.width(right)), x + 12, y, m.done() ? Theme.FAINT : Theme.TEXT);
				ui.textRight(right, x + w - 2, y, Theme.FAINT);
				if (!m.done() && ui.hover(x, y - 1, w, 11)) {
					ui.tooltip("SkyBlock Menu > " + m.menu() + ". " + m.missing() + " of " + m.total() + " objectives there are not known yet.");
				}
			}
			y += 11;
		}
		return y + 7;
	}

	private int diagnostics(int x, int y, int w) {
		Ui ui = screen.ui;
		App app = screen.app;
		y = title("Diagnostics", x, y);
		y = ui.wrap("If a menu is read wrongly, save it for a bug report. Names, ids and coordinates are removed and nothing is uploaded.", x + 1, y, w - 2, Theme.FAINT) + 3;
		int half = (w - 4) / 2;
		ui.button("debug:on", app.config().debug ? "Diagnostics on" : "Diagnostics off", x, y, half, 14, app.config().debug, null, () -> {
			app.config().debug = !app.config().debug;
			app.saveConfig();
		});
		ui.button("debug:capture", app.captureArmed() ? "Open the menu now" : "Save the next menu", x + half + 4, y, half, 14, app.captureArmed(), "Close this screen and open the menu within a minute", () -> {
			if (!app.armCapture()) {
				screen.notice("Turn diagnostics on first");
			}
		});
		return y + 20;
	}
}
