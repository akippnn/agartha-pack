package xyz.agartha.helper;

import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * A list with a scroll bar that the mouse can drag. The game's class moves the bar once a drag has started, but leaves
 * the start to its subclasses; without it, clicks on the bar do nothing.
 */
abstract class ScrollList extends AbstractScrollArea {
	/** @param step how far one notch of the mouse wheel goes */
	ScrollList(int x, int y, int width, int height, String name, int step) {
		super(x, y, width, height, Component.literal(name), defaultSettings(step));
	}

	/** Called for a click on the list itself, never for one on the scroll bar. */
	void select(MouseButtonEvent event) {}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		boolean onBar = updateScrolling(event);
		return super.mouseClicked(event, doubleClick) || onBar;
	}

	@Override
	public final void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (!scrollable() || !isOverScrollbar(event.x(), event.y())) select(event);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, getMessage());
	}
}
