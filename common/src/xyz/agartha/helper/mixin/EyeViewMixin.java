package xyz.agartha.helper.mixin;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import xyz.agartha.helper.EyeView;

@Mixin(AvatarRenderState.class)
abstract class EyeViewMixin implements EyeView {
	@Unique
	private boolean agartha$fromEyes;

	@Override
	public boolean agartha$isFromEyes() {
		return agartha$fromEyes;
	}

	@Override
	public void agartha$setFromEyes(boolean fromEyes) {
		agartha$fromEyes = fromEyes;
	}
}
