package xyz.agartha.helper;

import java.nio.file.Path;

/** What the shared helper code needs from the mod loader it runs on. */
public interface Loader {
	/** Version of the Agartha mod, as the server compares it. */
	String version();

	Path configDir();

	/** Whether the connected server has the Agartha plugin. Only called while connected. */
	boolean serverListens();

	void send(Wire wire);
}
