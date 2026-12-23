package xyz.agartha.helper;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A menu entry with an icon, a title, a short description and, if it has one, the key the player set for it. */
final class Card extends AbstractButton {
	static final int KEY_OK = 0xFF55FFFF;
	static final int KEY_SHARED = 0xFFFFC04D;
	static final int KEY_MISSING = 0xFFFF6B6B;

	private final ItemStack icon;
	private final String description;
	private final KeyMapping key;
	private final KeyMapping sharedWith;
	private final Runnable action;

	Card(int x, int y, int width, int height, ItemStack icon, String title, String description, KeyMapping key, Runnable action) {
		super(x, y, width, height, Component.literal(title));
		this.icon = icon;
		this.description = description;
		this.key = key;
		this.action = action;
		sharedWith = key == null ? null : Keys.sharedWith(key);
		if (key != null && key.isUnbound()) {
			setTooltip(Tooltip.create(Component.literal("No key is set. Click to choose one.")));
		} else if (sharedWith != null) {
			setTooltip(Tooltip.create(Component.literal("This key is also used for: ").append(Component.translatable(sharedWith.getName()))));
		}
	}

	@Override
	public void onPress(InputWithModifiers input) {
		action.run();
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics) {
		Font font = Minecraft.getInstance().font;
		boolean lit = (isHovered() || isFocused());
		graphics.fill(getX(), getY(), getX() + width, getY() + height, lit ? 0xE0284050 : 0xC0182630);
		graphics.outline(getX(), getY(), width, height, lit ? KEY_OK : 0xFF35505E);
		graphics.item(icon, getX() + 6, getY() + (height - 16) / 2);
		int textX = getX() + 28;
		int right = getX() + width - 6;
		int titleY = getY() + (height - 20) / 2;
		if (key != null) {
			String name = key.isUnbound() ? "no key" : key.getTranslatedKeyMessage().getString();
			int color = key.isUnbound() ? KEY_MISSING : sharedWith != null ? KEY_SHARED : KEY_OK;
			int badge = font.width(name) + 6;
			graphics.outline(right - badge, titleY - 2, badge, 12, color);
			graphics.text(font, name, right - badge + 3, titleY, color, false);
			right -= badge + 4;
		}
		graphics.text(font, font.plainSubstrByWidth(getMessage().getString(), right - textX), textX, titleY, 0xFFFFFFFF);
		graphics.text(font, font.plainSubstrByWidth(description, getX() + width - 6 - textX), textX, titleY + 12, 0xFFA8B8C0, false);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
