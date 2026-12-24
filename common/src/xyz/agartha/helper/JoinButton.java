package xyz.agartha.helper;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** The title screen's button for the server, in the pack's colours and with its icon. */
final class JoinButton extends AbstractButton {
	private static final Identifier ICON = Identifier.fromNamespaceAndPath("agartha", "textures/gui/icon.png");
	private static final int ICON_SIZE = 16;
	private static final int ICON_PIXELS = 32;
	private static final int GOLD = 0xFFFFD65C;

	private final Runnable action;

	JoinButton(int x, int y, int width, int height, Runnable action) {
		super(x, y, width, height, Component.literal("Join Agartha"));
		this.action = action;
	}

	@Override
	public void onPress(InputWithModifiers input) {
		action.run();
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics) {
		boolean lit = active && (isHovered() || isFocused());
		int right = getX() + width;
		int bottom = getY() + height;
		graphics.fillGradient(getX(), getY(), right, bottom, lit ? 0xFF2FA892 : 0xFF1C7468, lit ? 0xFF1B6C78 : 0xFF103C4C);
		graphics.outline(getX(), getY(), width, height, lit ? 0xFFFFFFFF : active ? GOLD : 0xFF6A7A80);
		Font font = Minecraft.getInstance().font;
		String text = font.plainSubstrByWidth(getMessage().getString(), width - ICON_SIZE - 8);
		int x = getX() + (width - ICON_SIZE - 4 - font.width(text)) / 2;
		graphics.blit(GuiPipeline.TEXTURED, ICON, x, getY() + (height - ICON_SIZE) / 2, 0, 0, ICON_SIZE, ICON_SIZE, ICON_PIXELS, ICON_PIXELS, ICON_PIXELS, ICON_PIXELS);
		graphics.text(font, text, x + ICON_SIZE + 4, getY() + (height - 8) / 2, active ? GOLD : 0xFFA0A0A0);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
