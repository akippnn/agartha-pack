package xyz.agartha.helper.fabric.mixin;

import net.fabricmc.fabric.api.client.rendering.v1.SubmitRenderPhase;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Lets other mods draw custom parts on a player while Custom Player Models is installed.
 *
 * <p>Custom Player Models hands every player's renderer a wrapper around the game's collector. The wrapper has no
 * {@code submitCustom}, which Fabric API adds to the collectors of the game only, so the default that throws is left. Plasmo
 * Voice calls it for the icon above a player. This passes the call on to the wrapped collector.
 *
 * <p>Does nothing without Custom Player Models, and gives way to a {@code submitCustom} of its own.
 */
@Pseudo
@Mixin(targets = "com.tom.cpm.client.CPMOrderedSubmitNodeCollector", remap = false)
abstract class PlayerModelCollectorMixin {
	@Shadow
	@Final
	private OrderedSubmitNodeCollector collector;

	@Unique(silent = true)
	public <T extends SubmitNode> void submitCustom(SubmitRenderPhase<T> phase, T node) {
		collector.submitCustom(phase, node);
	}
}
