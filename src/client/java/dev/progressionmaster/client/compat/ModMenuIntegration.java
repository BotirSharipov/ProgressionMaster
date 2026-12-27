package dev.progressionmaster.client.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.progressionmaster.client.ProgressionMasterClient;
import dev.progressionmaster.client.ui.MainScreen;
import dev.progressionmaster.client.ui.PageId;

/** Only loaded by Mod Menu; nothing else may reference its classes. */
public final class ModMenuIntegration implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> new MainScreen(parent, ProgressionMasterClient.app()).show(PageId.SETTINGS);
	}
}
