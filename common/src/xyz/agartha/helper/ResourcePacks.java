package xyz.agartha.helper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.PackRepository;
import org.slf4j.LoggerFactory;

/** Selects each of the pack's resource packs once, when it is new. What the player changes after that stays. */
final class ResourcePacks {
	private static final String KEY = "resourcePacks";

	private ResourcePacks() {}

	interface Read {
		JsonObject get() throws IOException;
	}

	interface Write {
		void set(JsonObject settings) throws IOException;
	}

	static void select(Updater updater, Read read, Write write) {
		try {
			JsonObject settings = read.get();
			Set<String> before = new HashSet<>();
			if (settings.has(KEY)) for (JsonElement id : settings.getAsJsonArray(KEY)) before.add(id.getAsString());
			PackRepository repository = Minecraft.getInstance().getResourcePackRepository();
			JsonArray now = new JsonArray();
			boolean changed = false;
			// In the order of the list, so that a pack that changes another one ends up above it.
			for (PackList.Entry file : updater.installedMods()) {
				if (!file.name().endsWith(".zip") || file.name().startsWith("Agartha-shader-") || updater.isOff(file.name())) continue;
				now.add(file.id());
				if (!before.remove(file.id())) changed |= repository.addPack("file/" + file.name());
			}
			if (now.equals(settings.get(KEY))) return;
			settings.add(KEY, now);
			write.set(settings);
			if (changed) Minecraft.getInstance().options.updateResourcePacks(repository);
		} catch (IOException | RuntimeException e) {
			LoggerFactory.getLogger("agartha").warn("Could not select the resource packs", e);
		}
	}
}
