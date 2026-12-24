package xyz.agartha.helper.mixin;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import xyz.agartha.helper.ResourcePacks;

/** Adds the resource packs of {@link ResourcePacks} and keeps them selected at their place. */
@Mixin(PackRepository.class)
abstract class PackRepositoryMixin {
	/** In their own order, which the map of available packs does not promise to keep. */
	@Unique
	private List<Pack> agartha$packs = List.of();

	@Inject(method = "discoverAvailable", at = @At("RETURN"), cancellable = true)
	private void agartha$discover(CallbackInfoReturnable<Map<String, Pack>> result) {
		if (!ResourcePacks.isForResources((PackRepository) (Object) this)) return;
		agartha$packs = ResourcePacks.load();
		Map<String, Pack> all = new LinkedHashMap<>(result.getReturnValue());
		for (Pack pack : agartha$packs) all.put(pack.getId(), pack);
		result.setReturnValue(Collections.unmodifiableMap(all));
	}

	@Inject(method = "rebuildSelected", at = @At("RETURN"), cancellable = true)
	private void agartha$place(CallbackInfoReturnable<List<Pack>> result) {
		if (!agartha$packs.isEmpty()) result.setReturnValue(List.copyOf(ResourcePacks.placed(result.getReturnValue(), agartha$packs)));
	}
}
