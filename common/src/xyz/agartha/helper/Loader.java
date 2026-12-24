package xyz.agartha.helper;

import java.nio.file.Path;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** What the shared helper code needs from the mod loader it runs on. */
public interface Loader {
	/** Version of the Agartha mod, as the server compares it. */
	String version();

	Path configDir();

	/** The name in the release's file names, such as fabric. */
	String name();

	/** The file of this mod, or null if it was not loaded from a file of its own. */
	Path file();

	/** Whether the connected server has the Agartha plugin. Only called while connected. */
	default boolean serverListens() {
		return serverListens(Wire.HELLO);
	}

	/** Whether a plugin of the connected server takes messages on this channel. Only called while connected. */
	boolean serverListens(CustomPacketPayload.Type<Wire> channel);

	void send(Wire wire);
}
