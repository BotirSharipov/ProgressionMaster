package dev.progressionmaster.config;

import dev.progressionmaster.engine.BestiaryRanking;
import dev.progressionmaster.engine.Focus;
import dev.progressionmaster.engine.Weights;
import dev.progressionmaster.price.PriceService;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.function.UnaryOperator;

/** User settings. Every field has a safe default, and {@link #repaired} fixes hand-edited files. */
public final class ModConfig {
	public static final int SCHEMA = 3;

	/** Schema 2 adds profile import and the first-start guide, which players of earlier versions do not need. Schema 3 adds the automatic first import and the Bestiary ranking. */
	public static final List<UnaryOperator<JsonObject>> MIGRATIONS = List.of(o -> {
		o.addProperty("setupDone", true);
		return o;
	}, o -> o);

	public static final class Hud {
		public boolean enabled = true;
		public boolean onlyOnSkyBlock = true;
		public double x = 0.01;
		public double y = 0.3;
		public double scale = 1;
		public double opacity = 0.65;
		public boolean level = true;
		public boolean session = true;
		public boolean pinned = true;
		public boolean goal = true;
		public boolean suggestion;
		public boolean daily;
		public boolean bestiary = true;
	}

	public int schemaVersion = SCHEMA;
	public int uiScale;
	public boolean setupDone;
	/** Address of a ProgressionMaster backend; empty turns profile import off. */
	public String syncUrl = "";
	/** Imports a profile once by itself when it is played for the first time. */
	public boolean autoImport = true;
	public BestiaryRanking.Order bestiaryOrder = BestiaryRanking.Order.EASIEST;
	/** Allows saving menus for bug reports. */
	public boolean debug;
	public boolean reducedMotion;
	public boolean notifications = true;
	public boolean sounds;
	public boolean prices = true;
	public PriceService.AuctionSource auctions = PriceService.AuctionSource.COMMUNITY;
	public boolean election = true;
	public boolean trackItems = true;
	public Focus focus = Focus.BALANCED;
	public double weightXp = 1;
	public double weightCost = 1;
	public double weightClose = 1;
	public double weightUnlock = 1;
	public double weightStats = 1;
	public Hud hud = new Hud();

	public Weights weights() {
		return new Weights(weightXp, weightCost, weightClose, weightUnlock, weightStats);
	}

	public ModConfig repaired() {
		uiScale = Math.clamp(uiScale, 0, 8);
		if (auctions == null) auctions = PriceService.AuctionSource.COMMUNITY;
		if (focus == null) focus = Focus.BALANCED;
		if (bestiaryOrder == null) bestiaryOrder = BestiaryRanking.Order.EASIEST;
		if (hud == null) hud = new Hud();
		syncUrl = syncUrl == null ? "" : syncUrl.strip();
		weightXp = clamp(weightXp, 0, 2, 1);
		weightCost = clamp(weightCost, 0, 2, 1);
		weightClose = clamp(weightClose, 0, 2, 1);
		weightUnlock = clamp(weightUnlock, 0, 2, 1);
		weightStats = clamp(weightStats, 0, 2, 1);
		hud.x = clamp(hud.x, 0, 1, 0.01);
		hud.y = clamp(hud.y, 0, 1, 0.3);
		hud.scale = clamp(hud.scale, 0.5, 3, 1);
		hud.opacity = clamp(hud.opacity, 0, 1, 0.65);
		return this;
	}

	private static double clamp(double v, double min, double max, double fallback) {
		return Double.isFinite(v) ? Math.clamp(v, min, max) : fallback;
	}

	public static List<Focus> focuses() {
		return List.of(Focus.values());
	}
}
