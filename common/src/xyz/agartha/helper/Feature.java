package xyz.agartha.helper;

import com.google.gson.JsonObject;

/** The parts of this mod that a player can switch while the game runs. */
enum Feature {
	PLAYER_LIST("playerList", "Player list with faces", "The key for the player list shows everyone's skin, face and ping.", "the game's own list shows instead.");

	private static final String KEY = "features";

	final String id;
	final String title;
	final String why;
	/** The end of the sentence "If you turn it off, ...". */
	final String without;
	private boolean on = true;

	Feature(String id, String title, String why, String without) {
		this.id = id;
		this.title = title;
		this.why = why;
		this.without = without;
	}

	boolean isOn() {
		return on;
	}

	/** Takes effect at once. {@link #write} makes it last. */
	void set(boolean on) {
		this.on = on;
	}

	/** Reads which are on from the helper's settings. What is not there is on. */
	static void read(JsonObject settings) {
		JsonObject saved = settings.has(KEY) ? settings.getAsJsonObject(KEY) : new JsonObject();
		for (Feature feature : values()) feature.set(!saved.has(feature.id) || saved.get(feature.id).getAsBoolean());
	}

	static void write(JsonObject settings) {
		JsonObject saved = new JsonObject();
		for (Feature feature : values()) saved.addProperty(feature.id, feature.on);
		settings.add(KEY, saved);
	}
}
