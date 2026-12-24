package xyz.agartha.helper;

import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** All dances of the server, with a search. A click puts one in the slot this was opened for, or else starts it. */
final class DanceStore extends BoxScreen {
	private static final int ROW = 14;
	private static final int COLUMNS = 2;
	private static final int DIM = 0xFFA8B8C0;

	private final int slot;
	private String search = "";
	private List<String> found = List.of();
	private Rows rows;

	/** @param slot the slot to fill, or -1 to start the dance that is clicked */
	DanceStore(Helper helper, Screen parent, int slot) {
		super(helper, parent, slot < 0 ? "All dances" : "Choose a dance for this slot");
		this.slot = slot;
	}

	@Override
	protected void init() {
		place(340, 250);
		int inner = boxWidth - 2 * PADDING;
		EditBox box = new EditBox(font, left + PADDING, top + 24, inner, 18, Component.literal("Search"));
		box.setMaxLength(40);
		box.setValue(search);
		box.setHint(Component.literal("Search"));
		box.setResponder(text -> {
			search = text;
			found = helper.dances.matching(text);
			rows.setScrollAmount(0);
		});
		addRenderableWidget(box);
		setInitialFocus(box);
		found = helper.dances.matching(search);
		rows = addRenderableWidget(new Rows(left + PADDING, top + 47, inner, boxHeight - 80));
		int half = (inner - 4) / 2;
		if (slot >= 0) addRenderableWidget(Button.builder(Component.literal("Empty this slot"), button -> put(""))
			.bounds(left + PADDING, top + boxHeight - 28, half, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose())
			.bounds(left + PADDING + half + 4, top + boxHeight - 28, half, 20).build());
	}

	@Override
	public void tick() {
		if (found.isEmpty() && search.isEmpty()) found = helper.dances.matching("");
	}

	private void put(String name) {
		helper.putDance(slot, name);
		onClose();
	}

	private void click(String name) {
		if (slot >= 0) {
			put(name);
			return;
		}
		minecraft.gui.setScreen(null);
		helper.dances.start(name);
	}

	@Override
	public void onClose() {
		if (parent instanceof DanceWheel wheel) wheel.stay();
		super.onClose();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		String count = found.size() + (found.size() == 1 ? " dance" : " dances");
		graphics.text(font, count, left + boxWidth - PADDING - font.width(count), top + PADDING, DIM);
	}

	private final class Rows extends AbstractScrollArea {
		Rows(int x, int y, int width, int height) {
			super(x, y, width, height, Component.literal("Dances"), defaultSettings(ROW));
		}

		@Override
		protected int contentHeight() {
			return (found.size() + COLUMNS - 1) / COLUMNS * ROW;
		}

		private int columnWidth() {
			return (width - 10) / COLUMNS;
		}

		private int at(double x, double y) {
			int column = (int) ((x - getX()) / columnWidth());
			int index = (int) ((y - getY() + scrollAmount()) / ROW) * COLUMNS + column;
			return !isMouseOver(x, y) || column >= COLUMNS || index >= found.size() ? -1 : index;
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			int index = isOverScrollbar(event.x(), event.y()) ? -1 : at(event.x(), event.y());
			if (index >= 0) click(found.get(index));
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			int lit = at(minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()), minecraft.mouseHandler.getScaledYPos(minecraft.getWindow()));
			graphics.enableScissor(getX(), getY(), getX() + width, getY() + height);
			int first = (int) (scrollAmount() / ROW) * COLUMNS;
			int last = Math.min(found.size(), first + (height / ROW + 2) * COLUMNS);
			for (int i = first; i < last; i++) {
				int x = getX() + i % COLUMNS * columnWidth();
				int y = getY() + i / COLUMNS * ROW - (int) scrollAmount();
				if (i == lit) graphics.fill(x, y, x + columnWidth() - 2, y + ROW - 1, 0xE0284050);
				boolean group = helper.dances.isGroup(found.get(i));
				if (group) Dances.mark(graphics, x + columnWidth() - Dances.MARK_WIDTH - 6, y + 2);
				graphics.text(font, font.plainSubstrByWidth(found.get(i), columnWidth() - (group ? 24 : 10)), x + 4, y + 3, i == lit ? 0xFFFFD65C : 0xFFFFFFFF);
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
