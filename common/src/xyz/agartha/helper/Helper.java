package xyz.agartha.helper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client half of the Agartha helper, shared by both mod loaders. It reports the pack version, shows panels and
 * notices the server sends, and adds a join button to the title screen. It never downloads files, and the only
 * command it runs is {@code /menu}, when the player presses the menu key. Call it from the client thread only.
 */
public final class Helper {
	private static final Logger LOGGER = LoggerFactory.getLogger("agartha");
	private static final String DEFAULT_ADDRESS = "agartha-mc";
	private static final SystemToast.SystemToastId NOTICE_TOAST = new SystemToast.SystemToastId(8000L);

	public final KeyMapping menuKey = new KeyMapping("key.agartha.menu", InputConstants.KEY_J, KeyMapping.Category.MULTIPLAYER);
	private final Loader loader;
	private boolean helloSent;

	public Helper(Loader loader) {
		this.loader = loader;
	}

	/** Runs every client tick. The version is sent once per connection, as soon as the server announces its channels. */
	public void tick(Minecraft client) {
		boolean pressed = false;
		while (menuKey.consumeClick()) pressed = true;
		if (client.getConnection() == null || client.player == null) {
			helloSent = false;
			return;
		}
		if (!loader.serverListens()) return;
		if (!helloSent) {
			helloSent = true;
			JsonObject hello = new JsonObject();
			hello.addProperty("version", loader.version());
			// Accounts from Mojang have random (version 4) ids; offline ones are derived from the name.
			hello.addProperty("paid", client.getUser().getProfileId().version() == 4);
			loader.send(new Wire(Wire.HELLO, hello.toString()));
		}
		if (pressed) client.getConnection().sendCommand("menu");
	}

	/** Handles a panel or notice. Malformed messages are logged and ignored. */
	public void receive(Wire wire) {
		Minecraft client = Minecraft.getInstance();
		try {
			JsonObject json = wire.parse();
			if (wire.type() == Wire.PANEL) {
				client.gui.setScreen(new PanelScreen(loader, json));
			} else if (wire.type() == Wire.NOTICE) {
				SystemToast.addOrUpdate(client.gui.toastManager(), NOTICE_TOAST,
					Component.literal(json.get("title").getAsString()), Component.literal(json.get("text").getAsString()));
			}
		} catch (RuntimeException e) {
			LOGGER.warn("Ignored a malformed message from the server", e);
		}
	}

	public Button joinButton(Screen titleScreen) {
		return Button.builder(Component.literal("Join Agartha"), button -> join(titleScreen))
			.bounds(titleScreen.width - 104, 4, 100, 20).build();
	}

	private void join(Screen parent) {
		String address = address();
		ServerData server = new ServerData("Agartha", address, ServerData.Type.OTHER);
		ConnectScreen.startConnecting(parent, Minecraft.getInstance(), ServerAddress.parseString(address), server, false, null);
	}

	/** Reads the join address from {@code config/agartha.json}, creating that file on first use. */
	private String address() {
		Path file = loader.configDir().resolve("agartha.json");
		try {
			if (Files.notExists(file)) {
				Files.writeString(file, "{\n  \"address\": \"" + DEFAULT_ADDRESS + "\"\n}\n");
			}
			String address = JsonParser.parseString(Files.readString(file)).getAsJsonObject().get("address").getAsString();
			if (ServerAddress.isValidAddress(address)) return address;
			LOGGER.warn("Invalid address in {}", file);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read {}", file, e);
		}
		return DEFAULT_ADDRESS;
	}
}
