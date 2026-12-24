package xyz.agartha.helper;

import java.io.IOException;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Switches the pack's files on and off, one by one or a whole group. Mods need a restart of the game, the rest does not. */
final class ModsScreen extends BoxScreen {
	private static final int ROW = 14;
	private static final int BOX = 9;
	private static final int DIM = 0xFFA8B8C0;
	private static final Identifier RESTART = Identifier.fromNamespaceAndPath("agartha", "textures/gui/restart.png");
	private static final int RESTART_SIZE = 9;

	private final ModList mods;
	private double scroll;
	private Rows rows;
	private Button save;

	ModsScreen(Helper helper, Screen parent, ModList mods) {
		super(helper, parent, "Agartha mods");
		this.mods = mods;
	}

	@Override
	protected void init() {
		place(360, 252);
		rows = addRenderableWidget(new Rows(left + PADDING, top + 26, boxWidth - 2 * PADDING, boxHeight - 72));
		rows.setScrollAmount(scroll);
		int half = (boxWidth - 2 * PADDING - 4) / 2;
		save = addRenderableWidget(Button.builder(Component.literal("Save and quit game"), button -> save())
			.bounds(left + PADDING, top + boxHeight - 28, half, 20).build());
		addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose())
			.bounds(left + PADDING + half + 4, top + boxHeight - 28, half, 20).build());
		refresh();
	}

	private void refresh() {
		save.active = mods.changed();
		save.setMessage(Component.literal(mods.changed() && !mods.needsRestart() ? "Apply" : "Save and quit game"));
	}

	@Override
	public void tick() {
		scroll = rows.scrollAmount();
	}

	private void save() {
		try {
			if (!mods.needsRestart()) {
				ResourcePacks.change(helper.updater, mods.switches());
				ModsScreen again = new ModsScreen(helper, parent, ModList.load(helper.updater));
				again.scroll = scroll;
				minecraft.gui.setScreen(again);
				return;
			}
			mods.applyAfterExit();
			minecraft.stop();
		} catch (IOException e) {
			save.setMessage(Component.literal("Could not save"));
			save.active = false;
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		if (helper.updater.updateComing()) graphics.text(font, "An update comes with your next start", left + PADDING, top + boxHeight - 41, DIM);
	}

	private final class Rows extends AbstractScrollArea {
		Rows(int x, int y, int width, int height) {
			super(x, y, width, height, Component.literal("Agartha mods"), defaultSettings(ROW));
		}

		@Override
		protected int contentHeight() {
			int height = 0;
			for (String group : mods.groups()) height += (mods.in(group).size() + 1) * ROW + 6;
			return height;
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			if (isOverScrollbar(event.x(), event.y())) return;
			int y = getY() - (int) scrollAmount();
			for (String group : mods.groups()) {
				List<PackList.Entry> entries = mods.in(group);
				if (hit(event.y(), y)) {
					boolean on = entries.stream().noneMatch(mods::isOn);
					entries.forEach(mod -> mods.set(mod, on));
				}
				y += ROW;
				for (PackList.Entry mod : entries) {
					if (hit(event.y(), y)) mods.set(mod, !mods.isOn(mod));
					y += ROW;
				}
				y += 6;
			}
			refresh();
		}

		private static boolean hit(double mouse, int y) {
			return mouse >= y && mouse < y + ROW;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			graphics.enableScissor(getX(), getY(), getX() + width, getY() + height);
			int y = getY() - (int) scrollAmount();
			for (String group : mods.groups()) {
				List<PackList.Entry> entries = mods.in(group);
				long on = entries.stream().filter(mods::isOn).count();
				box(graphics, getX(), y, on == entries.size(), on > 0);
				graphics.text(font, group, getX() + BOX + 6, y + 3, ACCENT);
				if (mods.needsRestart(group)) {
					int x = getX() + BOX + 6 + font.width(group) + 8;
					graphics.blit(GuiPipeline.TEXTURED, RESTART, x, y + 2, 0, 0, RESTART_SIZE, RESTART_SIZE, RESTART_SIZE, RESTART_SIZE);
					graphics.text(font, "Restart required", x + RESTART_SIZE + 4, y + 3, Card.KEY_SHARED);
				}
				y += ROW;
				for (PackList.Entry mod : entries) {
					boolean isOn = mods.isOn(mod);
					box(graphics, getX() + 14, y, isOn, isOn);
					int x = getX() + 14 + BOX + 6;
					graphics.text(font, mod.title(), x, y + 3, isOn ? 0xFFFFFFFF : DIM);
					x += font.width(mod.title()) + 8;
					graphics.text(font, shorten(mod.why(), getX() + width - 10 - x), x, y + 3, DIM, false);
					y += ROW;
				}
				y += 6;
			}
			graphics.disableScissor();
			extractScrollbar(graphics);
		}

		private String shorten(String text, int width) {
			if (font.width(text) <= width) return text;
			return font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))).stripTrailing() + "...";
		}

		/** Full when all is on, a small square when only some is. */
		private static void box(GuiGraphicsExtractor graphics, int x, int y, boolean all, boolean some) {
			graphics.outline(x, y + 2, BOX, BOX, some ? ACCENT : DIM);
			int inset = all ? 2 : 3;
			if (some) graphics.fill(x + inset, y + 2 + inset, x + BOX - inset, y + 2 + BOX - inset, all ? ACCENT : DIM);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, getMessage());
		}
	}
}
