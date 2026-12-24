package xyz.agartha.helper.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import xyz.agartha.helper.EyeView;

/** Finds the sleeping player the camera looks out of, and takes off what is on their head. */
@Mixin(LevelExtractor.class)
abstract class SleeperExtractMixin {
	@ModifyExpressionValue(method = "extractVisibleEntities", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"))
	private EntityRenderState agartha$mark(EntityRenderState state, @Local(argsOnly = true) Camera camera, @Local Entity entity) {
		if (!(state instanceof AvatarRenderState avatar)) return state;
		boolean fromEyes = entity == camera.entity() && !camera.isDetached() && entity instanceof LivingEntity living && living.isSleeping();
		((EyeView) avatar).agartha$setFromEyes(fromEyes);
		if (fromEyes) {
			avatar.headEquipment = ItemStack.EMPTY;
			avatar.headItem.clear();
			avatar.wornHeadType = null;
		}
		return state;
	}
}
