package xyz.agartha.helper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;

/**
 * The dances of the server, and the ones the player put on the wheel. The names come from the suggestions of the
 * server's dance command. The server also starts the dances, so that everyone nearby sees the same one in time.
 */
final class Dances {
	static final int SLOTS = 8;
	static final int WHEELS = 6;
	private static final int FILLED = 2 * SLOTS;
	static final int MARK_WIDTH = 11;
	static final int MARK_HEIGHT = 8;
	private static final Identifier MARK = Identifier.fromNamespaceAndPath("agartha", "textures/gui/group.png");
	private static final String COMMAND = "dance start ";
	/** Its suggestions are only the dances for several players. */
	private static final String GROUPS = "dance group ";

	/** Names by slot, wheel after wheel; empty for an empty slot. */
	private final String[] wheel = new String[SLOTS * WHEELS];
	private ClientPacketListener asked;
	private List<String> names = List.of();
	private Set<String> groups = Set.of();
	private boolean chosen;

	Dances() {
		Arrays.fill(wheel, "");
	}

	/** Reads what the player chose before, or nothing. */
	void read(JsonArray saved) {
		if (saved == null) return;
		chosen = true;
		int slot = 0;
		for (JsonElement name : saved) if (slot < wheel.length) wheel[slot++] = name.getAsString();
	}

	JsonArray toJson() {
		JsonArray result = new JsonArray();
		for (String name : wheel) result.add(name);
		return result;
	}

	/** Asks the server for its dances, once for each connection. */
	void refresh() {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null || connection == asked) return;
		asked = connection;
		names = List.of();
		groups = Set.of();
		ask(connection, COMMAND, found -> {
			names = found;
			ask(connection, GROUPS, marked -> groups = Set.copyOf(marked));
		});
	}

	private void ask(ClientPacketListener connection, String text, Consumer<List<String>> then) {
		var command = new CommandContext<Object>(null, "/" + text, Map.of(), null, null, List.of(), StringRange.at(0), null, null, false);
		connection.getSuggestionsProvider().customSuggestion(command).thenAccept(found -> Minecraft.getInstance().execute(() -> {
			if (connection == asked) then.accept(found.getList().stream().map(Suggestion::getText).toList());
		}));
	}

	/** Whether several players do this one together. */
	boolean isGroup(String name) {
		return groups.contains(name);
	}

	/** Puts a few dances on the first wheels of someone who has chosen none. Returns whether it did. */
	boolean fillOnce() {
		if (chosen || names.isEmpty()) return false;
		chosen = true;
		List<String> some = new ArrayList<>(names);
		Collections.shuffle(some);
		for (int i = 0; i < Math.min(FILLED, some.size()); i++) wheel[i] = some.get(i);
		return true;
	}

	boolean isKnown() {
		return !names.isEmpty();
	}

	String at(int slot) {
		return wheel[slot];
	}

	void put(int slot, String name) {
		chosen = true;
		wheel[slot] = name;
	}

	/** The dances with this text in their name. Those that start with it come first. */
	List<String> matching(String text) {
		String wanted = text.strip().toLowerCase(Locale.ROOT);
		List<String> first = new ArrayList<>();
		List<String> others = new ArrayList<>();
		for (String name : names) {
			String plain = name.toLowerCase(Locale.ROOT);
			if (plain.startsWith(wanted)) first.add(name);
			else if (plain.contains(wanted)) others.add(name);
		}
		first.addAll(others);
		return first;
	}

	/** Draws the mark of a dance for several players. */
	static void mark(GuiGraphicsExtractor graphics, int x, int y) {
		graphics.blit(GuiPipeline.TEXTURED, MARK, x, y, 0, 0, MARK_WIDTH, MARK_HEIGHT, MARK_WIDTH, MARK_HEIGHT, MARK_WIDTH, MARK_HEIGHT);
	}

	void start(String name) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection != null && !name.isEmpty()) connection.sendCommand(COMMAND + name);
	}
}
