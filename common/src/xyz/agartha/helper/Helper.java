package xyz.agartha.helper;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client half of the Agartha helper, shared by both mod loaders. It reports the pack version, shows the menu and the
 * notices the server sends, and adds a join button to the title screen. It only runs commands
 * when the player clicks a menu button, and only {@link Updater} downloads files. Call it from the client thread only.
 */
public final class Helper {
	private static final Logger LOGGER = LoggerFactory.getLogger("agartha");
	private static final int BUTTON_GAP = 4;
	private static final int TIP_TICKS = 8 * 20;
	private static final int TIP_REFRESH_TICKS = 40;
	private static final String DEFAULT_ADDRESS = "agartha-mc";
	private static final int GATE_PORT = 25567;
	private static final SystemToast.SystemToastId NOTICE_TOAST = new SystemToast.SystemToastId(8000L);

	public final KeyMapping menuKey = new KeyMapping("key.agartha.menu", InputConstants.KEY_J, KeyMapping.Category.MULTIPLAYER);
	public final KeyMapping wheelKey = new KeyMapping("key.agartha.dances", InputConstants.KEY_B, KeyMapping.Category.MULTIPLAYER);
	final Dances dances = new Dances();
	private final DanceView danceView = new DanceView();
	private static final int MAX_ROUTES = 4;
	final Updater updater;
	private final Loader loader;
	private final PlayerList playerList = new PlayerList();
	private boolean helloSent;
	private boolean started;
	private boolean welcomePending;
	private int tipTicks;
	private KeyMapping pendingKey;
	private Button updateButton;

	public Helper(Loader loader) {
		this.loader = loader;
		updater = new Updater(loader.configDir(), loader.file(), loader.name(), loader.version(), SharedConstants.getCurrentVersion().name());
	}

	/** Runs every client tick. The version is sent once per connection, as soon as the server announces its channels. */
	public void tick(Minecraft client) {
		if (!started) {
			started = true;
			updater.start();
			tuneSoundOnce();
			readDances();
			danceView.follow();
			ResourcePacks.select(updater, this::settings, this::save);
			welcomePending = !wasWelcomed();
		}
		if (welcomePending && client.gui.screen() instanceof TitleScreen title) {
			welcomePending = false;
			welcomed();
			client.gui.setScreen(new WelcomeScreen(this, title));
		}
		refreshUpdateButton();
		boolean pressed = false;
		while (menuKey.consumeClick()) pressed = true;
		boolean wheel = false;
		while (wheelKey.consumeClick()) wheel = true;
		if (client.getConnection() == null || client.player == null) {
			helloSent = false;
			danceView.end();
			return;
		}
		if (!loader.serverListens()) {
			if (wheel) pressAfterClosing(Keys.find(Keys.EMOTES));
			pressPending(client);
			return;
		}
		if (!helloSent) {
			helloSent = true;
			dances.refresh();
			JsonObject hello = new JsonObject();
			hello.addProperty("version", loader.version());
			hello.addProperty("paid", paidAccount());
			loader.send(new Wire(Wire.HELLO, hello.toString()));
			tipTicks = TIP_TICKS;
		}
		if (tipTicks > 0 && client.gui.screen() == null) {
			if (tipTicks % TIP_REFRESH_TICKS == 0) client.gui.hud.setOverlayMessage(menuTip(), false);
			tipTicks--;
		}
		pressPending(client);
		if (wheel && client.gui.screen() == null) {
			tipTicks = 0;
			openDances(true);
		}
		if (pressed) {
			tipTicks = 0;
			client.gui.setScreen(new MenuScreen(this));
		}
	}

	private void pressPending(Minecraft client) {
		if (pendingKey == null || client.gui.screen() != null) return;
		Keys.press(pendingKey);
		pendingKey = null;
	}

	/** @param held whether the player still holds the key for it */
	void openDances(boolean held) {
		dances.refresh();
		if (dances.fillOnce()) saveDances();
		Minecraft.getInstance().gui.setScreen(new DanceWheel(this, held));
	}

	void putDance(int slot, String name) {
		dances.put(slot, name);
		saveDances();
	}

	/** Reads the wheel. The first time, Emotecraft's own wheel moves to another key, so that ours can have B. */
	private void readDances() {
		try {
			JsonObject settings = settings();
			dances.read(settings.getAsJsonArray("dances"));
			if (settings.has("wheelKeySet")) return;
			KeyMapping emotes = Keys.find(Keys.EMOTES);
			if (emotes != null && emotes.same(wheelKey)) {
				emotes.setKey(InputConstants.getKey("key.keyboard.n"));
				KeyMapping.resetMapping();
				Minecraft.getInstance().options.save();
			}
			settings.addProperty("wheelKeySet", true);
			save(settings);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read the dance wheel", e);
		}
	}

	private void saveDances() {
		try {
			JsonObject settings = settings();
			settings.add("dances", dances.toJson());
			save(settings);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not save the dance wheel", e);
		}
	}

	/** Shown above the hotbar for a moment after joining the Agartha server. */
	private Component menuTip() {
		return Component.literal(menuKey.isUnbound() ? "Type /menu for emotes, skins, music and more"
			: "Press " + menuKey.getTranslatedKeyMessage().getString() + " for emotes, skins, music and more");
	}

	/** Closes the current screen and then acts as if the player pressed this key, to open another mod's screen. */
	void pressAfterClosing(KeyMapping key) {
		if (key == null) return;
		Minecraft.getInstance().gui.setScreen(null);
		pendingKey = key;
	}

	/** Accounts from Mojang have random (version 4) ids; offline ones are derived from the name. */
	boolean paidAccount() {
		return Minecraft.getInstance().getUser().getProfileId().version() == 4;
	}

	/**
	 * Draws the Agartha player list if its key is held on the Agartha server. Returns false if the game should draw its
	 * own list instead, which also happens when that list has scores to show.
	 */
	public boolean playerList(GuiGraphicsExtractor graphics) {
		Minecraft client = Minecraft.getInstance();
		if (client.getConnection() == null || client.player == null || !client.options.keyPlayerList.isDown() || !loader.serverListens()) return false;
		if (client.getConnection().scoreboard().getDisplayObjective(DisplaySlot.LIST) != null) return false;
		playerList.extract(graphics);
		return true;
	}

	/** Handles a panel, notice or route list. Malformed messages are logged and ignored. */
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
			} else if (wire.type() == Wire.ROUTES) {
				saveRoutes(json);
			}
		} catch (RuntimeException e) {
			LOGGER.warn("Ignored a malformed message from the server", e);
		}
	}

	/**
	 * Makes room next to the title screen's Multiplayer button and returns a join button for that space. If another mod
	 * replaced the Multiplayer button, the join button goes to the top right corner instead.
	 */
	public AbstractButton joinButton(Screen titleScreen) {
		AbstractButton join = new JoinButton(titleScreen.width - 104, 4, 100, 20, () -> join(titleScreen));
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

	/** A small button in the title screen's top right corner for switching mods, or null if that is not possible here. */
	public Button modsButton(Screen titleScreen) {
		ModList mods = mods();
		return mods == null ? null : Button.builder(Component.literal("Agartha mods"), button -> openMods(titleScreen)).bounds(titleScreen.width - 94, 4, 90, 20).build();
	}

	/**
	 * A small button beside the mods button, or in the bottom right corner on NeoForge, which writes its beta
	 * warning across the top. It is only visible while there are mods to download or to install.
	 */
	public Button updateButton(Screen titleScreen) {
		boolean bottom = loader.name().equals("neoforge");
		updateButton = Button.builder(Component.empty(), button -> Minecraft.getInstance().gui.setScreen(
			updater.isFirst() ? new WelcomeScreen(this, titleScreen) : new UpdateScreen(this, titleScreen)))
			.bounds(titleScreen.width - (bottom || mods() == null ? 94 : 188), bottom ? titleScreen.height - 34 : 4, 90, 20).build();
		refreshUpdateButton();
		return updateButton;
	}

	private void refreshUpdateButton() {
		if (updateButton == null) return;
		boolean first = updater.isFirst();
		String text = switch (updater.status()) {
			case OFFERED, FAILED -> first ? "Download mods" : null;
			case LOADING -> first ? "Downloading..." : null;
			case READY -> first ? "Quit to finish" : "Update ready";
			default -> null;
		};
		updateButton.setVisible(text != null);
		if (text != null) updateButton.setMessage(Component.literal(text));
	}

	void openMods(Screen parent) {
		ModList mods = mods();
		if (mods != null) Minecraft.getInstance().gui.setScreen(new ModsScreen(this, parent, mods));
	}

	ModList mods() {
		try {
			return ModList.load(updater);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read the list of mods", e);
			return null;
		}
	}

	void join(Screen parent) {
		Minecraft.getInstance().gui.setScreen(new LinkScreen(this, parent, links()));
	}

	/** Joins without a {@link Link}, for when the server's gate can't be reached. */
	void joinPlainly(Screen parent) {
		List<Route> routes = routes();
		if (routes.size() == 1) connect(parent, routes.getFirst().address());
		else Minecraft.getInstance().gui.setScreen(new RouteScreen(this, parent, routes));
	}

	void connect(Screen parent, String address) {
		connect(parent, address, ServerAddress.parseString(address));
	}

	/** Joins through a link. The game still sees the usual address, so what it remembers for the server stays the same. */
	void connect(Screen parent, Link link) {
		connect(parent, address(), ServerAddress.parseString("127.0.0.1:" + link.port()));
	}

	private static void connect(Screen parent, String shown, ServerAddress target) {
		ServerData server = new ServerData("Agartha", shown, ServerData.Type.OTHER);
		ConnectScreen.startConnecting(parent, Minecraft.getInstance(), target, server, false, null);
	}

	/** Applies {@link SoundTuning} the first time the game starts with it, so that later changes by the player stay. */
	private void tuneSoundOnce() {
		try {
			JsonObject settings = settings();
			if (settings.has("soundTuned") || !SoundTuning.apply()) return;
			settings.addProperty("soundTuned", true);
			save(settings);
		} catch (IOException | ReflectiveOperationException | RuntimeException e) {
			LOGGER.warn("Could not adjust the sound physics settings", e);
		}
	}

	private boolean wasWelcomed() {
		try {
			return settings().has("welcomed") || settings().has("guideRead");
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read agartha.json", e);
			return true;
		}
	}

	/** Remembers that the {@link WelcomeScreen} was shown, so that it appears only once. */
	private void welcomed() {
		try {
			JsonObject settings = settings();
			settings.addProperty("welcomed", true);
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

	/** The address from the settings, then the other routes the server sent on an earlier visit. */
	private List<Route> routes() {
		List<Route> routes = new ArrayList<>();
		routes.add(new Route("Tailscale", address()));
		try {
			JsonObject settings = settings();
			if (settings.has("routes")) addRoutes(routes, settings.getAsJsonArray("routes"), ServerAddress::isValidAddress);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read the routes in agartha.json", e);
		}
		return routes;
	}

	/** The routes to the server's gate, most preferred first, as the server sent them. New players start with Tailscale. */
	private List<Route> links() {
		List<Route> links = new ArrayList<>();
		try {
			JsonObject settings = settings();
			if (settings.has("links")) addRoutes(links, settings.getAsJsonArray("links"), Helper::isLink);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read the links in agartha.json", e);
		}
		if (links.isEmpty()) links.add(new Route("Tailscale", "link://" + ServerAddress.parseString(address()).getHost() + ":" + GATE_PORT));
		return links;
	}

	private static boolean isLink(String address) {
		try {
			URI uri = new URI(address);
			return uri.getHost() != null && ("wss".equals(uri.getScheme()) || "link".equals(uri.getScheme()) && uri.getPort() > 0);
		} catch (URISyntaxException e) {
			return false;
		}
	}

	private static void addRoutes(List<Route> routes, JsonArray added, Predicate<String> valid) {
		for (JsonElement element : added) {
			JsonObject route = element.getAsJsonObject();
			String name = route.get("name").getAsString();
			String address = route.get("address").getAsString();
			if (routes.size() < MAX_ROUTES && name.length() <= 24 && valid.test(address)
				&& routes.stream().noneMatch(known -> known.address().equals(address))) routes.add(new Route(name, address));
		}
	}

	/** Keeps the routes for the next join. Ignored on servers that were not reached over a known route. */
	private void saveRoutes(JsonObject sent) {
		ServerData server = Minecraft.getInstance().getCurrentServer();
		if (server == null || routes().stream().noneMatch(route -> route.address().equals(server.ip))) return;
		JsonArray routes = checked(sent, "routes", ServerAddress::isValidAddress);
		JsonArray links = checked(sent, "links", Helper::isLink);
		try {
			JsonObject settings = settings();
			if (routes.equals(settings.get("routes")) && links.equals(settings.get("links"))) return;
			settings.add("routes", routes);
			settings.add("links", links);
			save(settings);
		} catch (IOException e) {
			LOGGER.warn("Could not save agartha.json", e);
		}
	}

	private static JsonArray checked(JsonObject sent, String key, Predicate<String> valid) {
		List<Route> routes = new ArrayList<>();
		if (sent.has(key)) addRoutes(routes, sent.getAsJsonArray(key), valid);
		JsonArray result = new JsonArray();
		for (Route route : routes) {
			JsonObject entry = new JsonObject();
			entry.addProperty("name", route.name());
			entry.addProperty("address", route.address());
			result.add(entry);
		}
		return result;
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
