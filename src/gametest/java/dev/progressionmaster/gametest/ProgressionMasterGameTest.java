package dev.progressionmaster.gametest;

import dev.progressionmaster.client.App;
import dev.progressionmaster.client.ProgressionMasterClient;
import dev.progressionmaster.client.ui.HudEditorScreen;
import dev.progressionmaster.client.ui.MainScreen;
import dev.progressionmaster.client.ui.PageId;
import dev.progressionmaster.profile.GameMode;
import dev.progressionmaster.profile.Tracked;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** Boots the real client, feeds it menus and messages as a server would, then captures every page. */
public final class ProgressionMasterGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		App app = ProgressionMasterClient.app();
		// Results must not depend on the network.
		context.runOnClient(c -> {
			app.config().prices = false;
			app.config().reducedMotion = true;
			app.config().election = false;
		});
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			firstStart(context, app);
			tracking(context, world, app);
			importing(context, app);
			context.runOnClient(c -> MockProfile.fill(app));
			settle(context, app);
			screenshots(context, app);
			interaction(context, app);
		}
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static void settle(ClientGameTestContext context, App app) {
		int before = context.computeOnClient(c -> {
			app.invalidate();
			return app.view() == null ? 0 : app.view().revision;
		});
		context.waitFor(c -> app.view() != null && app.view().revision > before, 200);
		context.waitTicks(3);
	}

	private static ItemStack stack(Item item, String name, String id, String... lore) {
		ItemStack s = new ItemStack(item);
		s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
		s.set(DataComponents.LORE, new ItemLore(List.of(lore).stream().map(l -> (Component) Component.literal(l)).toList()));
		if (id != null) {
			CompoundTag tag = new CompoundTag();
			tag.putString("id", id);
			s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
		}
		return s;
	}

	private static void menu(ClientGameTestContext context, TestSingleplayerContext world, String title, Object... slots) {
		world.getServer().runOnServer(server -> {
			SimpleContainer box = new SimpleContainer(54);
			for (int i = 0; i < slots.length; i += 2) {
				box.setItem((Integer) slots[i], (ItemStack) slots[i + 1]);
			}
			ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
			player.openMenu(new SimpleMenuProvider((id, inv, p) -> ChestMenu.sixRows(id, inv, box), Component.literal(title)));
		});
		context.waitTicks(12);
	}

	private static void firstStart(ClientGameTestContext context, App app) {
		check(!app.config().setupDone, "a new installation starts with the guide");
		size(context, 1920, 1080, 4);
		context.setScreen(() -> new MainScreen(null, app).show(PageId.SYNC));
		context.waitTicks(6);
		context.takeScreenshot("setup");
		context.runOnClient(c -> app.config().setupDone = true);
		context.setScreen(() -> null);
	}

	/** A real HTTP request to this computer, answered with a recorded reply of the backend for an invented player. */
	private static void importing(ClientGameTestContext context, App app) {
		Path files = Path.of("").toAbsolutePath();
		while (files != null && !Files.isDirectory(files.resolve("src/test/resources/api"))) {
			files = files.getParent();
		}
		check(files != null, "recorded answers not found");
		Path api = files.resolve("src/test/resources/api");
		HttpServer server;
		try {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		String account = app.profiles.account();
		server.createContext("/", x -> {
			String path = x.getRequestURI().getPath();
			byte[] body = Files.readString(api.resolve(path.startsWith("/v1/profiles/") ? "profiles.json" : "mango.json")).replace("00000000-0000-4000-8000-00000000000a", account).getBytes(StandardCharsets.UTF_8);
			x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
			x.sendResponseHeaders(200, body.length);
			x.getResponseBody().write(body);
			x.close();
		});
		server.start();
		try {
			context.runOnClient(c -> {
				check(app.syncNow() != null, "without an address nothing is requested");
				app.config().syncUrl = "http://127.0.0.1:" + server.getAddress().getPort();
				check(app.syncNow() == null, "import did not start");
			});
			context.waitFor(c -> !app.sync.running(), 400);
			context.runOnClient(c -> {
				check(app.sync.error() == null, "import failed: " + app.sync.error());
				check("Mango".equals(app.profile().name) && app.profile().profileId != null, "imported into the wrong profile");
				check(app.profile().sync.objectives > 1500, "only " + app.profile().sync.objectives + " objectives");
				check(app.profile().milestones.size() == 1, "an import is not an achievement");
				check(app.sessionXp() == 0, "an import is not session progress");
				check(app.profiles.tracking(), "tracking must continue");
			});
			settle(context, app);
			context.setScreen(() -> new MainScreen(null, app).show(PageId.SYNC));
			context.waitTicks(6);
			context.takeScreenshot("sync");
			context.setScreen(() -> new MainScreen(null, app).show(PageId.EQUIPMENT));
			context.waitTicks(6);
			context.takeScreenshot("equipment-imported");
			checking(context, app);
			context.setScreen(() -> null);
			context.runOnClient(c -> app.config().syncUrl = "");
		} finally {
			server.stop(0);
		}
	}

	/** The commands as a player types them. The own name stands in for another one, because it needs no request to Mojang. */
	private static void checking(ClientGameTestContext context, App app) {
		command(context, "pcheck");
		context.runOnClient(c -> {
			c.gui.toastManager().clear();
			check(c.gui.screen() instanceof MainScreen && app.checking() == null, "/pcheck shows the own progression");
			check("Mango".equals(app.profile().name), "on the profile being played");
		});
		context.takeScreenshot("pcheck-own");
		// Looking at a stored profile must not change what /pcheck shows.
		context.runOnClient(c -> app.viewProfile("apple"));
		command(context, "pcheck");
		context.runOnClient(c -> check("Mango".equals(app.profile().name), "back to the profile being played"));

		int known = context.computeOnClient(c -> app.profiles.all().size());
		String before = context.computeOnClient(c -> app.profiles.serialize(app.profile()));
		String self = context.computeOnClient(c -> c.getUser().getName());
		command(context, "pcheck " + self + " mango");
		context.waitFor(c -> app.checked() != null, 400);
		context.waitTicks(5);
		context.runOnClient(c -> {
			check(app.checked().found().profile().name().equals("Mango") && app.checked().view().progress.overall().tiersDone() > 1000, "looked-up progress is missing");
			check(app.profiles.all().size() == known && app.profiles.serialize(app.profile()).equals(before), "a lookup must not touch the own data");
		});
		context.takeScreenshot("pcheck-player");
		context.runOnClient(c -> ((MainScreen) c.gui.screen()).select(app.data.objective("skill.combat")));
		context.waitTicks(3);
		context.takeScreenshot("pcheck-detail");
		context.getInput().setCursorPos(700, 370);
		context.runOnClient(c -> ((MainScreen) c.gui.screen()).select(null));
		context.waitTicks(3);
		context.getInput().pressMouse(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(3);
		context.takeScreenshot("pcheck-list");
		size(context, 854, 480, 2);
		context.runOnClient(c -> ((MainScreen) c.gui.screen()).select(null));
		context.waitTicks(3);
		context.takeScreenshot("small-pcheck");
		size(context, 1920, 1080, 4);

		command(context, "pcheck " + self + " banana");
		context.waitFor(c -> app.lookup.error() != null, 400);
		context.waitTicks(3);
		context.runOnClient(c -> check(app.checked() == null && app.checking() != null, "a failed lookup must not show other progress"));
		context.takeScreenshot("pcheck-unknown-profile");
		context.runOnClient(c -> app.config().syncUrl = "");
		command(context, "pcheck Someone_Else");
		context.runOnClient(c -> check(app.lookup.error() != null, "without an address nothing is requested"));
		context.takeScreenshot("pcheck-off");
		context.runOnClient(c -> app.stopChecking());
	}

	private static void command(ClientGameTestContext context, String text) {
		context.setScreen(() -> null);
		context.runOnClient(c -> c.player.connection.sendCommand(text));
		context.waitTicks(8);
	}

	private static double value(App app, String id) {
		Tracked t = app.profile().value(id);
		check(t != null, id + " was not read");
		return t.value();
	}

	private static void tracking(ClientGameTestContext context, TestSingleplayerContext world, App app) {
		ItemStack combat = stack(Items.STONE_SWORD, "\u00a7aCombat XXIV", null, "\u00a77Progress to Level XXV: \u00a7e50%", "\u00a7e1,000\u00a76/\u00a7e2,000");
		menu(context, world, "Your Skills", 19, combat);
		check(app.profile().values.isEmpty(), "nothing may be recorded outside SkyBlock");

		world.getServer().runCommand("scoreboard objectives add sb dummy \"SKYBLOCK\"");
		world.getServer().runCommand("scoreboard players set line sb 1");
		world.getServer().runCommand("scoreboard objectives setdisplay sidebar sb");
		context.waitTicks(25);
		check(ProgressionMasterClient.watcher().onSkyBlock(), "sidebar was not recognised");
		menu(context, world, "Your Skills", 19, combat);
		check(!app.profiles.hasProfile(), "nothing may be recorded before the profile is known");

		world.getServer().runCommand("tellraw @a \"\u00a7aYou are playing on profile: \u00a7eMango\"");
		context.waitTicks(5);
		check("Mango".equals(app.profile().name) && app.profiles.tracking(), "profile message was missed");
		menu(context, world, "Your Skills", 19, combat);
		check(app.profile().values.isEmpty(), "right after a switch a menu may still show the previous profile");
		context.waitTicks(100);
		check(value(app, "skill.combat") == 24.5, "skill level not read");
		menu(context, world, "Tasks \u279c Slaying", 24, stack(Items.DRAGON_EGG, "\u00a7aSlay Dragons", null, "\u00a787 Tasks", "  \u00a7a\u2714 \u00a7eSlay Superior Dragon", "  \u00a7c\u2716 \u00a7eSlay Old Dragon",
				"\u00a77Total Progress: \u00a7325%", "\u00a7f\u00a7l\u00a7m   \u00a7r \u00a7b50\u00a73/\u00a7b200 XP"));
		check(app.profile().taskXp.get("slay_dragons").earned() == 50, "task XP not read");
		check(value(app, "combat.dragon.superior") == 1, "task mark not read");
		menu(context, world, "Accessory Bag", 0, stack(Items.PLAYER_HEAD, "Farming Talisman", "FARMING_TALISMAN"));
		check(value(app, "accessory.farming_talisman") == 1, "accessory not read");
		world.getServer().runCommand("tellraw @a \"  \u00a7b\u00a7lSKILL LEVEL UP \u00a73Combat \u00a7824\u279c\u00a7325\"");
		context.waitTicks(5);
		check(value(app, "skill.combat") == 25, "level up message was missed");
		context.takeScreenshot("notification");
		for (String s : List.of("\u00a73\u00a7l\u25ac\u25ac\u25ac\u25ac", "          \u00a76\u00a7lBESTIARY", "     \u00a72Zealot \u00a78XI\u27a1\u00a7eXII", "\u00a73\u00a7l\u25ac\u25ac\u25ac\u25ac")) {
			world.getServer().runCommand("tellraw @a \"" + s + "\"");
		}
		context.waitTicks(5);
		check(value(app, "bestiary.combat_3.zealot") == 120, "Bestiary level up was missed");

		world.getServer().runCommand("tellraw @a \"\u00a7aYour profile was changed to: \u00a7eApple\"");
		context.waitTicks(5);
		check(app.profile().values.isEmpty(), "another profile must start empty");
		world.getServer().runCommand("tellraw @a \"\u00a7aYour profile was changed to: \u00a7eMango\"");
		context.waitTicks(5);
		check(value(app, "skill.combat") == 25, "switching back must restore the profile");
		check(app.profile().mode == GameMode.CLASSIC, "mode");
		context.setScreen(() -> null);
		context.waitTicks(2);
	}

	private static void size(ClientGameTestContext context, int w, int h, int gui) {
		context.getInput().resizeWindow(w, h);
		context.runOnClient(c -> {
			c.options.guiScale().set(gui);
			c.resizeGui();
		});
		context.waitTicks(3);
	}

	private static void shot(ClientGameTestContext context, App app, String name, PageId page, String selected) {
		context.setScreen(() -> {
			MainScreen s = new MainScreen(null, app).show(page);
			if (selected != null) {
				s.select(app.data.objective(selected));
			}
			return s;
		});
		context.waitTicks(5);
		context.takeScreenshot(name);
	}

	private static void screenshots(ClientGameTestContext context, App app) {
		size(context, 1920, 1080, 4);
		for (PageId p : List.of(PageId.OVERVIEW, PageId.RECOMMEND, PageId.GOALS, PageId.SCHEDULE, PageId.LEVELS, PageId.GUIDE, PageId.EQUIPMENT, PageId.ECONOMY, PageId.SETTINGS)) {
			shot(context, app, p.name().toLowerCase(java.util.Locale.ROOT), p, null);
		}
		shot(context, app, "skills-detail", PageId.SKILLS, "skill.foraging");
		shot(context, app, "slayer-detail", PageId.SLAYERS, "slayer.spider.boss");
		shot(context, app, "hunting-detail", PageId.HUNTING, "attribute.c1");
		shot(context, app, "museum", PageId.MUSEUM, null);
		shot(context, app, "locked-detail", PageId.FORAGING, "foraging.cotf");
		context.runOnClient(c -> app.config().focus = dev.progressionmaster.engine.Focus.MINING);
		shot(context, app, "recommend-mining", PageId.RECOMMEND, null);
		context.runOnClient(c -> app.config().focus = dev.progressionmaster.engine.Focus.BALANCED);
		size(context, 854, 480, 2);
		shot(context, app, "small-sync", PageId.SYNC, null);
		shot(context, app, "small-overview", PageId.OVERVIEW, null);
		shot(context, app, "small-mining", PageId.MINING, null);
		shot(context, app, "small-bestiary", PageId.BESTIARY, null);
		shot(context, app, "small-detail", PageId.MINING, "mining.commissions");
		size(context, 2560, 1440, 3);
		shot(context, app, "large-bestiary", PageId.BESTIARY, null);
		shot(context, app, "large-farming", PageId.FARMING, "farming.jacob_gold.wheat");
		size(context, 1280, 720, 1);
		shot(context, app, "gui1-bestiary", PageId.BESTIARY, null);
		size(context, 1280, 720, 3);
		context.runOnClient(c -> app.config().hud.suggestion = true);
		context.setScreen(() -> new HudEditorScreen(null, app));
		context.waitTicks(3);
		context.takeScreenshot("hud-editor");
		context.setScreen(() -> null);
		context.waitTicks(25);
		context.takeScreenshot("hud");
	}

	/** Clicks and types like a player would, and visits every page once. */
	private static void interaction(ClientGameTestContext context, App app) {
		for (PageId p : PageId.values()) {
			context.setScreen(() -> new MainScreen(null, app).show(p));
			context.waitTicks(2);
		}
		context.setScreen(() -> new MainScreen(null, app).show(PageId.OVERVIEW));
		context.waitTicks(2);
		// The input simulator sends no modifier bits, so the shortcut is delivered directly.
		context.runOnClient(c -> c.gui.screen().keyPressed(new net.minecraft.client.input.KeyEvent(70, 0, 2)));
		context.getInput().typeChars("zombie");
		context.waitTicks(5);
		context.takeScreenshot("search");
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
		context.waitTicks(1);
		context.runOnClient(c -> check(c.gui.screen() instanceof MainScreen, "the first Escape only leaves the search field"));
		for (int i = 0; i < 40; i++) {
			context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_TAB);
			context.waitTick();
		}
		context.getInput().pressKey(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE);
		context.waitTicks(2);
		context.runOnClient(c -> check(c.gui.screen() == null, "Escape closes the screen"));
		context.runOnClient(c -> check(ProgressionMasterClient.conflict() != null, "vanilla uses P for Social Interactions, so the conflict must be reported"));
	}
}
