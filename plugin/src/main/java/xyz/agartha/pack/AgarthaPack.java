package xyz.agartha.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * Server half of the Agartha helper. Clients report their pack version on {@code agartha:hello}. The version
 * is self-reported, so the requirement catches people who forgot the pack, not people who fake it.
 */
public final class AgarthaPack extends JavaPlugin implements Listener, PluginMessageListener {
	private static final String HELLO = "agartha:hello";
	private static final String CLICK = "agartha:click";
	private static final String PANEL = "agartha:panel";
	private static final String NOTICE = "agartha:notice";
	private static final String ROUTES = "agartha:routes";
	private static final int MISSING_NOTICE_SECONDS = 5;
	private static final long CLICK_INTERVAL_NANOS = 200_000_000L;

	private final Map<UUID, String> versions = new ConcurrentHashMap<>();
	/** Players whose game says it uses a paid account. Self-reported, so only use it for cosmetic choices. */
	private final Set<UUID> paid = ConcurrentHashMap.newKeySet();
	private final Set<UUID> prompted = ConcurrentHashMap.newKeySet();
	private final Map<UUID, Long> lastClick = new ConcurrentHashMap<>();

	@Override
	public void onEnable() {
		saveDefaultConfig();
		for (String channel : List.of(HELLO, CLICK)) getServer().getMessenger().registerIncomingPluginChannel(this, channel, this);
		for (String channel : List.of(PANEL, NOTICE, ROUTES)) getServer().getMessenger().registerOutgoingPluginChannel(this, channel);
		getServer().getPluginManager().registerEvents(this, this);
	}

	@EventHandler
	public void onJoin(PlayerJoinEvent event) {
		Player player = event.getPlayer();
		getServer().getScheduler().runTaskLater(this, () -> announceMissing(player), MISSING_NOTICE_SECONDS * 20L);
	}

	/** Tells everyone that a player joined without the pack, and tells that player how to get it. */
	private void announceMissing(Player player) {
		if (!isHere(player) || versions.containsKey(player.getUniqueId())) return;
		getLogger().info(player.getName() + " has no pack, client: " + player.getClientBrandName());
		Bukkit.broadcast(Component.text(player.getName() + " joined without the Agartha pack. ", NamedTextColor.YELLOW).append(link()));
		if (getConfig().getBoolean("require")) warn(player, "You need the Agartha pack", missingHelp(player));
	}

	/** False once the player has left, also if the same player has joined again since. */
	private static boolean isHere(Player player) {
		return Bukkit.getPlayer(player.getUniqueId()) == player;
	}

	/** Shows why the player can't stay and how to change that, and disconnects them after a short time. */
	private void warn(Player player, String title, String text) {
		if (!isHere(player)) return;
		int seconds = Math.clamp(getConfig().getInt("warning-seconds", 15), 5, 120);
		getServer().getScheduler().runTaskLater(this, () -> check(player), seconds * 20L);
		Component help = Component.text(text, NamedTextColor.WHITE);
		player.sendMessage(help.appendSpace().append(link()));
		ActionButton download = ActionButton.builder(Component.text("Get the pack"))
			.action(DialogAction.staticAction(ClickEvent.openUrl(getConfig().getString("release-url", "")))).build();
		player.showDialog(Dialog.create(factory -> factory.empty()
			.base(DialogBase.builder(Component.text(title, NamedTextColor.AQUA))
				.canCloseWithEscape(false).pause(false).afterAction(DialogBase.DialogAfterAction.NONE)
				.body(List.of(DialogBody.plainMessage(help),
					DialogBody.plainMessage(Component.text("You will be disconnected in " + seconds + " seconds.", NamedTextColor.GRAY))))
				.build())
			.type(DialogType.multiAction(List.of(download)).build())));
		prompted.add(player.getUniqueId());
	}

	/** Names the file this player needs. The game reports its mod loader, so a mix-up between loaders can be pointed out. */
	private static String missingHelp(Player player) {
		String brand = String.valueOf(player.getClientBrandName()).toLowerCase(Locale.ROOT);
		boolean neoForge = brand.contains("neoforge");
		if (!neoForge && !brand.contains("fabric")) {
			return "Install Fabric or NeoForge first. Then put the Agartha file for that loader (Agartha-Fabric or Agartha-NeoForge) in your mods folder. The game downloads the other mods when you start it.";
		}
		String mine = neoForge ? "NeoForge" : "Fabric";
		String other = neoForge ? "Fabric" : "NeoForge";
		return "You are using " + mine + ", so you need the Agartha-" + mine + " file in your mods folder. The game downloads the other mods when you start it. If you downloaded Agartha-"
			+ other + ", that one is for " + other + ". Just swap it for the " + mine + " one.";
	}

	@EventHandler
	public void onQuit(PlayerQuitEvent event) {
		versions.remove(event.getPlayer().getUniqueId());
		prompted.remove(event.getPlayer().getUniqueId());
		paid.remove(event.getPlayer().getUniqueId());
		lastClick.remove(event.getPlayer().getUniqueId());
	}

	@Override
	public void onPluginMessageReceived(String channel, Player player, byte[] message) {
		if (message.length > 512) return;
		try {
			JsonObject json = JsonParser.parseString(new String(message, StandardCharsets.UTF_8)).getAsJsonObject();
			if (channel.equals(HELLO)) hello(player, json.get("version").getAsString(), json.has("paid") && json.get("paid").getAsBoolean());
			else if (channel.equals(CLICK)) click(player, json.get("panel").getAsString(), json.get("button").getAsString());
		} catch (RuntimeException e) {
			getLogger().warning("Ignored a malformed " + channel + " message from " + player.getName());
		}
	}

	private void hello(Player player, String version, boolean paidAccount) {
		if (!version.matches("[0-9]{1,4}(\\.[0-9]{1,4}){1,3}")) return;
		if (versions.putIfAbsent(player.getUniqueId(), version) != null) return;
		if (paidAccount) paid.add(player.getUniqueId());
		getLogger().info(player.getName() + " has pack " + version);
		if (prompted.remove(player.getUniqueId())) player.closeDialog();
		sendRoutes(player);
		String latest = version("latest-version");
		if (tooOld(version) && getConfig().getBoolean("require")) {
			// A moment later, so that the window does not close with the loading screen.
			getServer().getScheduler().runTaskLater(this, () -> warn(player, "Your Agartha pack is too old", tooOldText(version) + " " + updateHelp(version)), 40L);
		} else if (compare(version, latest) < 0) {
			getServer().getScheduler().runTaskLater(this, () -> {
				notice(player, "Pack update " + latest, "Open /menu to get it.");
				player.sendMessage(Component.text("Agartha pack " + latest + " is out. You have " + version + ". ", NamedTextColor.AQUA).append(link()));
			}, 60L);
		}
	}

	/** Tells the player's game which addresses lead here, for its join button. */
	private void sendRoutes(Player player) {
		JsonObject json = new JsonObject();
		for (String key : List.of("routes", "links")) {
			JsonArray routes = new JsonArray();
			for (Map<?, ?> entry : getConfig().getMapList(key)) {
				JsonObject route = new JsonObject();
				route.addProperty("name", String.valueOf(entry.get("name")));
				route.addProperty("address", String.valueOf(entry.get("address")));
				routes.add(route);
			}
			json.add(key, routes);
		}
		send(player, ROUTES, json);
	}

	/** Applies the requirement to one player. */
	private void check(Player player) {
		if (!isHere(player) || !getConfig().getBoolean("require")) return;
		String version = versions.get(player.getUniqueId());
		if (version != null && !tooOld(version)) return;
		player.kick(Component.text(version == null ? "This server needs the Agartha pack." : tooOldText(version), NamedTextColor.AQUA)
			.append(Component.text("\n\n" + (version == null ? missingHelp(player) : updateHelp(version)), NamedTextColor.WHITE))
			.append(Component.text("\n\nYou can also download it here:\n" + getConfig().getString("release-url"), NamedTextColor.WHITE)));
	}

	private String tooOldText(String version) {
		return "Your Agartha pack is " + version + ". This server needs " + minimum() + " or newer.";
	}

	/** Packs before 1.3 can't update themselves, 1.3 does it from a button on its title screen, and later ones before the game starts. */
	private static String updateHelp(String version) {
		if (compare(version, "1.4") >= 0) return "Restart the game to update it.";
		return compare(version, "1.3") >= 0 ? "Go back to the title screen, click Update ready there, then start the game again."
			: "This version can't update itself. Delete the files that start with Agartha from your mods folder and put the new file there. After that, it updates by itself.";
	}

	private boolean tooOld(String version) {
		return compare(version, minimum()) < 0;
	}

	/** The oldest pack that may play. By default this plugin's version: a pack works with older servers, but not with newer ones. */
	private String minimum() {
		return version("minimum-version");
	}

	/** A version from the config, or this plugin's own version if it says "server" or nothing. */
	private String version(String key) {
		String set = getConfig().getString(key, "server");
		return set.matches("[0-9]{1,4}(\\.[0-9]{1,4}){1,3}") ? set : getPluginMeta().getVersion();
	}

	/** Compares the first three numbers. A fourth one is for changes that only matter to the game, not to the server. */
	static int compare(String a, String b) {
		int[] left = Arrays.stream(a.split("\\.")).limit(3).mapToInt(Integer::parseInt).toArray();
		int[] right = Arrays.stream(b.split("\\.")).limit(3).mapToInt(Integer::parseInt).toArray();
		for (int i = 0; i < Math.max(left.length, right.length); i++) {
			int order = Integer.compare(i < left.length ? left[i] : 0, i < right.length ? right[i] : 0);
			if (order != 0) return order;
		}
		return 0;
	}

	private void click(Player player, String panel, String button) {
		long now = System.nanoTime();
		Long last = lastClick.put(player.getUniqueId(), now);
		if (last != null && now - last < CLICK_INTERVAL_NANOS) return;
		List<Map<?, ?>> buttons = getConfig().getMapList("panels." + safe(panel) + ".buttons");
		int index = Integer.parseInt(button);
		if (index < 0 || index >= buttons.size()) return;
		Map<?, ?> target = buttons.get(index);
		if (target.get("panel") instanceof String next) open(player, next);
		else if (target.get("command") instanceof String command) player.performCommand(command);
	}

	private static String safe(String id) {
		if (!id.matches("[a-z0-9_-]{1,32}")) throw new IllegalArgumentException("Bad panel id");
		return id;
	}

	/** Opens a configured panel, or prints it in chat for players without the helper mod. */
	private boolean open(Player player, String id) {
		String path = "panels." + safe(id);
		if (!getConfig().isConfigurationSection(path)) return false;
		String title = fill(player, getConfig().getString(path + ".title", "Agartha"));
		String text = fill(player, getConfig().getString(path + ".text", ""));
		if (!versions.containsKey(player.getUniqueId())) {
			player.sendMessage(Component.text(title + "\n", NamedTextColor.AQUA).append(Component.text(text + "\n", NamedTextColor.WHITE)).append(link()));
			return true;
		}
		JsonArray buttons = new JsonArray();
		int index = 0;
		for (Map<?, ?> entry : getConfig().getMapList(path + ".buttons")) {
			String buttonId = Integer.toString(index++);
			if (entry.get("paid") instanceof Boolean wanted && wanted != paid.contains(player.getUniqueId())) continue;
			JsonObject button = new JsonObject();
			button.addProperty("id", buttonId);
			button.addProperty("label", String.valueOf(entry.get("label")));
			if (entry.get("link") instanceof String link) button.addProperty("link", link);
			buttons.add(button);
		}
		JsonObject json = new JsonObject();
		json.addProperty("id", id);
		json.addProperty("title", title);
		json.addProperty("text", text);
		json.add("buttons", buttons);
		send(player, PANEL, json);
		return true;
	}

	private String fill(Player player, String text) {
		return text.replace("{player}", player.getName())
			.replace("{online}", Integer.toString(Bukkit.getOnlinePlayers().size()))
			.replace("{tps}", String.format("%.1f", Math.min(20, Bukkit.getTPS()[0])))
			.replace("{ping}", Integer.toString(player.getPing()))
			.replace("{version}", versions.getOrDefault(player.getUniqueId(), "none"))
			.replace("{latest}", version("latest-version"));
	}

	private Component link() {
		String url = getConfig().getString("release-url", "");
		return Component.text("[Get the pack]", NamedTextColor.YELLOW).clickEvent(ClickEvent.openUrl(url));
	}

	private void notice(Player player, String title, String text) {
		if (!versions.containsKey(player.getUniqueId())) return;
		JsonObject json = new JsonObject();
		json.addProperty("title", title);
		json.addProperty("text", text);
		send(player, NOTICE, json);
	}

	private void send(Player player, String channel, JsonObject json) {
		player.sendPluginMessage(this, channel, json.toString().getBytes(StandardCharsets.UTF_8));
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (command.getName().equals("menu")) {
			if (sender instanceof Player player) open(player, "main");
			else sender.sendMessage("Only players can open the menu.");
			return true;
		}
		if (args.length == 0) return false;
		switch (args[0]) {
			case "status" -> {
				sender.sendMessage("required: " + getConfig().getBoolean("require") + ", minimum: " + minimum() + ", latest: " + version("latest-version"));
				for (Player player : Bukkit.getOnlinePlayers()) sender.sendMessage(player.getName() + ": " + versions.getOrDefault(player.getUniqueId(), "no pack"));
			}
			case "require" -> {
				if (args.length != 2 || !(args[1].equals("on") || args[1].equals("off"))) return false;
				getConfig().set("require", args[1].equals("on"));
				saveConfig();
				sender.sendMessage("Pack required: " + args[1] + ". Players already online are not removed.");
			}
			case "reload" -> {
				reloadConfig();
				sender.sendMessage("Reloaded.");
			}
			case "notice" -> {
				if (args.length < 2) return false;
				String text = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
				for (Player player : Bukkit.getOnlinePlayers()) notice(player, "Agartha", text);
				sender.sendMessage("Sent.");
			}
			case "open" -> {
				Player player = args.length == 3 ? Bukkit.getPlayerExact(args[1]) : null;
				sender.sendMessage(player != null && open(player, args[2]) ? "Opened." : "No such player or panel.");
			}
			default -> {
				return false;
			}
		}
		return true;
	}
}
