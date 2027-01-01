package dev.progressionmaster.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.progressionmaster.client.App;
import dev.progressionmaster.client.ProgressionMasterClient;
import dev.progressionmaster.client.View;
import dev.progressionmaster.data.Objective;
import dev.progressionmaster.price.PriceService;
import dev.progressionmaster.profile.ProfileData;
import dev.progressionmaster.util.Fmt;
import java.net.URI;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Window shell: header, navigation, input routing and the detail panel. Pages only draw their own content. */
public final class MainScreen extends Screen {
	private static final int SIDEBAR = 118;
	private static final int HEADER = 24;
	private static final int DETAILS = 196;
	/** Remembered between openings within a session. */
	private static PageId lastPage = PageId.OVERVIEW;
	private static final Set<String> CLOSED = new HashSet<>();

	private record Menu(int x, int y, int w, List<String> options, int current, IntConsumer pick, Ui.Scroll scroll) {
	}

	final App app;
	final Ui ui = new Ui(Minecraft.getInstance().font);
	private final @Nullable Screen parent;
	// Declared before the panels, which register their fields while they are created.
	private final Map<String, EditBox> fields = new LinkedHashMap<>();
	private final Map<PageId, Page> pages = new EnumMap<>(PageId.class);
	private final DetailPanel details = new DetailPanel(this);
	private final Ui.Scroll nav = new Ui.Scroll();
	private PageId page = lastPage;
	private @Nullable Objective selected;
	private @Nullable Menu menu;
	private Ui.@Nullable Scroll activeScroll;
	private Ui.@Nullable Scroll hoveredScroll;
	private double scale = 1;
	private int w;
	private int h;
	private String notice = "";
	private long noticeUntil;

	public MainScreen(@Nullable Screen parent, App app) {
		super(Component.literal("ProgressionMaster"));
		this.parent = parent;
		this.app = app;
		Icons.reset();
		app.invalidate();
		field("search", "Search everything", "Search everything", 64, s -> {
			if (!s.isBlank() && page != PageId.SEARCH) {
				page = PageId.SEARCH;
				selected = null;
			}
		});
		field("filter", "Filter this list", "Filter this list", 64, s -> {
		});
	}

	private Page page(PageId id) {
		return pages.computeIfAbsent(id, k -> switch (k) {
			case OVERVIEW -> new OverviewPage(this);
			case RECOMMEND -> new RecommendPage(this);
			case GOALS -> new GoalsPage(this);
			case SCHEDULE -> new SchedulePage(this);
			case LEVELS -> new LevelsPage(this);
			case GUIDE -> new GuidePage(this);
			case PLAYERS -> new PlayerPage(this);
			case EQUIPMENT -> new EquipmentPage(this);
			case ECONOMY -> new EconomyPage(this);
			case SYNC -> new SyncPage(this);
			case SETTINGS -> new SettingsPage(this);
			case SEARCH -> new SearchPage(this);
			case BESTIARY -> new BestiaryPage(this);
			default -> new CategoryPage(this, k.category);
		});
	}

	public MainScreen show(PageId target) {
		page = target;
		lastPage = target == PageId.SEARCH ? lastPage : target;
		selected = null;
		menu = null;
		ui.focus = null;
		fields.get("filter").setValue("");
		blurFields();
		page(target).opened();
		return this;
	}

	public MainScreen search(String text) {
		show(PageId.SEARCH);
		fields.get("search").setValue(text);
		fields.get("search").setFocused(true);
		return this;
	}

	public void select(@Nullable Objective o) {
		selected = o;
		details.opened();
	}

	@Nullable Objective selected() {
		return selected;
	}

	/** Whether someone else's progression is on screen, which cannot be edited. */
	boolean foreign() {
		return page == PageId.PLAYERS && app.checking() != null;
	}

	public void notice(String text) {
		notice = text;
		noticeUntil = System.currentTimeMillis() + 4000;
	}

	// ---- fields and menus

	EditBox field(String key, String label, String hint, int max, Consumer<String> changed) {
		return fields.computeIfAbsent(key, k -> {
			EditBox box = new EditBox(Minecraft.getInstance().font, 0, 0, 100, 10, Component.literal(label));
			box.setMaxLength(max);
			box.setBordered(false);
			box.setTextColor(Theme.TEXT);
			box.setHint(Component.literal(hint).withColor(Theme.FAINT));
			box.setResponder(changed);
			return box;
		});
	}

	String fieldText(String key) {
		EditBox b = fields.get(key);
		return b == null ? "" : b.getValue();
	}

	void setField(String key, String value) {
		EditBox b = fields.get(key);
		if (b != null) {
			b.setValue(value);
			b.moveCursorToStart(false);
		}
	}

	void drawField(String key, int x, int y, int width) {
		EditBox box = fields.get(key);
		ui.panel(x, y, width, 14, Theme.WELL);
		ui.frame(x, y, width, 14, box.isFocused() ? ui.accent : Theme.LINE);
		box.setX(x + 6);
		box.setY(y + 3);
		box.setWidth(width - 12);
		ui.hit("field:" + key, x, y, width, 14, box.getMessage().getString(), b -> {
			blurFields();
			box.setFocused(true);
		});
		box.extractRenderState(ui.g, ui.mx, ui.my, 0);
	}

	private void blurFields() {
		fields.values().forEach(b -> b.setFocused(false));
	}

	private @Nullable EditBox focusedField() {
		return fields.values().stream().filter(EditBox::isFocused).findFirst().orElse(null);
	}

	/** Opens a list of choices below the control that was just clicked. */
	void menu(int x, int width, int ignored, List<String> options, int current, IntConsumer pick) {
		int height = Math.min(options.size() * 14 + 6, h - HEADER - 20);
		menu = new Menu(Math.clamp(x, 4, Math.max(4, w - width - 4)), Math.clamp(ui.my + 8, HEADER, Math.max(HEADER, h - height - 6)), width, options, current, pick, new Ui.Scroll());
	}

	void openWiki(String title) {
		String t = title.replace(' ', '_');
		try {
			ConfirmLinkScreen.confirmLinkNow(this, new URI("https", "hypixelskyblock.minecraft.wiki", "/w/" + t, null));
		} catch (java.net.URISyntaxException e) {
			notice("This page has no valid link");
		}
	}

	/** Pages report their scroll areas so the wheel and paging keys know where to go. */
	void scrollArea(Ui.Scroll s, int x, int y, int width, int height) {
		if (activeScroll == null) {
			activeScroll = s;
		}
		if (ui.hover(x, y, width, height)) {
			hoveredScroll = s;
		}
	}

	// ---- drawing

	/** Picks its own whole-pixel size, so text stays sharp while a large GUI scale still leaves room for content. */
	private void layout() {
		int gui = Math.max(1, minecraft.getWindow().getGuiScale());
		int pw = width * gui;
		int ph = height * gui;
		int auto = 1;
		for (int p = 1; p <= 8; p++) {
			if (pw / p >= 600 && ph / p >= 330) {
				auto = p;
			}
		}
		if (auto == 1 && pw / 2 >= 420 && ph / 2 >= 230) {
			auto = 2;
		}
		int pixels = app.config().uiScale == 0 ? auto : Math.min(app.config().uiScale, Math.max(1, Math.min(pw / 400, ph / 220)));
		scale = (double) pixels / gui;
		w = (int) Math.ceil(width / scale);
		h = (int) Math.ceil(height / scale);
	}

	@Override
	protected void init() {
		layout();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		if (minecraft.level == null) {
			extractPanorama(graphics, delta);
		}
		graphics.fill(0, 0, width, height, Theme.BACKDROP);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		layout();
		hoveredScroll = null;
		activeScroll = null;
		ui.begin(graphics, scale, mouseX, mouseY);
		ui.accent = page.accent();
		// An open menu must not let hover effects or clicks through.
		int realX = ui.mx;
		if (menu != null) {
			ui.mx = -1000;
		}
		sidebar();
		int x = SIDEBAR + 8;
		int y = HEADER + 7;
		int cw = w - x - 8;
		int ch = h - y - 7;
		Page current = page(page);
		View v = current.view(app.view());
		if (v == null && !current.drawsWithoutView()) {
			ui.text("Reading your progress...", x, y + 4, Theme.MUTED);
		} else {
			boolean split = cw >= DETAILS + 230;
			if (selected == null || v == null) {
				current.draw(v, x, y, cw, ch);
			} else if (!split) {
				details.draw(v, selected, x, y, cw, ch);
			} else {
				int content = cw - DETAILS - 7;
				current.draw(v, x, y, content, ch);
				// The page may have closed the details.
				if (selected != null) {
					details.draw(v, selected, x + content + 7, y, DETAILS, ch);
				}
			}
		}
		header();
		ui.mx = realX;
		if (menu != null) {
			drawMenu(menu);
		}
		if (System.currentTimeMillis() < noticeUntil) {
			int nw = ui.font.width(notice) + 18;
			ui.panel(x + (cw - nw) / 2, h - 28, nw, 18, Theme.mix(Theme.RAISED, ui.accent, 0.3));
			ui.textCenter(notice, x + cw / 2, h - 23, Theme.TEXT);
		}
		ui.end();
	}

	private void drawMenu(Menu m) {
		int height = Math.min(m.options.size() * 14 + 6, h - HEADER - 20);
		ui.g.nextStratum();
		ui.hit("menu-backdrop", 0, 0, w, h, "Close menu", b -> menu = null);
		ui.panel(m.x - 1, m.y - 1, m.w + 2, height + 2, Theme.LINE);
		ui.panel(m.x, m.y, m.w, height, Theme.RAISED);
		activeScroll = m.scroll;
		hoveredScroll = m.scroll;
		int top = ui.beginScroll(m.scroll, m.x, m.y + 3, m.w, height - 6);
		for (int i = 0; i < m.options.size(); i++) {
			int row = top + i * 14;
			int index = i;
			boolean hovered = ui.hit("menu:" + i, m.x + 2, row, m.w - 6, 14, m.options.get(i), b -> {
				menu = null;
				m.pick.accept(index);
			});
			if (hovered) {
				ui.panel(m.x + 2, row, m.w - 6, 14, Theme.HOVER);
			}
			ui.text(ui.fit(m.options.get(i), m.w - 16), m.x + 8, row + 3, i == m.current ? ui.accent : Theme.TEXT);
		}
		ui.endScroll(m.scroll, m.x, m.y + 3, m.w, height - 6, m.options.size() * 14);
	}

	private void header() {
		ui.g.fill(0, 0, w, HEADER, Theme.BASE);
		ui.g.fill(0, HEADER - 1, w, HEADER, Theme.LINE);
		ui.g.item(Icons.of("minecraft:recovery_compass"), 6, 4);
		ui.text("ProgressionMaster", 25, 8, Theme.TEXT);

		int right = w - 7;
		ui.button("close", "Close", right - 34, 5, 34, 14, false, null, this::onClose);
		right -= 38;
		ProfileData p = app.profile();
		String name = app.profiles.hasProfile() ? p.name + (p.mode == dev.progressionmaster.profile.GameMode.CLASSIC ? "" : ", " + p.mode.label()) : "No profile";
		int pw = Math.min(120, ui.font.width(name) + 12);
		int px = right - pw;
		ui.button("profile", name, px, 5, pw, 14, false, app.profiles.tracking() ? "Tracking this profile" : "Progress is recorded once SkyBlock names your profile. Click to view another one.", () -> {
			List<ProfileData> all = app.profiles.all();
			if (all.isEmpty()) {
				show(PageId.SETTINGS);
				notice("Join SkyBlock, or name a profile here");
				return;
			}
			menu(px, 120, 0, all.stream().map(d -> d.name + " (" + d.mode.label() + ")").toList(), all.indexOf(p), i -> {
				app.viewProfile(all.get(i).key);
				selected = null;
			});
		});
		right = px - 6;
		String sync = sync();
		int fieldX = Math.max(SIDEBAR + 8, right - 170);
		int sw = ui.font.width(sync);
		if (fieldX - sw - 10 > SIDEBAR + 4) {
			boolean hovered = ui.hit("sync", fieldX - sw - 12, 5, sw + 8, 14, "Synchronisation. " + sync, b -> show(PageId.SETTINGS));
			ui.text(sync, fieldX - sw - 8, 8, app.profiles.tracking() ? Theme.DONE : Theme.FAINT);
			if (hovered) {
				ui.tooltip(app.lastMenu().isEmpty() ? "Open SkyBlock menus to read your progress. SkyBlock Leveling > Ways to Level Up covers the most."
						: "Last read: " + app.lastMenu() + ", " + Fmt.ago(System.currentTimeMillis() - app.lastSync()));
			}
		}
		drawField("search", fieldX, 5, right - fieldX);
	}

	private String sync() {
		if (app.config().prices && app.prices.status() == PriceService.Status.FAILED) {
			return "Prices failed";
		}
		return app.profiles.tracking() ? "Tracking" : "Not tracking";
	}

	private void sidebar() {
		ui.g.fill(0, HEADER, SIDEBAR, h, Theme.BASE);
		ui.g.fill(SIDEBAR - 1, HEADER, SIDEBAR, h, Theme.LINE);
		View v = app.view();
		int y0 = HEADER + 3;
		int area = h - y0 - 2;
		if (ui.hover(0, y0, SIDEBAR, area)) {
			hoveredScroll = nav;
		}
		int top = ui.beginScroll(nav, 0, y0, SIDEBAR - 1, area);
		int y = top;
		String group = "";
		for (PageId p : PageId.values()) {
			if (p == PageId.SEARCH) {
				continue;
			}
			if (!p.group.equals(group)) {
				group = p.group;
				String g = group;
				boolean closed = CLOSED.contains(g);
				boolean hovered = ui.hit("group:" + g, 4, y, SIDEBAR - 10, 14, g + (closed ? ", collapsed" : ", expanded"), b -> {
					if (!CLOSED.remove(g)) {
						CLOSED.add(g);
					}
				});
				ui.text(group, 8, y + 4, hovered ? Theme.TEXT : Theme.FAINT);
				ui.textRight(closed ? "+" : "-", SIDEBAR - 12, y + 4, Theme.FAINT);
				y += 15;
			}
			if (CLOSED.contains(p.group)) {
				continue;
			}
			boolean active = p == page;
			boolean hovered = ui.hit("nav:" + p, 4, y, SIDEBAR - 10, 15, p.label, b -> show(p));
			double lit = ui.animate("nav:" + p, active ? 1 : hovered ? 0.45 : 0, 0);
			if (lit > 0) {
				ui.panel(4, y, SIDEBAR - 10, 15, Theme.alpha(Theme.RAISED, lit));
			}
			ui.g.fill(8, y + 5, 11, y + 10, active || hovered ? p.accent() : Theme.mix(Theme.BASE, p.accent(), 0.55));
			ui.text(p.label, 16, y + 4, active || hovered ? Theme.TEXT : Theme.MUTED);
			if (p.category != null && v != null) {
				var t = v.progress.totals(p.category);
				if (t.tiersDone() > 0) {
					String s = (int) Math.floor(t.fraction() * 100) + "%";
					if (ui.font.width(p.label) + ui.font.width(s) + 26 < SIDEBAR - 8) {
						ui.textRight(s, SIDEBAR - 10, y + 4, Theme.FAINT);
					}
				}
			}
			y += 16;
		}
		ui.endScroll(nav, 0, y0, SIDEBAR - 1, area, y - top + 4);
	}

	// ---- input

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double x = event.x() / scale;
		double y = event.y() / scale;
		EditBox before = focusedField();
		blurFields();
		ui.focus = null;
		Ui.Hit hit = ui.hitAt(x, y);
		if (hit == null) {
			return false;
		}
		hit.action().accept(event.button());
		EditBox now = focusedField();
		if (now != null) {
			now.mouseClicked(new MouseButtonEvent(x, y, event.buttonInfo()), doubleClick && now == before);
			now.setFocused(true);
		} else {
			minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
		}
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		Ui.Scroll target = hoveredScroll != null ? hoveredScroll : activeScroll;
		if (target == null) {
			return false;
		}
		target.by(-scrollY * 36);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		EditBox field = focusedField();
		if (event.isEscape()) {
			if (menu != null) {
				menu = null;
			} else if (field != null) {
				field.setFocused(false);
			} else if (selected != null) {
				selected = null;
			} else {
				onClose();
			}
			return true;
		}
		if (event.isCycleFocus()) {
			blurFields();
			Ui.Hit hit = ui.cycleFocus(event.hasShiftDown() ? -1 : 1);
			if (hit != null) {
				minecraft.getNarrator().saySystemNow(hit.label());
			}
			return true;
		}
		if (field != null) {
			if (event.isConfirmation()) {
				field.setFocused(false);
				page(page).submitted(fields.entrySet().stream().filter(e -> e.getValue() == field).map(Map.Entry::getKey).findFirst().orElse(""));
				return true;
			}
			return field.keyPressed(event) || true;
		}
		if (event.isConfirmation() || event.key() == InputConstants.KEY_SPACE) {
			Ui.Hit hit = ui.focused();
			if (hit != null) {
				hit.action().accept(0);
				return true;
			}
		}
		if (event.hasControlDown() && event.key() == InputConstants.KEY_F) {
			fields.get("search").setFocused(true);
			return true;
		}
		Ui.Scroll s = activeScroll;
		if (s != null) {
			double amount = switch (event.key()) {
				case InputConstants.KEY_UP -> -ObjectiveList.ROW;
				case InputConstants.KEY_DOWN -> ObjectiveList.ROW;
				case InputConstants.KEY_PAGEUP -> -s.view;
				case InputConstants.KEY_PAGEDOWN -> s.view;
				case InputConstants.KEY_HOME -> -1e9;
				case InputConstants.KEY_END -> 1e9;
				default -> 0;
			};
			if (amount != 0) {
				s.by(amount);
				return true;
			}
		}
		if (ProgressionMasterClient.openKey().matches(event)) {
			onClose();
			return true;
		}
		return false;
	}

	@Override
	public boolean charTyped(CharacterEvent event) {
		EditBox field = focusedField();
		return field != null && field.charTyped(event);
	}

	@Override
	public boolean preeditUpdated(@Nullable PreeditEvent event) {
		EditBox field = focusedField();
		return field != null && field.preeditUpdated(event);
	}

	@Override
	protected void updateNarrationState(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, Component.literal("ProgressionMaster, " + page.label));
		output.add(NarratedElementType.USAGE, Component.literal("Press Tab to move between controls and Enter to use one"));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void removed() {
		app.saveConfig();
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}
}
