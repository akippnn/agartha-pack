package xyz.agartha.helper;

/**
 * What a mixin adds to the state of every drawn player. The game draws the player's own figure while they sleep, also in
 * first person, and then the camera is inside its head.
 */
public interface EyeView {
	/** Whether the camera looks out of this figure's eyes, so that its head must not be drawn. */
	boolean agartha$isFromEyes();

	void agartha$setFromEyes(boolean fromEyes);
}
