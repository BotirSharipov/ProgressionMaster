package dev.progressionmaster.client.game;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.progressionmaster.track.MenuSnapshot;
import dev.progressionmaster.util.Text;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.jspecify.annotations.Nullable;

/** Copies the readable parts of item stacks into plain data. */
public final class ItemReader {
	private ItemReader() {
	}

	private static @Nullable CompoundTag tag(ItemStack stack) {
		CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
		return custom == null ? null : custom.copyTag();
	}

	/** SkyBlock stores its item id in the custom data component. */
	public static @Nullable String skyblockId(ItemStack stack) {
		CompoundTag t = stack.isEmpty() ? null : tag(stack);
		String id = t == null ? "" : t.getStringOr("id", "");
		return id.isEmpty() ? null : id;
	}

	private static MenuSnapshot.@Nullable Pet pet(ItemStack stack) {
		CompoundTag t = tag(stack);
		String info = t == null ? "" : t.getStringOr("petInfo", "");
		if (info.isEmpty()) {
			return null;
		}
		try {
			JsonObject o = JsonParser.parseString(info).getAsJsonObject();
			return new MenuSnapshot.Pet(o.get("type").getAsString(), o.get("tier").getAsString());
		} catch (JsonParseException | IllegalStateException | NullPointerException | UnsupportedOperationException e) {
			return null;
		}
	}

	public static MenuSnapshot snapshot(Component title, AbstractContainerMenu menu, Container playerInventory) {
		List<MenuSnapshot.Slot> slots = new ArrayList<>();
		for (Slot slot : menu.slots) {
			ItemStack stack = slot.getItem();
			if (slot.container == playerInventory || stack.isEmpty()) {
				continue;
			}
			ItemLore lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
			slots.add(new MenuSnapshot.Slot(slot.index, BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath(), skyblockId(stack), pet(stack),
					Text.clean(stack.getHoverName().getString()), lore.lines().stream().map(l -> Text.clean(l.getString())).toList()));
		}
		return new MenuSnapshot(title.getString(), slots);
	}
}
