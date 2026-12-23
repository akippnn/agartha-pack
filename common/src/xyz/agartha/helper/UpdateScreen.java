package xyz.agartha.helper;

import java.io.IOException;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Says what an update changes and closes the game for it, now or later. */
final class UpdateScreen extends BoxScreen {
	private static final int DIM = 0xFFA8B8C0;

	private Button restart;

	UpdateScreen(Helper helper, Screen parent) {
		super(helper, parent, "Update ready");
	}

	@Override
	protected void init() {
		place(260, 90);
		int half = (boxWidth - 2 * PADDING - 4) / 2;
		int y = top + boxHeight - 30;
		restart = addRenderableWidget(Button.builder(Component.literal("Restart to update"), button -> restart())
			.bounds(left + PADDING, y, half, 20).build());
		addRenderableWidget(Button.builder(Component.literal("Later"), button -> onClose())
			.bounds(left + PADDING + half + 4, y, half, 20).build());
	}

	private void restart() {
		try {
			helper.updater.apply();
			minecraft.stop();
		} catch (IOException e) {
			restart.setMessage(Component.literal("Could not save"));
			restart.active = false;
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		graphics.text(font, helper.updater.summary(), left + PADDING, top + 26, 0xFFFFFFFF);
		graphics.text(font, "The game closes. Then start it again.", left + PADDING, top + 39, DIM);
	}
}
