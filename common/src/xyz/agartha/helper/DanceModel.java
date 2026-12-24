package xyz.agartha.helper;

import com.zigythebird.playeranimcore.animation.Animation;
import com.zigythebird.playeranimcore.network.AnimationBinary;
import io.github.kosmx.emotes.arch.gui.widgets.PlayerPreview;
import io.github.kosmx.emotes.arch.screen.utils.UnsafeMannequin;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.social.EntityPortraitWidget;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.entity.state.EntityRenderState;

/**
 * The player's own figure doing a dance on the screen. Only this class needs Emotecraft: without it, or with a version
 * that differs too much, creating one throws a {@link LinkageError}.
 */
final class DanceModel extends PlayerPreview {
	/** How much of the height a standing player takes. The rest is room for jumps and raised arms. */
	private static final float FILL = 0.5f;
	private static final float PLAYER_HEIGHT = 1.875f;

	DanceModel(Minecraft client) {
		super(client.getGameProfile(), 0, 0, 0, 0, false);
		// The server can give players another skin than their account has. The player list knows it.
		PlayerInfo listed = client.getConnection() == null ? null : client.getConnection().getPlayerInfo(client.getUser().getProfileId());
		if (listed != null) mannequin = new UnsafeMannequin(null, listed.getProfile());
		active = false;
	}

	/** The version of the animation format that {@link #dance} reads. */
	static int format() {
		return AnimationBinary.getCurrentVersion();
	}

	/** Starts a dance over and over, also one that ends by itself when it is danced. */
	void dance(byte[] data) {
		Animation emote = AnimationBinary.read(Unpooled.wrappedBuffer(data), format());
		boolean ends = emote.loopType() == Animation.LoopType.PLAY_ONCE || emote.loopType() == Animation.LoopType.HOLD_ON_LAST_FRAME;
		playAnimation(emote, ends ? Animation.LoopType.LOOP : Animation.LoopType.DEFAULT, false);
	}

	/** @param size width and height of the square around the figure */
	void place(int centerX, int centerY, int size) {
		setSize(size, size);
		setPosition(centerX - size / 2, centerY - size / 2);
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		EntityRenderState figure = Minecraft.getInstance().getEntityRenderDispatcher().extractEntity(mannequin, 1);
		figure.shadowPieces.clear();
		figure.outlineColor = 0;
		// Without turning, because the figure would follow the mouse to every dance that is pointed at.
		EntityPortraitWidget.extractEntityInInventoryFollowsMouse(graphics, getX(), getY(), getRight(), getBottom(),
			getHeight() * FILL / PLAYER_HEIGHT, 0.0625f, 0, figure);
	}
}
