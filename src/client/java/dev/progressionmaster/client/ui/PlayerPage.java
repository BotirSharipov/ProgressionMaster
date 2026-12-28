package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.App;
import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Category;
import dev.progressionmaster.engine.Progress;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.sync.PlayerLookup;
import dev.progressionmaster.sync.ProfilePayload;
import dev.progressionmaster.sync.SyncException;
import dev.progressionmaster.sync.SyncReport;
import dev.progressionmaster.util.Fmt;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import org.jspecify.annotations.Nullable;

/** Progression of any player: the own one, or someone else's after a lookup. */
final class PlayerPage implements Page {
	private final MainScreen screen;
	private final App app;
	private final Ui.Scroll scroll = new Ui.Scroll();
	/** Null while the overview of areas is shown. */
	private @Nullable ObjectiveList list;
	private @Nullable Category area;

	PlayerPage(MainScreen screen) {
		this.screen = screen;
		app = screen.app;
		screen.field("player", "Player name", "Player name", 16, s -> {
		});
		screen.field("playerProfile", "Profile, optional", "Profile (optional)", 16, s -> {
		});
	}

	@Override
	public void opened() {
		String name = app.checking();
		screen.setField("player", name == null ? "" : name);
		// Left empty, so one player's profile name is not used for the next player.
		screen.setField("playerProfile", "");
	}

	@Override
	public void submitted(String field) {
		if (field.startsWith("player")) {
			lookUp(screen.fieldText("player").strip(), screen.fieldText("playerProfile").strip());
		}
	}

	private void lookUp(String player, String profile) {
		if (player.isEmpty()) {
			screen.notice("Enter a player name");
			return;
		}
		app.check(player, profile.isEmpty() ? null : profile, Minecraft.getInstance().getUser().getName());
	}

	private void back() {
		app.stopChecking();
		screen.select(null);
		opened();
	}

	@Override
	public @Nullable View view(@Nullable View own) {
		App.Checked c = app.checked();
		return app.checking() == null ? own : c == null ? null : c.view();
	}

	@Override
	public boolean drawsWithoutView() {
		return true;
	}

	@Override
	public void draw(@Nullable View v, int x, int y, int w, int h) {
		Ui ui = screen.ui;
		int bottom = y + h;
		int button = 58;
		int name = (w - button - 8) * 11 / 20;
		screen.drawField("player", x, y, name);
		screen.drawField("playerProfile", x + name + 4, y, w - name - button - 8);
		ui.button("player:go", "Look up", x + w - button, y, button, 14, true, "Leave the profile empty for the one this player has selected", () -> submitted("player"));
		y += 20;
		if (app.checking() != null && v == null) {
			waiting(x, y, w);
			return;
		}
		if (v == null) {
			ui.text("Reading your progress...", x, y + 4, Theme.MUTED);
			return;
		}
		if (app.checking() == null && !app.profiles.hasProfile()) {
			ui.card(x, y, w, 40);
			ui.wrap("You have no profile yet. Join SkyBlock so yours is recognised, or look up another player above.", x + 10, y + 9, w - 20, Theme.MUTED);
			return;
		}
		y = summary(v, x, y, w);
		if (list != null) {
			ui.button("player:areas", "All areas", x, y, 54, 14, false, "Back to the overview", () -> {
				list = null;
				screen.select(null);
			});
			ui.text(area == null ? "Everything" : area.label(), x + 61, y + 3, Theme.TEXT);
			if (area != null) {
				ui.textRight(Fmt.percent(v.progress.totals(area).fraction()), x + w - 1, y + 3, area.color());
			}
			y += 19;
			list.draw(v, area == null ? v.progress.data().objectives().values() : v.progress.data().in(area), x, y, w, bottom - y);
			return;
		}
		screen.scrollArea(scroll, x, y, w, bottom - y);
		int top = ui.beginScroll(scroll, x, y, w, bottom - y);
		int cy = OverviewPage.areas(ui, v, x, top, w - 5, app.checking() == null ? "Not synced" : "Not shared", this::open);
		ui.button("player:all", "List everything", x, cy, w - 5, 16, false, "One list of every objective, with filters", () -> open(null));
		cy = hidden(x, cy + 23, w - 5);
		ui.endScroll(scroll, x, y, w, bottom - y, cy - top + 4);
	}

	private void open(@Nullable Category c) {
		area = c;
		list = new ObjectiveList(screen, "player");
		screen.setField("filter", "");
	}

	/** Shown while a lookup is running and when it failed. */
	private void waiting(int x, int y, int w) {
		Ui ui = screen.ui;
		SyncException e = app.lookup.error();
		String text = switch (app.lookup.phase()) {
			case FINDING_PLAYER -> "Looking up " + app.checking() + "...";
			case FINDING_PROFILE -> "Asking for the profiles of " + app.checking() + "...";
			case DOWNLOADING -> "Downloading the profile...";
			default -> "Reading the profile...";
		};
		if (e != null) {
			text = e.getMessage() + (e.retryAfterMillis() > 0 ? " Try again in " + Fmt.duration(e.retryAfterMillis() / 3.6e6) + "." : "");
		}
		int end = ui.wrap(text, x + 2, y + 4, w - 4, e == null ? Theme.MUTED : Theme.WARN) + 6;
		if (e != null && e.code() == SyncException.Code.NOT_FOUND) {
			int cx = x;
			for (ProfilePayload.Listed p : app.lookup.profiles(app.checking())) {
				if (cx + ui.font.width(p.name()) + 10 > x + w) {
					cx = x;
					end += 17;
				}
				cx = ui.chip("player:profile:" + p.id(), p.name(), cx, end, false, "Look up this profile", () -> choose(p));
			}
			end += cx == x ? 0 : 21;
		}
		int bx = x;
		if (e != null && e.code() == SyncException.Code.DISABLED) {
			bx = ui.chip("player:setup", "Open Sync page", bx, end, true, null, () -> screen.show(PageId.SYNC));
		}
		ui.chip("player:own", "Show my progression", bx, end, false, null, this::back);
	}

	private void choose(ProfilePayload.Listed p) {
		screen.setField("playerProfile", "");
		lookUp(app.checking(), p.name());
	}

	private int summary(View v, int x, int y, int w) {
		Ui ui = screen.ui;
		App.Checked c = app.checked();
		PlayerLookup.Found f = app.checking() == null || c == null ? null : c.found();
		Progress p = v.progress;
		ProfileData d = v.profile;
		int h = 48;
		ui.card(x, y, w, h);
		boolean any = p.xpReported() || p.identifiedXp() > 0;
		String level = any ? Integer.toString(p.level()) : "?";
		ui.big(level, x + 10, y + 9, 2, Theme.ACCENT);
		int nx = x + 18 + ui.font.width(level) * 2;
		int right = x + w - 7;
		if (f != null) {
			int bw = 58;
			ui.button("player:own", "Show mine", right - bw, y + 7, bw, 14, false, "Back to your own progression", this::back);
			if (f.profiles().size() > 1) {
				ui.button("player:profiles", "Profiles", right - bw, y + 25, bw, 14, false, "Other profiles of this player", () -> {
					List<ProfilePayload.Listed> all = f.profiles();
					screen.menu(x + w - 127, 120, 0, all.stream().map(l -> l.name() + (l.mode() == null ? "" : " (" + l.mode().label() + ")")).toList(), all.stream().map(ProfilePayload.Listed::id).toList().indexOf(f.profile().id()),
							i -> choose(all.get(i)));
				});
			}
			right -= bw + 6;
		}
		int room = right - nx;
		ui.text(ui.fit(f == null ? "Your progression" : f.player(), room), nx, y + 7, Theme.TEXT);
		ui.text(ui.fit(d.name + ", " + d.mode.label() + (d.coop ? ", co-op" : "") + (any ? ", " + Fmt.whole(p.xp()) + " SkyBlock XP" : ""), room), nx, y + 18, Theme.MUTED);
		Progress.Totals t = p.overall();
		String state = f == null ? app.profiles.tracking() ? "tracking now" : "from saved data" : "from Hypixel's API " + Fmt.ago(System.currentTimeMillis() - f.report().fetchedAt);
		ui.text(ui.fit(Fmt.percent(t.fraction()) + " of all tiers, " + state, room), nx, y + 29, Theme.FAINT);
		return y + h + 6;
	}

	/** Names what a looked-up player does not share, so gaps are not mistaken for missing progress. */
	private int hidden(int x, int y, int w) {
		App.Checked c = app.checked();
		if (app.checking() == null || c == null) {
			return y;
		}
		List<String> none = c.found().report().sections.entrySet().stream().filter(e -> e.getValue().imported() == 0).map(Map.Entry<String, SyncReport.Section>::getKey).toList();
		String text = (none.isEmpty() ? "" : "Not shared by this player's API settings, or never used: " + String.join(", ", none) + ". ") + "Some things are not in Hypixel's API at all. Those show as not synced and do not count as missing.";
		return screen.ui.wrap(text, x + 1, y, w - 2, Theme.FAINT) + 4;
	}
}
