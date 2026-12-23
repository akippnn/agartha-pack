package com.loohp.imageframe;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.loohp.imageframe.configuration.Configuration;
import com.loohp.imageframe.object.ImageMapData;
import com.loohp.imageframe.object.MultipartHdMapInfo;
import com.loohp.imageframe.payload.ClientboundAcknowledgement;
import com.loohp.imageframe.payload.ClientboundHdImageMultipartResponse;
import com.loohp.imageframe.payload.ClientboundHdImageResponse;
import com.loohp.imageframe.payload.ClientboundImageMapDetailsResponse;
import com.loohp.imageframe.payload.ClientboundImageUpdatedSignal;
import com.loohp.imageframe.payload.ServerboundAcknowledgement;
import com.loohp.imageframe.payload.ServerboundHdImageRequest;
import com.loohp.imageframe.payload.ServerboundImageMapDetailsRequest;
import com.mojang.blaze3d.platform.NativeImage;
import eu.midnightdust.lib.config.MidnightConfig;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

// Modified for the Agartha pack on 2026-12-23: ported from Fabric to NeoForge. See NOTICE.md.
@Mod(value = "imageframeclient", dist = Dist.CLIENT)
public class ImageFrameClient {

    public static final Logger LOGGER = LoggerFactory.getLogger("imageframeclient");
    public static ImageFrameClient MOD;

    private final AtomicBoolean currentServerSupported = new AtomicBoolean(false);
    private final Int2ObjectMap<Optional<HdMapTexture>> loadedHdImages = new Int2ObjectOpenHashMap<>();
    private final Int2ObjectMap<Optional<ImageMapData>> imageMapData = new Int2ObjectOpenHashMap<>();
    private final Cache<Integer, MultipartHdMapInfo> pendingMultipart = CacheBuilder.newBuilder().expireAfterAccess(Duration.of(10, ChronoUnit.SECONDS)).build();

    public ImageFrameClient(IEventBus modBus) {
        MOD = this;
        LOGGER.info("Hello world from ImageFrame Client!");
        MidnightConfig.init("imageframeclient", Configuration.class);

        modBus.addListener(RegisterPayloadHandlersEvent.class, this::registerPayloads);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> {
            currentServerSupported.set(false);
            imageMapData.clear();
            pendingMultipart.invalidateAll();
            clearLoadedHdMaps();
        });
    }

    private void registerPayloads(RegisterPayloadHandlersEvent event) {
        // Optional, because the ImageFrame plugin runs on servers that do not take part in NeoForge's negotiation.
        PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToServer(ServerboundAcknowledgement.ID, ServerboundAcknowledgement.CODEC, (payload, context) -> {});
        registrar.playToServer(ServerboundHdImageRequest.ID, ServerboundHdImageRequest.CODEC, (payload, context) -> {});
        registrar.playToServer(ServerboundImageMapDetailsRequest.ID, ServerboundImageMapDetailsRequest.CODEC, (payload, context) -> {});

        registrar.playToClient(ClientboundAcknowledgement.ID, ClientboundAcknowledgement.CODEC, (payload, context) -> {
            ServerboundAcknowledgement reply = new ServerboundAcknowledgement(payload.id());
            ClientPacketDistributor.sendToServer(reply);
            currentServerSupported.set(true);
            if (Configuration.notifyWhenServerSupports) {
                SystemToast.add(
                        Minecraft.getInstance().gui.toastManager(),
                        SystemToast.SystemToastId.UNSECURE_SERVER_WARNING,
                        Component.translatable("imageframeclient.message.server_supported.title").withStyle(ChatFormatting.GOLD),
                        Component.translatable("imageframeclient.message.server_supported.description")
                );
            }
        });

        registrar.playToClient(ClientboundHdImageResponse.ID, ClientboundHdImageResponse.CODEC, (payload, context) -> {
            if (Configuration.useNativeResMapImages) {
                try {
                    int mapId = payload.mapId();
                    if (payload.requestAccepted()) {
                        Optional<Integer> opt = payload.multipart();
                        byte[] data = payload.data();
                        if (opt.isPresent()) {
                            MultipartHdMapInfo info = new MultipartHdMapInfo();
                            info.put(0, data);
                            pendingMultipart.put(opt.get(), info);
                        } else if (data.length > 0) {
                            loadHdMapTexture(mapId, data);
                        }
                    } else {
                        releaseHdMapTexture(mapId);
                    }
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        });
        registrar.playToClient(ClientboundHdImageMultipartResponse.ID, ClientboundHdImageMultipartResponse.CODEC, (payload, context) -> {
            if (Configuration.useNativeResMapImages) {
                try {
                    int mapId = payload.mapId();
                    int multipartId = payload.multipart();
                    MultipartHdMapInfo info = pendingMultipart.getIfPresent(multipartId);
                    if (info != null) {
                        byte[] data = payload.data();
                        int index = payload.index();
                        if (data.length > 0) {
                            info.put(index, data);
                        }
                        if (payload.end()) {
                            info.setLastIndex(index);
                        }
                        if (info.isCompleted()) {
                            pendingMultipart.invalidate(multipartId);
                            loadHdMapTexture(mapId, info.complete());
                        }
                    }
                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        });

        registrar.playToClient(ClientboundImageUpdatedSignal.ID, ClientboundImageUpdatedSignal.CODEC, (payload, context) -> {
            for (int index : payload.indexes()) {
                imageMapData.remove(index);
            }
            for (int mapId : payload.mapIds()) {
                releaseHdMapTexture(mapId);
            }
        });

        registrar.playToClient(ClientboundImageMapDetailsResponse.ID, ClientboundImageMapDetailsResponse.CODEC, (payload, context) -> {
            if (payload.width() > 0 && payload.height() > 0) {
                imageMapData.put(payload.index(), Optional.of(new ImageMapData(payload.width(), payload.height(), payload.mapIds())));
            }
        });
    }

    private void loadHdMapTexture(int mapId, byte[] data) throws IOException {
        Identifier id = Identifier.fromNamespaceAndPath("imageframe", "hdmap_" + mapId);
        TextureResources texture;
        try (NativeImage src = NativeImage.read(data)) {
            texture = uploadHdMapTexture(id, src);
        }
        TextureManager textureManager = Minecraft.getInstance().getTextureManager();
        try {
            textureManager.registerProvider(id, new ExternalTextureProvider(texture));
        } catch (RuntimeException | Error e) {
            texture.close();
            throw e;
        }
        Optional<HdMapTexture> previous = loadedHdImages.put(mapId, Optional.of(new HdMapTexture(id, texture)));
        if (previous != null) {
            previous.ifPresent(old -> old.resources().close());
        }
    }

    private TextureResources uploadHdMapTexture(Identifier id, NativeImage src) {
        int size = Configuration.maxImageSize.getMaxSize();
        if (src.getWidth() <= size) {
            return TextureResources.from2dImage(id::getPath, src);
        }
        try (NativeImage dst = new NativeImage(size, size, false)) {
            src.resizeSubRectTo(0, 0, src.getWidth(), src.getHeight(), dst);
            return TextureResources.from2dImage(id::getPath, dst);
        }
    }

    private void releaseHdMapTexture(int mapId) {
        Optional<HdMapTexture> texture = loadedHdImages.remove(mapId);
        if (texture != null) {
            texture.ifPresent(HdMapTexture::release);
        }
    }

    @SuppressWarnings("OptionalAssignedToNull")
    public Identifier getOrRequestLoadedHdMap(int mapId) {
        Optional<HdMapTexture> result = loadedHdImages.get(mapId);
        if (result == null) {
            if (currentServerSupported.get()) {
                ServerboundHdImageRequest request = new ServerboundHdImageRequest(mapId);
                ClientPacketDistributor.sendToServer(request);
                loadedHdImages.put(mapId, Optional.empty());
            }
            return null;
        }
        return result.map(HdMapTexture::id).orElse(null);
    }

    public void clearLoadedHdMaps() {
        loadedHdImages.values().forEach(texture -> texture.ifPresent(HdMapTexture::release));
        loadedHdImages.clear();
    }

    @SuppressWarnings("OptionalAssignedToNull")
    public ImageMapData getOrRequestImageMapData(int index) {
        Optional<ImageMapData> result = imageMapData.get(index);
        if (result == null) {
            if (currentServerSupported.get()) {
                ServerboundImageMapDetailsRequest request = new ServerboundImageMapDetailsRequest(index);
                ClientPacketDistributor.sendToServer(request);
                imageMapData.put(index, Optional.empty());
            }
            return null;
        }
        return result.orElse(null);
    }

    private record HdMapTexture(Identifier id, TextureResources resources) {

        private void release() {
            // ExternalTextureProvider unregisters the handle without closing the GPU resources.
            Minecraft.getInstance().getTextureManager().release(id);
            resources.close();
        }
    }
}
