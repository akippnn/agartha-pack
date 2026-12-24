package xyz.agartha.helper;

import com.google.gson.JsonObject;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/**
 * The movements of dances, for showing them before they are started. The server has them all and sends one at a time, so
 * the next is only asked for once the last one came or took too long. Kept until the player leaves the server.
 */
final class DancePreviews {
	private static final int KEPT = 64;
	private static final long PATIENCE_MS = 3000;
	private static final byte[] NONE = {};

	private final Loader loader;
	private final Map<String, byte[]> known = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
			return size() > KEPT;
		}
	};
	private ClientPacketListener server;
	private String asked;
	private long askedAt;

	DancePreviews(Loader loader) {
		this.loader = loader;
	}

	/**
	 * Asks for the first of these dances that is not here yet. Call this again while they are still wanted.
	 *
	 * @param format the version of Emotecraft's animation format that this game reads
	 */
	void want(List<String> names, int format) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection != server) {
			server = connection;
			known.clear();
			asked = null;
		}
		if (connection == null || !loader.serverListens(Wire.PREVIEW)) return;
		long now = System.currentTimeMillis();
		if (asked != null) {
			if (now - askedAt < PATIENCE_MS) return;
			known.put(asked, NONE);
			asked = null;
		}
		for (String name : names) {
			if (name.isEmpty() || known.containsKey(name)) continue;
			asked = name;
			askedAt = now;
			JsonObject request = new JsonObject();
			request.addProperty("name", name);
			request.addProperty("format", format);
			loader.send(new Wire(Wire.PREVIEW, request.toString()));
			return;
		}
	}

	/** Takes the server's answer, which has no data if it cannot show that dance. */
	void receive(JsonObject answer) {
		String name = answer.get("name").getAsString();
		known.put(name, answer.has("data") ? Base64.getDecoder().decode(answer.get("data").getAsString()) : NONE);
		if (name.equals(asked)) asked = null;
	}

	/** The movements in Emotecraft's format, or null if they are not here. */
	byte[] of(String name) {
		byte[] data = known.get(name);
		return data == null || data.length == 0 ? null : data;
	}
}
