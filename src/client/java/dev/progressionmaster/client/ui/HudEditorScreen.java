package dev.progressionmaster.client.ui;

import dev.progressionmaster.client.App;
import dev.progressionmaster.config.ModConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Drag the HUD to move it, scroll over it to resize it. */
public final class HudEditorScreen extends Screen {
	private final @Nullable Screen parent;
	private final App app;
	private final Ui ui;
	private boolean dragging;
	private double grabX;
	private double grabY;

	public HudEditorScreen(@Nullable Screen parent, App app) {
		super(Component.literal("ProgressionMaster HUD"));
		this.parent = parent;
		this.app = app;
		ui = new Ui(Minecraft.getInstance().font);
	}

	private HudRenderer.Box box() {
		return HudRenderer.layout(app, font, true);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		if (minecraft.level == null) {
			extractPanorama(g, delta);
		}
		g.fill(0, 0, width, height, 0x70101318);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
		ModConfig.Hud hud = app.config().hud;
		ui.begin(g, 1, mouseX, mouseY);
		HudRenderer.Box box = box();
		int w = Math.min(230, width - 20);
		// Keep the controls on the side the HUD is not on.
		boolean hudLeft = HudRenderer.left(hud, box, width) + box.width() * hud.scale / 2 < width / 2.0;
		int x = hudLeft ? width - w - 10 : 10;
		int h = 98;
		int y = Math.max(4, (height - h) / 2);
		ui.card(x, y, w, h);
		ui.text("HUD", x + 9, y + 8, Theme.TEXT);
		ui.button("enabled", hud.enabled ? "On" : "Off", x + w - 43, y + 5, 34, 14, hud.enabled, null, () -> hud.enabled = !hud.enabled);
		ui.text(ui.fit("Drag it to move, scroll over it to resize", w - 18), x + 9, y + 23, Theme.MUTED);
		String[] labels = {"Level", "Session XP", "Pinned", "Goal", "Suggestion", "Daily tasks", "Bestiary"};
		boolean[] on = {hud.level, hud.session, hud.pinned, hud.goal, hud.suggestion, hud.daily, hud.bestiary};
		int cx = x + 9;
		int cy = y + 37;
		for (int i = 0; i < labels.length; i++) {
			int index = i;
			if (cx + ui.font.width(labels[i]) + 10 > x + w - 6) {
				cx = x + 9;
				cy += 17;
			}
			cx = ui.chip("part" + i, labels[i], cx, cy, on[i], null, () -> toggle(hud, index));
		}
		int third = (w - 24) / 3;
		int by = y + h - 20;
		ui.button("where", hud.onlyOnSkyBlock ? "SkyBlock only" : "Everywhere", x + 9, by, third, 14, false, null, () -> hud.onlyOnSkyBlock = !hud.onlyOnSkyBlock);
		ui.button("opacity", "Opacity " + Math.round(hud.opacity * 100) + "%", x + 12 + third, by, third, 14, false, null, () -> hud.opacity = hud.opacity >= 0.99 ? 0 : Math.min(1, Math.round(hud.opacity * 10) / 10.0 + 0.1));
		ui.button("done", "Done", x + 15 + 2 * third, by, third, 14, true, null, this::onClose);

		HudRenderer.draw(g, font, box, hud, width, height);
		int left = HudRenderer.left(hud, box, width);
		int top = HudRenderer.top(hud, box, height);
		ui.frame(left - 2, top - 2, (int) (box.width() * hud.scale) + 4, (int) (box.height() * hud.scale) + 4, dragging ? Theme.ACCENT : Theme.FAINT);
		ui.end();
	}

	private static void toggle(ModConfig.Hud hud, int part) {
		switch (part) {
			case 0 -> hud.level = !hud.level;
			case 1 -> hud.session = !hud.session;
			case 2 -> hud.pinned = !hud.pinned;
			case 3 -> hud.goal = !hud.goal;
			case 4 -> hud.suggestion = !hud.suggestion;
			case 5 -> hud.daily = !hud.daily;
			default -> hud.bestiary = !hud.bestiary;
		}
	}

	private boolean overHud(double x, double y) {
		ModConfig.Hud hud = app.config().hud;
		HudRenderer.Box box = box();
		int left = HudRenderer.left(hud, box, width);
		int top = HudRenderer.top(hud, box, height);
		return x >= left && y >= top && x < left + box.width() * hud.scale && y < top + box.height() * hud.scale;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// The HUD is drawn above the panel, so it takes the click first.
		if (overHud(event.x(), event.y())) {
			ModConfig.Hud hud = app.config().hud;
			grabX = event.x() - HudRenderer.left(hud, box(), width);
			grabY = event.y() - HudRenderer.top(hud, box(), height);
			dragging = true;
			return true;
		}
		Ui.Hit hit = ui.hitAt(event.x(), event.y());
		if (hit != null) {
			hit.action().accept(event.button());
		}
		return hit != null;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (!dragging) {
			return false;
		}
		ModConfig.Hud hud = app.config().hud;
		HudRenderer.Box box = box();
		hud.x = Math.clamp((event.x() - grabX) / Math.max(1, width - box.width() * hud.scale), 0, 1);
		hud.y = Math.clamp((event.y() - grabY) / Math.max(1, height - box.height() * hud.scale), 0, 1);
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		dragging = false;
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (!overHud(x, y)) {
			return false;
		}
		ModConfig.Hud hud = app.config().hud;
		hud.scale = Math.clamp(Math.round((hud.scale + Math.signum(scrollY) * 0.1) * 10) / 10.0, 0.5, 3);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.isCycleFocus()) {
			ui.cycleFocus(event.hasShiftDown() ? -1 : 1);
			return true;
		}
		Ui.Hit hit = ui.focused();
		if (event.isConfirmation() && hit != null) {
			hit.action().accept(0);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void removed() {
		app.saveConfig();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}
}
