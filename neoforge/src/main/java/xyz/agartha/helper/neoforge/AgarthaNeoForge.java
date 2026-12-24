package xyz.agartha.helper.neoforge;

import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderHudLayerEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.ICommonPacketListener;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import xyz.agartha.helper.EarlyUpdate;
import xyz.agartha.helper.Helper;
import xyz.agartha.helper.Loader;
import xyz.agartha.helper.Wire;

/** Connects the shared {@link Helper} to NeoForge. */
@Mod(value = "agartha", dist = Dist.CLIENT)
public final class AgarthaNeoForge implements Loader {
	private final String version;
	private final Path file;

	public AgarthaNeoForge(IEventBus modBus, ModContainer container) {
		version = container.getModInfo().getVersion().toString();
		file = container.getModInfo().getOwningFile().getFile().getFilePath();
		// The earliest point for an ordinary mod file: an early service in the same file would be read as a library, not as this mod.
		EarlyUpdate.run(FMLPaths.CONFIGDIR.get(), file, "neoforge", version, SharedConstants.getCurrentVersion().name());
		Helper helper = new Helper(this);
		// Optional, because the server is Paper and does not take part in NeoForge's channel negotiation.
		modBus.addListener(RegisterPayloadHandlersEvent.class, event -> event.registrar("1").optional()
			.playToServer(Wire.HELLO, Wire.codec(Wire.HELLO), (wire, context) -> {})
			.playToServer(Wire.CLICK, Wire.codec(Wire.CLICK), (wire, context) -> {})
			.playToServer(Wire.PREVIEW, Wire.codec(Wire.PREVIEW), (wire, context) -> {})
			.playToClient(Wire.DANCE, Wire.codec(Wire.DANCE), (wire, context) -> helper.receive(wire))
			.playToClient(Wire.PANEL, Wire.codec(Wire.PANEL), (wire, context) -> helper.receive(wire))
			.playToClient(Wire.NOTICE, Wire.codec(Wire.NOTICE), (wire, context) -> helper.receive(wire))
			.playToClient(Wire.ROUTES, Wire.codec(Wire.ROUTES), (wire, context) -> helper.receive(wire)));
		NeoForge.EVENT_BUS.addListener(RenderHudLayerEvent.Pre.class, event -> {
			if (event.getName().equals(VanillaHudLayers.TAB_LIST) && helper.playerList(event.getGuiGraphics())) event.setCanceled(true);
		});
		modBus.addListener(RegisterKeyMappingsEvent.class, event -> {
			event.register(helper.menuKey);
			event.register(helper.wheelKey);
		});
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> helper.tick(Minecraft.getInstance()));
		NeoForge.EVENT_BUS.addListener(ScreenEvent.Init.Post.class, event -> {
			if (!(event.getScreen() instanceof TitleScreen screen)) return;
			event.addListener(helper.joinButton(screen));
			Button mods = helper.modsButton(screen);
			if (mods != null) event.addListener(mods);
		});
	}

	@Override
	public String version() {
		return version;
	}

	@Override
	public String name() {
		return "neoforge";
	}

	@Override
	public Path file() {
		return file;
	}

	@Override
	public Path configDir() {
		return FMLPaths.CONFIGDIR.get();
	}

	@Override
	public boolean serverListens(CustomPacketPayload.Type<Wire> channel) {
		// NeoForge adds this interface to the game's connection class at run time.
		return ((ICommonPacketListener) (Object) Minecraft.getInstance().getConnection()).hasChannel(channel);
	}

	@Override
	public void send(Wire wire) {
		ClientPacketDistributor.sendToServer(wire);
	}
}
