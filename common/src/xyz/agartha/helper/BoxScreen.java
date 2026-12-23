package xyz.agartha.helper;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** A screen with a centred, framed box and a title. Closing it returns to the screen it was opened from. */
abstract class BoxScreen extends Screen {
	static final int ACCENT = 0xFF55FFFF;
	static final int PADDING = 10;

	final Helper helper;
	final Screen parent;
	int left;
	int top;
	int boxWidth;
	int boxHeight;

	BoxScreen(Helper helper, Screen parent, String title) {
		super(Component.literal(title));
		this.helper = helper;
		this.parent = parent;
	}

	void place(int wantedWidth, int wantedHeight) {
		boxWidth = Math.min(wantedWidth, width - 12);
		boxHeight = Math.min(wantedHeight, height - 8);
		left = (width - boxWidth) / 2;
		top = (height - boxHeight) / 2;
	}

	void command(String command) {
		minecraft.getConnection().sendCommand(command);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		graphics.fill(left, top, left + boxWidth, top + boxHeight, 0xD8101820);
		graphics.outline(left, top, boxWidth, boxHeight, ACCENT);
		graphics.text(font, title, left + PADDING, top + PADDING, ACCENT);
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
