package xyz.agartha.helper.mixin;

import java.util.List;
import net.minecraft.client.gui.screens.packs.PackSelectionModel;
import net.minecraft.server.packs.repository.Pack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.agartha.helper.ResourcePacks;

/** Leaves the packs of {@link ResourcePacks} out of the game's list of resource packs. */
@Mixin(PackSelectionModel.class)
abstract class PackSelectionModelMixin {
	@Shadow
	@Final
	private List<Pack> selected;
	@Shadow
	@Final
	private List<Pack> unselected;

	@Inject(method = {"<init>", "findNewPacks"}, at = @At("RETURN"))
	private void agartha$hide(CallbackInfo info) {
		selected.removeIf(ResourcePacks::isOurs);
		unselected.removeIf(ResourcePacks::isOurs);
	}
}
