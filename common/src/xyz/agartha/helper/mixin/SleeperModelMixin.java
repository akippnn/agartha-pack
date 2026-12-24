package xyz.agartha.helper.mixin;

import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xyz.agartha.helper.EyeView;

/** Comes after the Player Animation Library, whose priority is 2001. */
@Mixin(value = PlayerModel.class, priority = 2100)
abstract class SleeperModelMixin {
	/** Players share the model and the game never shows the head again by itself. Other mods may hide it too, so only what was hidden here comes back. */
	@Unique
	private boolean agartha$hidHead;

	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("RETURN"))
	private void agartha$hideHead(AvatarRenderState state, CallbackInfo info) {
		boolean hide = ((EyeView) state).agartha$isFromEyes();
		if (hide || agartha$hidHead) ((PlayerModel) (Object) this).head.visible = !hide;
		agartha$hidHead = hide;
	}
}
