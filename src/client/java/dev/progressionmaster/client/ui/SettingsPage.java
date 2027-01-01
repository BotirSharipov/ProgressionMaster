package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.ProgressionMasterClient;
import dev.progressionmaster.client.View;
import dev.progressionmaster.config.ModConfig;
import dev.progressionmaster.data.SourceInfo;
import dev.progressionmaster.price.PriceService;
import dev.progressionmaster.profile.GameMode;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

final class SettingsPage implements Page {
	private final MainScreen screen;
	private final Ui.Scroll scroll = new Ui.Scroll();
	private int x;
	private int y;
	private int w;

	SettingsPage(MainScreen screen) {
		this.screen = screen;
		screen.field("profile", "Profile name", "Profile name, e.g. Mango", 20, s -> {
		});
	}

	private void heading(String s) {
		y += 6;
		screen.ui.text(s, x + 1, y, Theme.TEXT);
		y += 13;
	}

	private void row(String key, String label, String help, String value, boolean on, Runnable click) {
		Ui ui = screen.ui;
		int bw = Math.max(54, ui.font.width(value) + 12);
		ui.panel(x, y, w, 26, Theme.PANEL);
		ui.text(ui.fit(label, w - bw - 22), x + 8, y + 4, Theme.TEXT);
		ui.text(ui.fit(help, w - bw - 22), x + 8, y + 15, Theme.FAINT);
		ui.button("set:" + key, value, x + w - bw - 6, y + 6, bw, 14, on, ui.font.width(help) > w - bw - 22 ? help : null, click);
		y += 28;
	}

	private void toggle(String key, String label, String help, boolean on, Runnable click) {
		row(key, label, help, on ? "On" : "Off", on, () -> {
			click.run();
			screen.app.saveConfig();
			screen.app.invalidate();
		});
	}

	@Override
	public void draw(View v, int px, int py, int pw, int ph) {
		Ui ui = screen.ui;
		ModConfig c = screen.app.config();
		x = px;
		w = pw - 5;
		screen.scrollArea(scroll, px, py, pw, ph);
		int top = ui.beginScroll(scroll, px, py, pw, ph);
		y = top - 4;

		heading("Profile");
		var p = screen.app.profile();
		boolean has = screen.app.profiles.hasProfile();
		row("mode", has ? p.name : "No profile", p.modeConfirmed ? "Detected in game or chosen by you" : "Detected from the tab list. Choose it here if it is wrong.", p.mode.label(), false,
				() -> {
					if (has) {
						screen.menu(x + w - 90, 84, 0, Arrays.stream(GameMode.values()).map(GameMode::label).toList(), p.mode.ordinal(), i -> screen.app.setMode(GameMode.values()[i]));
					}
				});
		screen.drawField("profile", x, y, w - 84);
		ui.button("profile:add", "Use this name", x + w - 81, y, 81, 14, !has, "SkyBlock names your profile by itself. This is for planning while offline.", () -> {
			if (screen.fieldText("profile").isBlank()) {
				screen.notice("Type the profile name first");
			} else {
				screen.app.createProfile(screen.fieldText("profile").strip());
			}
		});
		y += 18;

		heading("Interface");
		KeyMapping conflict = ProgressionMasterClient.conflict();
		if (conflict != null) {
			y = ui.wrap("The open key (" + ProgressionMasterClient.openKey().getTranslatedKeyMessage().getString() + ") is also used for \"" + Component.translatable(conflict.getName()).getString()
					+ "\". Change one of them in Options > Controls.", x + 1, y, w - 2, Theme.WARN) + 4;
		}
		row("scale", "Interface size", "Automatic picks the largest size that fits", c.uiScale == 0 ? "Automatic" : c.uiScale + "x", false, () -> {
			c.uiScale = c.uiScale >= 5 ? 0 : c.uiScale + 1;
			screen.app.saveConfig();
		});
		toggle("motion", "Reduce motion", "Turns off sliding and fading", c.reducedMotion, () -> c.reducedMotion = !c.reducedMotion);
		toggle("notify", "Notifications", "When a milestone or goal is completed", c.notifications, () -> c.notifications = !c.notifications);
		toggle("sound", "Notification sound", "A short sound with each notification", c.sounds, () -> c.sounds = !c.sounds);
		row("hud", "HUD", "Pinned objectives, level and goals on screen", "Edit", false, () -> Minecraft.getInstance().gui.setScreen(new HudEditorScreen(screen, screen.app)));

		heading("Data");
		row("sync", "Profile import", c.syncUrl.isBlank() ? "Off. The mod reads the menus you open" : "Through " + c.syncUrl, "Open", false, () -> screen.show(PageId.SYNC));
		toggle("autoimport", "Import new profiles once", "The first time you play a profile, if an import address is set", c.autoImport, () -> c.autoImport = !c.autoImport);
		toggle("items", "Remember items you see", "Used for equipment and accessory suggestions, kept on this computer", c.trackItems, () -> c.trackItems = !c.trackItems);
		toggle("prices", "Bazaar prices", "Downloads public prices from api.hypixel.net", c.prices, () -> c.prices = !c.prices);
		String source = switch (c.auctions) {
			case COMMUNITY -> "Community list";
			case OFFICIAL -> "Hypixel API";
			case OFF -> "Off";
		};
		String help = switch (c.auctions) {
			case COMMUNITY -> "One small download from lb.tricked.pro";
			case OFFICIAL -> "Reads every auction page, a large download";
			case OFF -> "Auction items have no price";
		};
		row("auctions", "Auction prices", help, source, false, () -> {
			c.auctions = PriceService.AuctionSource.values()[(c.auctions.ordinal() + 1) % 3];
			screen.app.saveConfig();
		});
		toggle("mayor", "Current mayor", "Needed to know if mayor events are running", c.election, () -> c.election = !c.election);

		heading("Dataset");
		var m = v.progress.data().manifest();
		y = ui.wrap("Version " + m.version() + " for game version " + m.game() + ", " + screen.app.datasets.origin() + ". " + m.objectives() + " objectives.", x + 1, y, w - 2, Theme.MUTED);
		if (screen.app.datasets.problem() != null) {
			y = ui.wrap(screen.app.datasets.problem(), x + 1, y, w - 2, Theme.WARN);
		}
		List<SourceInfo> sources = v.progress.data().sources();
		for (SourceInfo s : sources) {
			y = ui.wrap(s.name() + ": " + String.join(", ", s.categories()) + ". " + s.license() + ".", x + 1, y + 2, w - 2, Theme.FAINT);
		}
		y = ui.wrap("ProgressionMaster " + ProgressionMasterClient.version() + " is unofficial and not affiliated with Hypixel or Mojang. Modifications on Hypixel are used at your own risk. The mod reads what the game shows you. It sends nothing about you anywhere, unless you set an import address: then your account id and profile id go to that address when you import, and once by itself for each new profile unless you turn that off.",
				x + 1, y + 6, w - 2, Theme.FAINT);
		ui.endScroll(scroll, px, py, pw, ph, y - top + 8);
	}
}
