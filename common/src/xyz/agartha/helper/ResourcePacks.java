package xyz.agartha.helper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;
import org.slf4j.LoggerFactory;

/**
 * The pack's own resource packs. They are in the folder {@value ModSwitch#PACKS}, which the game itself does not read,
 * and the mixins add them: always on, above the look of the game and its mods, below every pack that the player selects,
 * and never in the game's list of resource packs. {@link SettingsScreen} switches them.
 */
public final class ResourcePacks {
	private static final String ID = "agartha/";
	private static final PackSelectionConfig ALWAYS_ON = new PackSelectionConfig(true, Pack.Position.BOTTOM, true);
	private static volatile Updater updater;

	private ResourcePacks() {}

	/** Has to be called before the game looks for resource packs the first time. */
	static void use(Updater installed) {
		updater = installed;
	}

	/** False for the data packs of a world, which use the same class. */
	public static boolean isForResources(PackRepository repository) {
		Minecraft client = Minecraft.getInstance();
		return client != null && client.getResourcePackRepository() == repository;
	}

	public static boolean isOurs(Pack pack) {
		return pack.getId().startsWith(ID);
	}

	/** The packs that are switched on, in the order of the list: a later one changes an earlier one. */
	public static List<Pack> load() {
		List<Pack> packs = new ArrayList<>();
		if (updater == null) return packs;
		try {
			for (PackList.Entry file : updater.installedMods()) {
				Path path = updater.present(file.name());
				if (path == null || !path.getParent().endsWith(ModSwitch.PACKS) || updater.isOff(file.name())) continue;
				PackLocationInfo info = new PackLocationInfo(ID + file.id(), Component.literal(file.title()), PackSource.BUILT_IN, Optional.empty());
				Pack pack = Pack.readMetaAndCreate(info, new FilePackResources.FileResourcesSupplier(path), PackType.CLIENT_RESOURCES, ALWAYS_ON);
				if (pack != null) packs.add(pack);
			}
		} catch (IOException | RuntimeException e) {
			LoggerFactory.getLogger("agartha").warn("Could not load the resource packs", e);
		}
		return packs;
	}

	/**
	 * Switches resource packs and shaders while the game runs. The game loads its resources again if one of ours changes;
	 * Iris finds shaders by itself when the player opens its list.
	 *
	 * @param switches file names and whether they are on
	 */
	static void change(Updater updater, Map<String, Boolean> switches) {
		switches.forEach(updater::switchNow);
		updater.renameSwitched();
		if (switches.keySet().stream().allMatch(name -> name.startsWith("Agartha-shader-"))) return;
		Minecraft client = Minecraft.getInstance();
		client.getResourcePackRepository().reload();
		// The old files are closed by then, so that what Windows refused above works now.
		client.reloadResourcePacks().thenRunAsync(updater::renameSwitched, client);
	}

	/**
	 * Moves our packs right below the first one that the player selected.
	 *
	 * @param selected from the lowest to the highest
	 */
	public static List<Pack> placed(List<Pack> selected, List<Pack> ours) {
		List<Pack> result = new ArrayList<>(selected);
		result.removeIf(ResourcePacks::isOurs);
		int place = 0;
		while (place < result.size() && !isPlayers(result.get(place))) place++;
		result.addAll(place, ours);
		return result;
	}

	/** From the player's folder, or one of the game's optional packs. */
	private static boolean isPlayers(Pack pack) {
		String id = pack.getId();
		return id.startsWith("file/") || id.equals("programmer_art") || id.equals("high_contrast");
	}
}
