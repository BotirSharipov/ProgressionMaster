package dev.progressionmaster.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.progressionmaster.ProgressionMaster;
import dev.progressionmaster.client.game.GameWatcher;
import dev.progressionmaster.client.ui.HudEditorScreen;
import dev.progressionmaster.client.ui.HudRenderer;
import dev.progressionmaster.client.ui.MainScreen;
import dev.progressionmaster.client.ui.PageId;
import dev.progressionmaster.data.DatasetException;
import dev.progressionmaster.engine.Focus;
import dev.progressionmaster.engine.Recommendation;
import java.util.List;
import java.util.function.Supplier;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import org.jspecify.annotations.Nullable;

public final class ProgressionMasterClient implements ClientModInitializer {
	private static final SystemToast.SystemToastId TOAST = new SystemToast.SystemToastId();
	private static App app;
	private static GameWatcher watcher;
	private static KeyMapping openKey;

	public static App app() {
		return app;
	}

	public static GameWatcher watcher() {
		return watcher;
	}

	public static KeyMapping openKey() {
		return openKey;
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ProgressionMaster.MOD_ID, path);
	}

	public static String version() {
		return FabricLoader.getInstance().getModContainer(ProgressionMaster.MOD_ID).map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
	}

	@Override
	public void onInitializeClient() {
		Minecraft mc = Minecraft.getInstance();
		try {
			app = new App(FabricLoader.getInstance().getConfigDir(), mc::execute, ProgressionMasterClient::toast);
		} catch (DatasetException e) {
			throw new IllegalStateException("ProgressionMaster could not load its bundled data", e);
		}
		app.setAccount(mc.getUser().getProfileId());
		watcher = new GameWatcher(app);
		watcher.register();

		KeyMapping.Category category = KeyMapping.Category.register(id("main"));
		openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.progressionmaster.open", InputConstants.Type.KEYSYM, InputConstants.KEY_P, category));
		KeyMapping hudKey = KeyMappingHelper.registerKeyMapping(
				new KeyMapping("key.progressionmaster.toggle_hud", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (openKey.consumeClick()) {
				client.gui.setScreen(new MainScreen(null, app));
			}
			while (hudKey.consumeClick()) {
				app.config().hud.enabled = !app.config().hud.enabled;
				app.saveConfig();
			}
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> app.close());
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> {
			register(dispatcher, "progressionmaster");
			register(dispatcher, "pm");
		});
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("hud"), new HudRenderer(app, watcher));
		ProgressionMaster.LOGGER.info("Loaded {} objectives, dataset {} ({})", app.data.objectives().size(), app.data.manifest().version(), app.datasets.origin());
	}

	/** Another key mapping on the same key, or null. Vanilla uses P for Social Interactions by default. */
	public static @Nullable KeyMapping conflict() {
		if (openKey.isUnbound()) {
			return null;
		}
		for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
			if (k != openKey && k.same(openKey)) {
				return k;
			}
		}
		return null;
	}

	private static void toast(String title, String message) {
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> {
			if (client.gui.screen() instanceof MainScreen open) {
				// A toast would cover the header.
				open.notice(title + ": " + message);
				return;
			}
			SystemToast.addOrUpdate(client.gui.toastManager(), TOAST, Component.literal(title), Component.literal(message));
			if (app.config().sounds) {
				client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.2F));
			}
		});
	}

	private static void register(CommandDispatcher<FabricClientCommandSource> dispatcher, String name) {
		LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal(name).executes(c -> page(PageId.OVERVIEW));
		root.then(ClientCommands.literal("guide").executes(c -> page(PageId.GUIDE)));
		root.then(ClientCommands.literal("next").executes(ProgressionMasterClient::next));
		root.then(ClientCommands.literal("xp").executes(c -> page(PageId.LEVELS)));
		root.then(ClientCommands.literal("goals").executes(c -> page(PageId.GOALS)));
		root.then(ClientCommands.literal("daily").executes(c -> page(PageId.SCHEDULE)));
		root.then(ClientCommands.literal("config").executes(c -> page(PageId.SETTINGS)));
		root.then(ClientCommands.literal("hud").executes(c -> open(() -> new HudEditorScreen(null, app))));
		root.then(ClientCommands.literal("search").executes(c -> open(() -> new MainScreen(null, app).search("")))
				.then(ClientCommands.argument("text", StringArgumentType.greedyString())
						.executes(c -> {
							String text = StringArgumentType.getString(c, "text");
							return open(() -> new MainScreen(null, app).search(text));
						})));
		root.then(ClientCommands.literal("sync").executes(ProgressionMasterClient::sync));
		root.then(ClientCommands.literal("debug").executes(c -> {
			app.diagnostics(version(), watcher.onSkyBlock()).forEach(l -> say(c, l));
			return 1;
		}));
		root.then(ClientCommands.literal("help").executes(ProgressionMasterClient::help));
		dispatcher.register(root);
	}

	private static void say(CommandContext<FabricClientCommandSource> c, String s) {
		c.getSource().sendFeedback(Component.literal(s));
	}

	private static int next(CommandContext<FabricClientCommandSource> c) {
		View v = app.view();
		List<Recommendation> l = v == null ? List.of() : v.ranked(app.config().focus);
		if (l.isEmpty()) {
			say(c, "Nothing to recommend yet. Open your Skills menu and SkyBlock Leveling > Ways to Level Up so your progress can be read.");
			return 0;
		}
		say(c, app.config().focus.label() + ", for " + app.profile().name + ":");
		for (Recommendation r : l.subList(0, Math.min(5, l.size()))) {
			var o = r.status().objective();
			say(c, " " + o.name() + (o.single() ? "" : ": " + o.tierName(r.tier())) + (r.xp() > 0 ? " (+" + r.xp() + " XP)" : "") + ". " + r.parts().getFirst().why() + ".");
		}
		return 1;
	}

	private static int sync(CommandContext<FabricClientCommandSource> c) {
		app.invalidate();
		boolean started = app.config().prices && app.prices.refreshNow(System.currentTimeMillis(), app.config().auctions);
		say(c, "Progress is read whenever you open a SkyBlock menu. The most complete ones are SkyBlock Leveling > Ways to Level Up, Your Skills, Collections, Bestiary, Museum, Pets and Accessory Bag.");
		say(c, started ? "Refreshing prices." : app.config().prices ? "Prices were checked a moment ago." : "Prices are turned off in the settings.");
		return 1;
	}

	private static int help(CommandContext<FabricClientCommandSource> c) {
		for (String s : new String[] {"/pm: open the dashboard", "/pm guide: SkyBlock Guide stages", "/pm next: what to do next", "/pm xp: SkyBlock XP by task", "/pm goals: your goals",
				"/pm search <text>: find anything", "/pm daily: daily tasks and events", "/pm sync: how to update your progress", "/pm config: settings", "/pm hud: move the HUD",
				"/pm debug: diagnostics without personal data"}) {
			say(c, s);
		}
		return 1;
	}

	private static int page(PageId p) {
		return open(() -> new MainScreen(null, app).show(p));
	}

	/** Chat closes its own screen after running a command, so opening has to wait for the next task. */
	private static int open(Supplier<Screen> screen) {
		Minecraft client = Minecraft.getInstance();
		client.schedule(() -> client.gui.setScreen(screen.get()));
		return 1;
	}
}
