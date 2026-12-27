package dev.progressionmaster.client.ui;

import com.google.common.collect.ImmutableListMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import dev.progressionmaster.client.ProgressionMasterClient;
import dev.progressionmaster.data.ItemInfo;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ResolvableProfile;

/** Builds display stacks once. SkyBlock's own models are used when its server resource pack is loaded. */
final class Icons {
	private static final int LIMIT = 1500;
	private static final Map<String, ItemStack> CACHE = new LinkedHashMap<>(256, 0.75f, true) {
		private static final long serialVersionUID = 1L;

		@Override
		protected boolean removeEldestEntry(Map.Entry<String, ItemStack> eldest) {
			return size() > LIMIT;
		}
	};

	private Icons() {
	}

	/** Called when the screen opens, because the server resource pack may have been loaded since. */
	static void reset() {
		CACHE.clear();
	}

	/** @param icon a SkyBlock item id, or a vanilla id with the "minecraft:" prefix */
	static ItemStack of(String icon) {
		return CACHE.computeIfAbsent(icon, k -> {
			if (k.startsWith("minecraft:")) {
				return create(new ItemInfo.Icon(k.substring(10), null, null, null));
			}
			ItemInfo i = ProgressionMasterClient.app().data.item(k);
			return create(i == null || i.icon() == null ? new ItemInfo.Icon("paper", null, null, null) : i.icon());
		});
	}

	private static ItemStack create(ItemInfo.Icon icon) {
		Identifier id = Identifier.tryParse("minecraft:" + icon.item());
		ItemStack stack = new ItemStack(id == null ? Items.PAPER : BuiltInRegistries.ITEM.getOptional(id).filter(i -> i != Items.AIR).orElse(Items.PAPER));
		if (icon.color() != null) {
			stack.set(DataComponents.DYED_COLOR, new DyedItemColor(icon.color()));
		}
		if (icon.skin() != null) {
			String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + icon.skin() + "\"}}}";
			String value = Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
			UUID uuid = UUID.nameUUIDFromBytes(icon.skin().getBytes(StandardCharsets.UTF_8));
			stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(uuid, "progression",
					new PropertyMap(ImmutableListMultimap.of("textures", new Property("textures", value))))));
		}
		Identifier model = icon.model() == null ? null : Identifier.tryParse(icon.model());
		if (model != null && Minecraft.getInstance().getResourceManager().getResource(model.withPath(p -> "items/" + p + ".json")).isPresent()) {
			stack.set(DataComponents.ITEM_MODEL, model);
		}
		return stack;
	}
}
