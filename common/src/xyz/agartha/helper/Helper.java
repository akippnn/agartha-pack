package xyz.agartha.helper;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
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
 * Client half of the Agartha helper, shared by both mod loaders. It reports the pack version, shows the menu and the
 * notices the server sends, and adds a join button to the title screen. It never downloads files, and it only runs
 * commands when the player clicks a menu button. Call it from the client thread only.
 */
public final class Helper {
	private static final Logger LOGGER = LoggerFactory.getLogger("agartha");
	private static final int BUTTON_GAP = 4;
	private static final String DEFAULT_ADDRESS = "agartha-mc";
	private static final SystemToast.SystemToastId NOTICE_TOAST = new SystemToast.SystemToastId(8000L);

	public final KeyMapping menuKey = new KeyMapping("key.agartha.menu", InputConstants.KEY_J, KeyMapping.Category.MULTIPLAYER);
	private final Loader loader;
	private boolean helloSent;
	private boolean started;
	private boolean guidePending;
	private KeyMapping pendingKey;

	public Helper(Loader loader) {
		this.loader = loader;
	}

	/** Runs every client tick. The version is sent once per connection, as soon as the server announces its channels. */
	public void tick(Minecraft client) {
		if (!started) {
			started = true;
			tuneSoundOnce();
			guidePending = !guideWasRead();
		}
		if (guidePending && client.gui.screen() instanceof TitleScreen title) {
			guidePending = false;
			client.gui.setScreen(new GuideScreen(this, title, true));
		}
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
			hello.addProperty("paid", paidAccount());
			loader.send(new Wire(Wire.HELLO, hello.toString()));
		}
		if (pendingKey != null && client.gui.screen() == null) {
			Keys.press(pendingKey);
			pendingKey = null;
		}
		if (pressed) client.gui.setScreen(new MenuScreen(this));
	}

	/** Closes the current screen and then acts as if the player pressed this key, to open another mod's screen. */
	void pressAfterClosing(KeyMapping key) {
		Minecraft.getInstance().gui.setScreen(null);
		pendingKey = key;
	}

	/** Accounts from Mojang have random (version 4) ids; offline ones are derived from the name. */
	boolean paidAccount() {
		return Minecraft.getInstance().getUser().getProfileId().version() == 4;
	}

	/** Handles a panel or notice. Malformed messages are logged and ignored. */
	public void receive(Wire wire) {
		Minecraft client = Minecraft.getInstance();
		try {
			JsonObject json = wire.parse();
			if (wire.type() == Wire.PANEL) {
				// The full menu replaces the server's plain main panel, which /menu still sends.
				client.gui.setScreen("main".equals(json.get("id").getAsString()) ? new MenuScreen(this) : new PanelScreen(loader, json));
			} else if (wire.type() == Wire.NOTICE) {
				SystemToast.addOrUpdate(client.gui.toastManager(), NOTICE_TOAST,
					Component.literal(json.get("title").getAsString()), Component.literal(json.get("text").getAsString()));
			}
		} catch (RuntimeException e) {
			LOGGER.warn("Ignored a malformed message from the server", e);
		}
	}

	/**
	 * Makes room next to the title screen's Multiplayer button and returns a join button for that space. If another mod
	 * replaced the Multiplayer button, the join button goes to the top right corner instead.
	 */
	public Button joinButton(Screen titleScreen) {
		Button join = Button.builder(Component.literal("Join Agartha"), button -> join(titleScreen))
			.bounds(titleScreen.width - 104, 4, 100, 20).build();
		for (GuiEventListener child : titleScreen.children()) {
			if (child instanceof Button multiplayer && multiplayer.getMessage().equals(Component.translatable("menu.multiplayer"))) {
				int half = (multiplayer.getWidth() - BUTTON_GAP) / 2;
				join.setX(multiplayer.getX() + multiplayer.getWidth() - half);
				join.setY(multiplayer.getY());
				join.setWidth(half);
				join.active = multiplayer.active;
				multiplayer.setWidth(half);
				break;
			}
		}
		return join;
	}

	private void join(Screen parent) {
		String address = address();
		ServerData server = new ServerData("Agartha", address, ServerData.Type.OTHER);
		ConnectScreen.startConnecting(parent, Minecraft.getInstance(), ServerAddress.parseString(address), server, false, null);
	}

	/** Applies {@link SoundTuning} the first time the game starts with it, so that later changes by the player stay. */
	private void tuneSoundOnce() {
		try {
			JsonObject settings = settings();
			if (settings.has("soundTuned")) return;
			SoundTuning.apply();
			settings.addProperty("soundTuned", true);
			save(settings);
		} catch (IOException | ReflectiveOperationException | RuntimeException e) {
			LOGGER.warn("Could not adjust the sound physics settings", e);
		}
	}

	private boolean guideWasRead() {
		try {
			return settings().has("guideRead");
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read agartha.json", e);
			return true;
		}
	}

	/** Remembers that the player finished the {@link GuideScreen}, so it is not required again. */
	void guideRead() {
		try {
			JsonObject settings = settings();
			settings.addProperty("guideRead", true);
			save(settings);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not save agartha.json", e);
		}
	}

	/** The join address from {@code config/agartha.json}, or the default if it is missing or invalid. */
	private String address() {
		try {
			String address = settings().get("address").getAsString();
			if (ServerAddress.isValidAddress(address)) return address;
			LOGGER.warn("Invalid address in agartha.json");
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read agartha.json", e);
		}
		return DEFAULT_ADDRESS;
	}

	/** Reads {@code config/agartha.json}, creating it on first use. */
	private JsonObject settings() throws IOException {
		Path file = loader.configDir().resolve("agartha.json");
		if (Files.exists(file)) return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
		JsonObject settings = new JsonObject();
		settings.addProperty("address", DEFAULT_ADDRESS);
		save(settings);
		return settings;
	}

	private void save(JsonObject settings) throws IOException {
		Files.writeString(loader.configDir().resolve("agartha.json"), new GsonBuilder().setPrettyPrinting().create().toJson(settings) + "\n");
	}
}
