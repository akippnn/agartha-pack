package xyz.agartha.helper;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ServerboundPlayChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client half of the Agartha helper. It reports the pack version, shows panels and notices the server
 * sends, and adds a join button to the title screen. It never downloads files or runs server commands.
 */
public final class AgarthaClient implements ClientModInitializer {
	static final Logger LOGGER = LoggerFactory.getLogger("agartha");
	private static final String DEFAULT_ADDRESS = "agartha-mc";
	private static final SystemToast.SystemToastId NOTICE_TOAST = new SystemToast.SystemToastId(8000L);

	private static boolean helloSent;

	@Override
	public void onInitializeClient() {
		PayloadTypeRegistry.serverboundPlay().register(Wire.HELLO, Wire.codec(Wire.HELLO));
		PayloadTypeRegistry.serverboundPlay().register(Wire.CLICK, Wire.codec(Wire.CLICK));
		PayloadTypeRegistry.clientboundPlay().register(Wire.PANEL, Wire.codec(Wire.PANEL));
		PayloadTypeRegistry.clientboundPlay().register(Wire.NOTICE, Wire.codec(Wire.NOTICE));

		ClientPlayNetworking.registerGlobalReceiver(Wire.PANEL, (wire, context) -> guarded(() ->
			context.client().gui.setScreen(new PanelScreen(wire.parse()))));
		ClientPlayNetworking.registerGlobalReceiver(Wire.NOTICE, (wire, context) -> guarded(() -> {
			JsonObject notice = wire.parse();
			SystemToast.addOrUpdate(context.client().gui.toastManager(), NOTICE_TOAST,
				Component.literal(notice.get("title").getAsString()),
				Component.literal(notice.get("text").getAsString()));
		}));
		// The server may announce its channels before or after the join event, so either one can come first.
		ClientPlayConnectionEvents.INIT.register((listener, client) -> helloSent = false);
		ClientPlayConnectionEvents.JOIN.register((listener, sender, client) -> hello());
		ServerboundPlayChannelEvents.REGISTER.register((listener, sender, client, channels) -> client.execute(AgarthaClient::hello));
		KeyMapping menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.agartha.menu", InputConstants.KEY_J, KeyMapping.Category.MULTIPLAYER));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (menuKey.consumeClick()) {
				if (client.getConnection() != null && ClientPlayNetworking.canSend(Wire.HELLO)) client.getConnection().sendCommand("menu");
			}
		});
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof TitleScreen) {
				Screens.getWidgets(screen).add(Button.builder(Component.literal("Join Agartha"), button -> join(client, screen))
					.bounds(width - 104, 4, 100, 20).build());
			}
		});
	}

	private static void hello() {
		if (helloSent || Minecraft.getInstance().getConnection() == null || !ClientPlayNetworking.canSend(Wire.HELLO)) return;
		helloSent = true;
		JsonObject hello = new JsonObject();
		hello.addProperty("version", version());
		ClientPlayNetworking.send(new Wire(Wire.HELLO, hello.toString()));
	}

	static String version() {
		return FabricLoader.getInstance().getModContainer("agartha").orElseThrow().getMetadata().getVersion().getFriendlyString();
	}

	private static void guarded(Runnable action) {
		try {
			action.run();
		} catch (RuntimeException e) {
			LOGGER.warn("Ignored a malformed message from the server", e);
		}
	}

	private static void join(Minecraft client, Screen parent) {
		String address = address();
		ServerData server = new ServerData("Agartha", address, ServerData.Type.OTHER);
		ConnectScreen.startConnecting(parent, client, ServerAddress.parseString(address), server, false, null);
	}

	/** Reads the join address from {@code config/agartha.json}, creating that file on first use. */
	private static String address() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("agartha.json");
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
