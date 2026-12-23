package xyz.agartha.helper;

import java.io.IOException;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Greets the player the first time the game starts with the pack. Its only button joins the server, or first gets the
 * mods if only this one is installed.
 */
final class WelcomeScreen extends BoxScreen {
	private static final int DIM = 0xFFA8B8C0;
	private static final int BAR = 0x5055FFFF;

	private final Updater updater;
	private Button button;
	private boolean failed;

	WelcomeScreen(Helper helper, Screen parent) {
		super(helper, parent, "Welcome to Agartha");
		updater = helper.updater;
	}

	@Override
	protected void init() {
		boolean first = updater.isFirst();
		place(first ? 280 : 220, first ? 84 : 62);
		button = addRenderableWidget(Button.builder(Component.empty(), button -> press())
			.bounds(left + PADDING, top + boxHeight - 30, boxWidth - 2 * PADDING, 20).build());
		tick();
		setInitialFocus(button);
	}

	/** What the button stands for. Without mods to download, that is always joining. */
	private Updater.Status status() {
		return updater.isFirst() ? updater.status() : Updater.Status.CURRENT;
	}

	private void press() {
		switch (status()) {
			case OFFERED, FAILED -> updater.download();
			case READY -> {
				try {
					updater.apply();
					minecraft.stop();
				} catch (IOException e) {
					failed = true;
				}
			}
			case CURRENT -> helper.join(parent);
			default -> {}
		}
	}

	@Override
	public void tick() {
		Updater.Status status = status();
		button.active = status != Updater.Status.CHECKING && status != Updater.Status.LOADING;
		button.setMessage(Component.literal(switch (status) {
			case CHECKING -> "One moment...";
			case CURRENT -> "Join Agartha";
			case OFFERED -> "Download mods (" + updater.megabytes() + " MB)";
			case LOADING -> updater.loadedMegabytes() + " of " + updater.megabytes() + " MB";
			case READY -> "Quit to finish";
			case FAILED -> "Try again";
		}));
	}

	private String text() {
		if (failed) return "Could not save. Is the disk full?";
		return switch (status()) {
			case OFFERED -> "Get all the mods for the server.";
			case LOADING -> "Downloading the mods.";
			case READY -> "Almost done. Start the game again after it closes.";
			case FAILED -> "The download stopped. Check your internet.";
			default -> "";
		};
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		int x = left + PADDING;
		int y = top + 26;
		graphics.text(font, text(), x, y, failed || status() == Updater.Status.FAILED ? Card.KEY_MISSING : DIM);
		if (status() != Updater.Status.LOADING) return;
		int width = boxWidth - 2 * PADDING;
		graphics.fill(x, y + 13, x + width, y + 15, BAR);
		graphics.fill(x, y + 13, x + (int) (width * updater.progress()), y + 15, ACCENT);
	}
}
