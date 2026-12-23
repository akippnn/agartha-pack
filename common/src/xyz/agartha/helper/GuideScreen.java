package xyz.agartha.helper;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The pack's keys, as the player has them set, and a few tips. When it is required, it can only be closed
 * {@value #WAIT_SECONDS} seconds after the player has scrolled to the end.
 */
final class GuideScreen extends BoxScreen {
	private static final int WAIT_SECONDS = 5;
	private static final int TICKS_PER_SECOND = 20;
	private static final int TEXT = 0xFFC8D4DA;

	private record Line(FormattedCharSequence text, int color, String key, int keyColor, int height) {}

	private final boolean required;
	private int ticksLeft;
	private boolean reachedEnd;
	private double scroll;
	private Guide guide;
	private Button done;

	GuideScreen(Helper helper, Screen parent, boolean required) {
		super(helper, parent, required ? "Welcome to Agartha" : "Keys and tips");
		this.required = required;
		ticksLeft = required ? WAIT_SECONDS * TICKS_PER_SECOND : 0;
	}

	@Override
	protected void init() {
		place(340, 230);
		guide = addRenderableWidget(new Guide(left + PADDING, top + 26, boxWidth - 2 * PADDING, boxHeight - 60));
		guide.setScrollAmount(scroll);
		done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> finish())
			.bounds(left + PADDING, top + boxHeight - 28, boxWidth - 2 * PADDING, 20).build());
		setInitialFocus(guide);
		refresh();
	}

	@Override
	public void tick() {
		scroll = guide.scrollAmount();
		if (scroll >= guide.maxScrollAmount() - 1) reachedEnd = true;
		if (reachedEnd && ticksLeft > 0) ticksLeft--;
		refresh();
	}

	private void refresh() {
		done.active = ticksLeft == 0;
		done.setMessage(ticksLeft == 0 ? required ? CommonComponents.GUI_CONTINUE : CommonComponents.GUI_DONE
			: Component.literal(reachedEnd ? "Continue in " + (ticksLeft + TICKS_PER_SECOND - 1) / TICKS_PER_SECOND : "Scroll down to continue"));
	}

	private void finish() {
		if (ticksLeft > 0) return;
		if (required) helper.guideRead();
		onClose();
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return !required;
	}

	private final class Guide extends AbstractScrollArea {
		private final List<Line> lines = new ArrayList<>();
		private int contentHeight;

		Guide(int x, int y, int width, int height) {
			super(x, y, width, height, Component.literal("Keys and tips"), defaultSettings(16));
			heading("Your keys");
			key(helper.menuKey, "Agartha menu: everything below is in it");
			key(Keys.find(Keys.VOICE), "Voice chat: microphone, volume, push to talk");
			key(Keys.find(Keys.EMOTES), "Emote wheel");
			key(Keys.find(Keys.FIRST_PERSON), "Show or hide your own body in first person");
			key(Keys.find(Keys.MODEL), "Player model: gestures and editor");
			key(minecraft.options.keyTogglePerspective, "Change camera, to see your own emotes and skin");
			key(minecraft.options.keyPlayerList, "Who is online (hold)");
			key(minecraft.options.keyChat, "Chat");
			paragraph("Orange means another action uses the same key. Red means no key is set. To change keys, go to Options, Controls, Key Binds.");
			heading("Tips");
			paragraph("Voice chat is by distance. People hear you better when you are close, and walls muffle you.");
			paragraph("Pick a skin in the menu under Skins. Paid accounts can go back to their original skin there.");
			paragraph("Hold a music disc and open Music in the menu to put a song on it. Then play it in a jukebox.");
			paragraph("Pictures in the menu turns an image into maps you can hang in item frames.");
			paragraph("You can read this again at any time: open the menu and click Keys and tips.");
		}

		private void add(Line line) {
			lines.add(line);
			contentHeight += line.height;
		}

		private void heading(String text) {
			add(new Line(Component.literal(text).getVisualOrderText(), ACCENT, null, 0, 16));
		}

		private void key(KeyMapping key, String text) {
			if (key == null) return;
			int color = key.isUnbound() ? Card.KEY_MISSING : Keys.sharedWith(key) != null ? Card.KEY_SHARED : Card.KEY_OK;
			String name = key.isUnbound() ? "no key" : key.getTranslatedKeyMessage().getString();
			List<FormattedCharSequence> parts = font.split(Component.literal(text), width - 74);
			for (int i = 0; i < parts.size(); i++) {
				add(new Line(parts.get(i), 0xFFFFFFFF, i == 0 ? name : "", color, i == parts.size() - 1 ? 16 : 10));
			}
		}

		private void paragraph(String text) {
			List<FormattedCharSequence> parts = font.split(Component.literal(text), width - 14);
			for (int i = 0; i < parts.size(); i++) add(new Line(parts.get(i), TEXT, null, 0, i == parts.size() - 1 ? 16 : 10));
		}

		@Override
		protected int contentHeight() {
			return contentHeight;
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			int step = switch (event.key()) {
				case InputConstants.KEY_DOWN -> 16;
				case InputConstants.KEY_UP -> -16;
				case InputConstants.KEY_PAGEDOWN -> height;
				case InputConstants.KEY_PAGEUP -> -height;
				default -> 0;
			};
			if (step == 0) return super.keyPressed(event);
			setScrollAmount(scrollAmount() + step);
			return true;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			graphics.enableScissor(getX(), getY(), getX() + width, getY() + height);
			int y = getY() + 2 - (int) scrollAmount();
			for (Line line : lines) {
				if (y > getY() - 16 && y < getY() + height) {
					if (line.key == null) {
						graphics.text(font, line.text, getX(), y, line.color);
					} else {
						if (!line.key.isEmpty()) {
							String name = font.plainSubstrByWidth(line.key, 48);
							graphics.outline(getX(), y - 2, font.width(name) + 6, 12, line.keyColor);
							graphics.text(font, name, getX() + 3, y, line.keyColor, false);
						}
						graphics.text(font, line.text, getX() + 60, y, line.color);
					}
				}
				y += line.height;
			}
			graphics.disableScissor();
			extractScrollbar(graphics);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, getMessage());
		}
	}
}
