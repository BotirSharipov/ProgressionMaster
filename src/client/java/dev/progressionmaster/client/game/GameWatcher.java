package dev.progressionmaster.client.game;

import dev.progressionmaster.client.App;
import dev.progressionmaster.client.ui.MainScreen;
import dev.progressionmaster.profile.OwnedItem;
import dev.progressionmaster.track.TextParser;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/** Passive observer. It reads what the server already sent and never sends packets, clicks or commands. */
public final class GameWatcher {
	private static final Pattern STORAGE = Pattern.compile("^(?:Ender Chest.*|.*Backpack.*|Personal Vault|Your Equipment and Stats|.*Wardrobe.*|Your Bags|Quiver|Fishing Bag|Hunting Toolkit|Farming Toolkit)$");
	/** Marks the current area in the sidebar while in the Rift, where the tab list prints names backwards. */
	private static final char RIFT_AREA = '\u0444';
	private static final int SECOND = 20;
	/** After a profile message the inventory still holds the old profile's items for a moment. */
	private static final int SWITCH_DELAY = 100;

	private final App app;
	private int ticks;
	private int profileAt = -10_000;
	private boolean onSkyBlock;
	private boolean rift;

	public GameWatcher(App app) {
		this.app = app;
	}

	public boolean onSkyBlock() {
		return onSkyBlock;
	}

	public void register() {
		ClientTickEvents.END_CLIENT_TICK.register(this::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
			onSkyBlock = false;
			app.leftServer();
		}));
		ClientReceiveMessageEvents.GAME.register(this::message);
		// Another mod hiding a line from chat does not make it untrue.
		ClientReceiveMessageEvents.GAME_CANCELED.register(this::message);
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof AbstractContainerScreen<?> container) {
				ScreenEvents.afterTick(screen).register(new Reader(container));
			}
		});
	}

	private void message(Component message, boolean overlay) {
		String s = message.getString();
		if (overlay) {
			if (onSkyBlock && s.contains("SkyBlock XP")) {
				app.onActionBar(s);
			}
		} else if ((onSkyBlock || s.contains("profile")) && app.onChat(s)) {
			profileAt = ticks;
		}
	}

	private void tick(Minecraft client) {
		ticks++;
		if (ticks % SECOND == 0) {
			sample(client);
		}
		app.tick(onSkyBlock || client.gui.screen() instanceof MainScreen);
	}

	private void sample(Minecraft client) {
		if (client.player == null || client.level == null) {
			onSkyBlock = false;
			return;
		}
		sidebar(client.level.getScoreboard());
		if (!onSkyBlock || ticks - profileAt < SWITCH_DELAY) {
			return;
		}
		List<String> lines = new ArrayList<>();
		for (PlayerInfo info : client.player.connection.getListedOnlinePlayers()) {
			Component name = info.getTabListDisplayName();
			if (name != null) {
				lines.add(name.getString());
			}
		}
		// The sidebar symbol alone was missed on the live server.
		rift |= TextParser.mirrored(lines);
		if (!rift) {
			app.onTab(lines);
		}
		if (ticks % (SECOND * 5) == 0) {
			Inventory inventory = client.player.getInventory();
			List<OwnedItem> items = new ArrayList<>();
			for (int i = 0; i < inventory.getContainerSize(); i++) {
				add(items, inventory.getItem(i), i);
			}
			// The Rift has its own inventory; keep it apart so ordinary equipment is not forgotten.
			app.onItems(rift ? "Rift inventory" : "Inventory", items);
		}
	}

	private void add(List<OwnedItem> items, ItemStack stack, int slot) {
		String id = ItemReader.skyblockId(stack);
		OwnedItem item = id != null && app.tracksItem(id) ? ItemReader.owned(stack, slot) : null;
		if (item != null) {
			items.add(item);
		}
	}

	private void sidebar(Scoreboard scoreboard) {
		Objective o = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		onSkyBlock = o != null && Text.clean(o.getDisplayName().getString()).toUpperCase(Locale.ROOT).startsWith("SKYBLOCK");
		rift = false;
		if (onSkyBlock) {
			for (PlayerScoreEntry e : scoreboard.listPlayerScores(o)) {
				String line = Text.clean(PlayerTeam.formatNameForTeam(scoreboard.getPlayersTeam(e.owner()), e.ownerName()).getString());
				rift |= !line.isEmpty() && line.charAt(0) == RIFT_AREA;
			}
		}
	}

	/** Servers fill menus over several ticks, so a menu is read once its content has stopped changing. */
	private final class Reader implements ScreenEvents.AfterTick {
		private final AbstractContainerScreen<?> screen;
		private int lastHash;
		private int stable;
		private boolean done;
		/** A menu belongs to the profile that was active when it opened. */
		private final long generation = app.profiles.context().generation();

		Reader(AbstractContainerScreen<?> screen) {
			this.screen = screen;
		}

		@Override
		public void afterTick(Screen ignored) {
			Minecraft client = Minecraft.getInstance();
			if (!onSkyBlock || client.player == null || ticks % 2 != 0 || ticks - profileAt < SWITCH_DELAY || generation != app.profiles.context().generation()) {
				return;
			}
			Inventory own = client.player.getInventory();
			List<Slot> slots = screen.getMenu().slots;
			int hash = 1;
			boolean any = false;
			for (Slot slot : slots) {
				if (slot.container != own) {
					any |= slot.hasItem();
					hash = 31 * hash + ItemStack.hashItemAndComponents(slot.getItem());
				}
			}
			if (hash != lastHash || !any) {
				lastHash = hash;
				stable = 0;
				done = false;
				return;
			}
			if (done || ++stable < 2) {
				return;
			}
			done = true;
			String title = Text.clean(screen.getTitle().getString());
			if (STORAGE.matcher(title).matches() || title.endsWith("Accessory Bag")) {
				List<OwnedItem> items = new ArrayList<>();
				for (Slot slot : slots) {
					if (slot.container != own) {
						add(items, slot.getItem(), slot.index);
					}
				}
				app.onItems(title, items);
			}
			Set<String> names = new HashSet<>();
			if (app.captureArmed()) {
				client.player.connection.getOnlinePlayers().forEach(i -> names.add(i.getProfile().name()));
				names.add(client.getUser().getName());
			}
			app.onMenu(ItemReader.snapshot(screen.getTitle(), screen.getMenu(), own), names);
		}
	}
}
