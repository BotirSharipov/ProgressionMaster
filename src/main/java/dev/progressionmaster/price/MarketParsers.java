package dev.progressionmaster.price;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/** Parses market responses, keeping only ids the dataset refers to. Malformed input raises an IOException. */
public final class MarketParsers {
	public record AuctionPage(int totalPages, long lastUpdated) {
	}

	private MarketParsers() {
	}

	/** Uses the instant-buy price; products with no sell offers report 0 and are skipped. */
	public static Map<String, Double> bazaar(String json, Set<String> wanted) throws IOException {
		return guard(() -> {
			JsonObject root = object(json);
			requireSuccess(root);
			JsonObject products = root.getAsJsonObject("products");
			Map<String, Double> out = new HashMap<>();
			for (String id : wanted) {
				if (products.get(id) instanceof JsonObject product) {
					put(out, id, product.getAsJsonObject("quick_status").get("buyPrice").getAsDouble());
				}
			}
			return out;
		});
	}

	public static Map<String, Double> lowestBinMap(String json, Set<String> wanted) throws IOException {
		return guard(() -> {
			JsonObject root = object(json);
			Map<String, Double> out = new HashMap<>();
			for (String id : wanted) {
				JsonElement e = root.get(id);
				if (e != null && e.isJsonPrimitive()) {
					put(out, id, e.getAsDouble());
				}
			}
			if (root.isEmpty()) {
				throw new JsonParseException("empty price list");
			}
			return out;
		});
	}

	/** Merges one page of the official auction listing into {@code into}. */
	public static AuctionPage auctions(String json, Set<String> wanted, Map<String, Double> into) throws IOException {
		return guard(() -> {
			JsonObject root = object(json);
			requireSuccess(root);
			for (JsonElement e : root.getAsJsonArray("auctions")) {
				JsonObject a = e.getAsJsonObject();
				if (!a.has("bin") || !a.get("bin").getAsBoolean() || a.has("claimed") && a.get("claimed").getAsBoolean()) {
					continue;
				}
				try {
					ItemBytes item = itemBytes(a.get("item_bytes").getAsString());
					if (item.id != null && wanted.contains(item.id)) {
						double each = a.get("starting_bid").getAsDouble() / Math.max(1, item.count);
						if (each > 0) {
							into.merge(item.id, each, Math::min);
						}
					}
				} catch (IOException | IllegalArgumentException ignored) {
					// One undecodable listing must not discard the page.
				}
			}
			return new AuctionPage(root.get("totalPages").getAsInt(), root.get("lastUpdated").getAsLong());
		});
	}

	private interface Body<T> {
		T run() throws IOException;
	}

	private static <T> T guard(Body<T> body) throws IOException {
		try {
			return body.run();
		} catch (JsonParseException | IllegalStateException | NullPointerException | ClassCastException
				| UnsupportedOperationException | NumberFormatException e) {
			throw new IOException("Malformed response: " + e.getMessage(), e);
		}
	}

	private static JsonObject object(String json) {
		return JsonParser.parseString(json).getAsJsonObject();
	}

	private static void requireSuccess(JsonObject root) throws IOException {
		if (!root.has("success") || !root.get("success").getAsBoolean()) {
			throw new IOException("The API reported a failure");
		}
	}

	private static void put(Map<String, Double> out, String id, double price) {
		if (Double.isFinite(price) && price > 0) {
			out.put(id, price);
		}
	}

	// ---- minimal NBT reader: only the item count and ExtraAttributes.id are needed

	static final class ItemBytes {
		String id;
		int count = 1;
	}

	static ItemBytes itemBytes(String base64) throws IOException {
		ItemBytes out = new ItemBytes();
		try (DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(base64))))) {
			if (in.readByte() != 10) {
				throw new IOException("Not a compound tag");
			}
			in.readUTF();
			compound(in, "", out, 0);
		}
		return out;
	}

	private static void compound(DataInputStream in, String path, ItemBytes out, int depth) throws IOException {
		for (int type = in.readByte(); type != 0; type = in.readByte()) {
			payload(in, type, path + "/" + in.readUTF(), out, depth);
		}
	}

	private static void payload(DataInputStream in, int type, String path, ItemBytes out, int depth) throws IOException {
		if (depth > 64) {
			throw new IOException("NBT nested too deeply");
		}
		switch (type) {
			case 1 -> {
				byte b = in.readByte();
				if (path.equals("/i/Count")) {
					out.count = b;
				}
			}
			case 2 -> in.readShort();
			case 3 -> in.readInt();
			case 4 -> in.readLong();
			case 5 -> in.readFloat();
			case 6 -> in.readDouble();
			case 7 -> in.skipNBytes(Math.max(0, in.readInt()));
			case 8 -> {
				String s = in.readUTF();
				if (path.equals("/i/tag/ExtraAttributes/id")) {
					out.id = s;
				}
			}
			case 9 -> {
				int element = in.readByte();
				int n = in.readInt();
				if (element == 0) {
					return;
				}
				for (int k = 0; k < n; k++) {
					payload(in, element, path, out, depth + 1);
				}
			}
			case 10 -> compound(in, path, out, depth + 1);
			case 11 -> in.skipNBytes(4L * Math.max(0, in.readInt()));
			case 12 -> in.skipNBytes(8L * Math.max(0, in.readInt()));
			default -> throw new IOException("Unknown NBT tag " + type);
		}
	}
}
