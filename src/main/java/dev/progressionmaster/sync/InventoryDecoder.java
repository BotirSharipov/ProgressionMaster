package dev.progressionmaster.sync;

import dev.progressionmaster.profile.OwnedItem;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/** Decodes the item lists of an imported profile: base64, then gzip, then NBT with one entry per slot. */
public final class InventoryDecoder {
	private InventoryDecoder() {
	}

	/** @return items in slot order; empty slots are left out */
	public static List<OwnedItem> decode(String base64) throws IOException {
		if (base64.isBlank()) {
			return List.of();
		}
		byte[] raw;
		try {
			raw = Base64.getMimeDecoder().decode(base64);
		} catch (IllegalArgumentException e) {
			throw new IOException("Item data is not valid base64", e);
		}
		List<OwnedItem> out = new ArrayList<>();
		if (!(Nbt.read(raw).get("i") instanceof List<?> slots)) {
			throw new IOException("Item data has no item list");
		}
		for (int i = 0; i < slots.size(); i++) {
			if (slots.get(i) instanceof Map<?, ?> slot && slot.get("tag") instanceof Map<?, ?> tag && tag.get("ExtraAttributes") instanceof Map<?, ?> extra) {
				@SuppressWarnings("unchecked")
				OwnedItem item = OwnedItem.from((Map<String, Object>) extra, i);
				if (item != null) {
					out.add(item);
				}
			}
		}
		return out;
	}
}
