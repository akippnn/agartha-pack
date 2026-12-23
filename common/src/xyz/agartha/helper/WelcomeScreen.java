package xyz.agartha.helper;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Greets the player the first time the game starts with the pack. Its only button joins the server. */
final class WelcomeScreen extends BoxScreen {
	WelcomeScreen(Helper helper, Screen parent) {
		super(helper, parent, "Welcome to Agartha");
	}

	@Override
	protected void init() {
		place(220, 62);
		Button join = addRenderableWidget(Button.builder(Component.literal("Join Agartha"), button -> helper.join(parent))
			.bounds(left + PADDING, top + boxHeight - 30, boxWidth - 2 * PADDING, 20).build());
		setInitialFocus(join);
	}
}
