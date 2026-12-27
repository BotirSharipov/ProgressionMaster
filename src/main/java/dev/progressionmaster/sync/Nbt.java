package dev.progressionmaster.sync;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Small reader for the NBT format, with limits so a broken or hostile file cannot exhaust memory. */
public final class Nbt {
	private static final int MAX_DEPTH = 64;
	private static final int MAX_NODES = 2_000_000;
	private static final int MAX_BYTES = 32 * 1024 * 1024;

	private final DataInputStream in;
	private int nodes;

	private Nbt(DataInputStream in) {
		this.in = in;
	}

	/** Reads a gzipped compound. Lists become {@link List}, compounds {@link Map}, arrays their length. */
	public static Map<String, Object> read(byte[] gzipped) throws IOException {
		byte[] raw;
		try (GZIPInputStream zip = new GZIPInputStream(new ByteArrayInputStream(gzipped))) {
			raw = zip.readNBytes(MAX_BYTES + 1);
		}
		if (raw.length > MAX_BYTES) {
			throw new IOException("Item data is too large");
		}
		try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw))) {
			if (in.readByte() != 10) {
				throw new IOException("Not a compound tag");
			}
			in.readUTF();
			return new Nbt(in).compound(0);
		}
	}

	private Map<String, Object> compound(int depth) throws IOException {
		Map<String, Object> out = new LinkedHashMap<>();
		for (int type = in.readByte(); type != 0; type = in.readByte()) {
			String name = in.readUTF();
			out.put(name, value(type, depth + 1));
		}
		return out;
	}

	private Object value(int type, int depth) throws IOException {
		if (depth > MAX_DEPTH || ++nodes > MAX_NODES) {
			throw new IOException("Item data is nested too deeply or too long");
		}
		return switch (type) {
			case 1 -> in.readByte();
			case 2 -> in.readShort();
			case 3 -> in.readInt();
			case 4 -> in.readLong();
			case 5 -> in.readFloat();
			case 6 -> in.readDouble();
			case 7 -> skip(1);
			case 8 -> in.readUTF();
			case 9 -> list(depth);
			case 10 -> compound(depth);
			case 11 -> skip(4);
			case 12 -> skip(8);
			default -> throw new IOException("Unknown tag type " + type);
		};
	}

	private int skip(int size) throws IOException {
		int n = in.readInt();
		if (n < 0) {
			throw new IOException("Negative array length");
		}
		in.skipNBytes((long) n * size);
		return n;
	}

	private List<Object> list(int depth) throws IOException {
		int type = in.readByte();
		int n = in.readInt();
		List<Object> out = new ArrayList<>(Math.clamp(n, 0, 1024));
		for (int i = 0; i < n; i++) {
			out.add(value(type, depth + 1));
		}
		return out;
	}
}
