package xyz.agartha.helper;

import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Connects the shared {@link Helper} to Fabric. */
public final class AgarthaClient implements ClientModInitializer, Loader {
	@Override
	public void onInitializeClient() {
		Helper helper = new Helper(this);
		PayloadTypeRegistry.serverboundPlay().register(Wire.HELLO, Wire.codec(Wire.HELLO));
		PayloadTypeRegistry.serverboundPlay().register(Wire.CLICK, Wire.codec(Wire.CLICK));
		PayloadTypeRegistry.serverboundPlay().register(Wire.PREVIEW, Wire.codec(Wire.PREVIEW));
		PayloadTypeRegistry.clientboundPlay().register(Wire.PANEL, Wire.codec(Wire.PANEL));
		PayloadTypeRegistry.clientboundPlay().register(Wire.NOTICE, Wire.codec(Wire.NOTICE));
		PayloadTypeRegistry.clientboundPlay().register(Wire.ROUTES, Wire.codec(Wire.ROUTES));
		PayloadTypeRegistry.clientboundPlay().register(Wire.DANCE, Wire.codec(Wire.DANCE));
		ClientPlayNetworking.registerGlobalReceiver(Wire.DANCE, (wire, context) -> helper.receive(wire));
		ClientPlayNetworking.registerGlobalReceiver(Wire.PANEL, (wire, context) -> helper.receive(wire));
		ClientPlayNetworking.registerGlobalReceiver(Wire.NOTICE, (wire, context) -> helper.receive(wire));
		ClientPlayNetworking.registerGlobalReceiver(Wire.ROUTES, (wire, context) -> helper.receive(wire));
		HudElementRegistry.replaceElement(VanillaHudElements.PLAYER_LIST, original -> new HudElement() {
			@Override
			public void update(DeltaTracker delta) {
				original.update(delta);
			}

			@Override
			public void extractRenderState(GuiGraphicsExtractor graphics) {
				if (!helper.playerList(graphics)) original.extractRenderState(graphics);
			}
		});
		KeyMappingHelper.registerKeyMapping(helper.menuKey);
		KeyMappingHelper.registerKeyMapping(helper.wheelKey);
		ClientTickEvents.END_CLIENT_TICK.register(helper::tick);
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof TitleScreen)) return;
			Screens.getWidgets(screen).add(helper.joinButton(screen));
			Button mods = helper.modsButton(screen);
			if (mods != null) Screens.getWidgets(screen).add(mods);
		});
	}

	@Override
	public String version() {
		return FabricLoader.getInstance().getModContainer("agartha").orElseThrow().getMetadata().getVersion().getFriendlyString();
	}

	@Override
	public String name() {
		return "fabric";
	}

	@Override
	public Path file() {
		ModOrigin origin = FabricLoader.getInstance().getModContainer("agartha").orElseThrow().getOrigin();
		return origin.getKind() == ModOrigin.Kind.PATH ? origin.getPaths().getFirst() : null;
	}

	@Override
	public Path configDir() {
		return FabricLoader.getInstance().getConfigDir();
	}

	@Override
	public boolean serverListens(CustomPacketPayload.Type<Wire> channel) {
		return ClientPlayNetworking.canSend(channel);
	}

	@Override
	public void send(Wire wire) {
		ClientPlayNetworking.send(wire);
	}
}
