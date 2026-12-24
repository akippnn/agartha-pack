package xyz.agartha.helper;

import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.fabricmc.loader.api.metadata.ModOrigin;

/** Checks for an update before Minecraft starts. Fabric Loader has found the mods by then, so new files count from the next start. */
public final class AgarthaEarly implements PreLaunchEntrypoint {
	@Override
	public void onPreLaunch() {
		FabricLoader loader = FabricLoader.getInstance();
		ModContainer self = loader.getModContainer("agartha").orElseThrow();
		ModOrigin origin = self.getOrigin();
		Path file = origin.getKind() == ModOrigin.Kind.PATH ? origin.getPaths().getFirst() : null;
		String minecraft = loader.getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
		EarlyUpdate.run(loader.getConfigDir(), file, "fabric", self.getMetadata().getVersion().getFriendlyString(), minecraft);
	}
}
