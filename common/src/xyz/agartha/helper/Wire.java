package xyz.agartha.helper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** A UTF-8 JSON message on one of the {@code agartha:*} channels shared with the server plugin. */
public record Wire(Type<Wire> type, String json) implements CustomPacketPayload {
	/** Client to server: pack version, sent once after joining. */
	public static final Type<Wire> HELLO = channel("hello");
	/** Client to server: a button the player clicked on a server panel. */
	public static final Type<Wire> CLICK = channel("click");
	/** Server to client: opens a panel. */
	public static final Type<Wire> PANEL = channel("panel");
	/** Server to client: shows a short notice in the corner. */
	public static final Type<Wire> NOTICE = channel("notice");

	/** Server to client: the addresses the server can be reached at, for the join button. */
	public static final Type<Wire> ROUTES = channel("routes");

	/** Client to server: the name of a dance whose movements the player wants to see. */
	public static final Type<Wire> PREVIEW = channel("preview");
	/** Server to client: the movements of one dance. */
	public static final Type<Wire> DANCE = channel("dance");

	private static final int MAX_BYTES = 30_000;
	/** Long dances take about 70,000 bytes as text. */
	private static final int MAX_DANCE_BYTES = 400_000;

	private static Type<Wire> channel(String name) {
		return new Type<>(Identifier.fromNamespaceAndPath("agartha", name));
	}

	public static StreamCodec<FriendlyByteBuf, Wire> codec(Type<Wire> type) {
		return StreamCodec.of(
			(buf, wire) -> buf.writeBytes(wire.json.getBytes(StandardCharsets.UTF_8)),
			buf -> {
				int size = buf.readableBytes();
				if (size > (type == DANCE ? MAX_DANCE_BYTES : MAX_BYTES)) throw new IllegalArgumentException("Agartha message too large: " + size);
				byte[] bytes = new byte[size];
				buf.readBytes(bytes);
				return new Wire(type, new String(bytes, StandardCharsets.UTF_8));
			});
	}

	JsonObject parse() {
		return JsonParser.parseString(json).getAsJsonObject();
	}
}
