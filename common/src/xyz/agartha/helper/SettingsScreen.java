package xyz.agartha.helper;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * Mod Settings: everything in the pack that can be switched, by category. Our own features change at once, resource packs
 * and shaders when the screen closes, and mods with the next start of the game, because the game reads them only then.
 */
final class SettingsScreen extends BoxScreen {
	private static final String OURS = "Agartha";
	private static final int TABS = 112;
	private static final int TAB = 17;
	private static final int ROW = 27;
	private static final int HEADER = 34;
	private static final int SWITCH = 22;
	private static final int WHITE = 0xFFFFFFFF;
	private static final int DIM = 0xFFA8B8C0;
	private static final int LIT = 0xE0284050;
	private static final int TOOLTIP_WIDTH = 210;
	private static final Identifier RESTART = Identifier.fromNamespaceAndPath("agartha", "textures/gui/restart.png");
	private static final int RESTART_SIZE = 9;
	private static final Map<String, String> ABOUT = Map.ofEntries(
		Map.entry(OURS, "Our own features. Everything here changes at once."),
		Map.entry("Emotes and skins", "How you and others look and dance."),
		Map.entry("Voice and sound", "What you hear, and talking to others."),
		Map.entry("Inventory and menus", "Sorting, previews and clearer menus."),
		Map.entry("World effects", "Weather, particles and light. Turn some off if the game is slow."),
		Map.entry("Speed", "Makes the game faster. Without these it is only slower."),
		Map.entry("Animations", "How things, menus and the camera move."),
		Map.entry("Shaders and sky", "Shaders, fog and skies. Shaders need a strong graphics card."),
		Map.entry("Game textures", "The look of blocks and items. Use one of these at a time."),
		Map.entry("Resource packs", "Looks of mobs, tools and menus."));

	/** One line of the list: one of our features, or a file of the pack. */
	private record Row(Feature feature, PackList.Entry file) {
		String title() {
			return feature != null ? feature.title : file.title();
		}

		String why() {
			return feature != null ? feature.why : file.why();
		}

		String without() {
			return feature != null ? feature.without : file.without();
		}
	}

	private static String category = OURS;

	/** Null if the pack's files are not used here, so that only our own features can be switched. */
	private final ModList mods;
	private String search = "";
	private double scroll;
	private Rows rows;
	private Button quit;

	SettingsScreen(Helper helper, Screen parent, ModList mods) {
		super(helper, parent, "Mod Settings");
		this.mods = mods;
		if (!categories().contains(category)) category = OURS;
	}

	private List<String> categories() {
		List<String> all = new ArrayList<>();
		all.add(OURS);
		if (mods != null) all.addAll(mods.groups());
		return all;
	}

	private List<Row> in(String category) {
		if (category.equals(OURS)) return List.of(Feature.values()).stream().map(feature -> new Row(feature, null)).toList();
		return mods.in(category).stream().map(file -> new Row(null, file)).toList();
	}

	private List<Row> shown() {
		if (search.isBlank()) return in(category);
		String wanted = search.strip().toLowerCase(Locale.ROOT);
		return categories().stream().flatMap(name -> in(name).stream())
			.filter(row -> (row.title() + " " + row.why()).toLowerCase(Locale.ROOT).contains(wanted)).toList();
	}

	@Override
	protected void init() {
		place(440, 268);
		int inner = boxWidth - 2 * PADDING;
		EditBox box = new EditBox(font, left + boxWidth - PADDING - 130, top + 6, 130, 16, Component.literal("Search"));
		box.setMaxLength(40);
		box.setValue(search);
		box.setHint(Component.literal("Search"));
		box.setResponder(text -> {
			search = text;
			show();
		});
		addRenderableWidget(box);
		int height = boxHeight - 26 - 34;
		addRenderableWidget(new Tabs(left + PADDING, top + 26, TABS, height));
		rows = addRenderableWidget(new Rows(left + PADDING + TABS + 6, top + 26, inner - TABS - 6, height));
		rows.list = shown();
		rows.setScrollAmount(scroll);
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
			.bounds(left + boxWidth - PADDING - 90, top + boxHeight - 28, 90, 20).build());
		quit = addRenderableWidget(Button.builder(Component.literal("Quit game now"), button -> {
			apply();
			minecraft.stop();
		}).bounds(left + boxWidth - PADDING - 184, top + boxHeight - 28, 90, 20).build());
		quit.setVisible(waiting() > 0);
	}

	/** Shows the list for the category or the search, from its start. */
	private void show() {
		rows.list = shown();
		rows.chosen = -1;
		rows.setScrollAmount(0);
	}

	@Override
	public void tick() {
		scroll = rows.scrollAmount();
	}

	private int waiting() {
		return mods == null ? 0 : mods.waiting();
	}

	private boolean isOn(Row row) {
		return row.feature != null ? row.feature.isOn() : mods.isOn(row.file);
	}

	private void set(Row row, boolean on) {
		if (row.feature != null) {
			row.feature.set(on);
			helper.saveFeatures();
		} else mods.set(row.file, on);
		quit.setVisible(waiting() > 0);
	}

	private void apply() {
		if (mods == null) return;
		Map<String, Boolean> packs = mods.apply();
		if (!packs.isEmpty()) ResourcePacks.change(helper.updater, packs);
	}

	@Override
	public void onClose() {
		apply();
		super.onClose();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		int waiting = waiting();
		String note = waiting > 0 ? waiting + (waiting == 1 ? " change comes" : " changes come") + " with the next start"
			: mods != null && mods.packsChanged() ? "Looks change when you close this"
			: helper.updater.updateComing() ? "An update comes with your next start" : "";
		graphics.text(font, note, left + PADDING, top + boxHeight - 22, waiting > 0 ? Card.KEY_SHARED : DIM);
	}

	private void restartMark(GuiGraphicsExtractor graphics, int x, int y) {
		graphics.blit(GuiPipeline.TEXTURED, RESTART, x, y, 0, 0, RESTART_SIZE, RESTART_SIZE, RESTART_SIZE, RESTART_SIZE);
	}

	private String shorten(String text, int width) {
		if (font.width(text) <= width) return text;
		return font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))).stripTrailing() + "...";
	}

	/** A switch, with its knob in the middle if only some of a category is on. */
	private static void drawSwitch(GuiGraphicsExtractor graphics, int x, int y, boolean all, boolean some) {
		graphics.fill(x, y, x + SWITCH, y + 11, all ? 0xFF1F7A80 : 0xFF26333B);
		graphics.outline(x, y, SWITCH, 11, some ? ACCENT : 0xFF5A6B75);
		int knob = x + (all ? SWITCH - 10 : some ? SWITCH / 2 - 4 : 2);
		graphics.fill(knob, y + 2, knob + 8, y + 9, some ? WHITE : DIM);
	}

	private final class Tabs extends ScrollList {
		Tabs(int x, int y, int width, int height) {
			super(x, y, width, height, "Categories", TAB);
		}

		@Override
		protected int contentHeight() {
			return categories().size() * TAB;
		}

		@Override
		void select(MouseButtonEvent event) {
			choose((int) (event.y() - getY() + scrollAmount()) / TAB);
		}

		private void choose(int index) {
			List<String> all = categories();
			if (index < 0 || index >= all.size()) return;
			category = all.get(index);
			if (!search.isEmpty()) {
				search = "";
				rebuildWidgets();
			}
			show();
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			int step = event.key() == InputConstants.KEY_DOWN ? 1 : event.key() == InputConstants.KEY_UP ? -1 : 0;
			if (step == 0) return super.keyPressed(event);
			choose(categories().indexOf(category) + step);
			return true;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			graphics.enableScissor(getX(), getY(), getX() + width, getY() + height);
			int y = getY() - (int) scrollAmount();
			for (String name : categories()) {
				boolean open = search.isBlank() && name.equals(category);
				if (open) {
					graphics.fill(getX(), y, getX() + width, y + TAB - 1, LIT);
					graphics.fill(getX(), y, getX() + 2, y + TAB - 1, ACCENT);
				}
				graphics.text(font, name, getX() + 7, y + 4, open ? WHITE : DIM);
				y += TAB;
			}
			graphics.disableScissor();
			extractScrollbar(graphics);
		}
	}

	private final class Rows extends ScrollList {
		private List<Row> list = List.of();
		/** The row that the arrow keys are at, or -1. */
		private int chosen = -1;

		Rows(int x, int y, int width, int height) {
			super(x, y, width, height, "Settings", ROW);
		}

		private int header() {
			return search.isBlank() ? HEADER : 0;
		}

		@Override
		protected int contentHeight() {
			return header() + list.size() * ROW;
		}

		private int rowAt(double x, double y) {
			double inside = y - getY() + scrollAmount() - header();
			int index = (int) (inside / ROW);
			return !isMouseOver(x, y) || inside < 0 || index >= list.size() || scrollable() && isOverScrollbar(x, y) ? -1 : index;
		}

		@Override
		void select(MouseButtonEvent event) {
			int index = rowAt(event.x(), event.y());
			if (index >= 0) set(list.get(index), !isOn(list.get(index)));
			else if (event.y() - getY() + scrollAmount() < header() && event.x() > right() - SWITCH - 6) {
				boolean on = list.stream().noneMatch(SettingsScreen.this::isOn);
				list.forEach(row -> set(row, on));
			}
		}

		@Override
		public boolean keyPressed(KeyEvent event) {
			int step = event.key() == InputConstants.KEY_DOWN ? 1 : event.key() == InputConstants.KEY_UP ? -1 : 0;
			if (step != 0 && !list.isEmpty()) {
				chosen = Math.clamp(chosen + step, 0, list.size() - 1);
				int y = header() + chosen * ROW;
				if (y < scrollAmount()) setScrollAmount(chosen == 0 ? 0 : y);
				else if (y + ROW > scrollAmount() + height) setScrollAmount(y + ROW - height);
				return true;
			}
			if (!event.isSelection() || chosen < 0 || chosen >= list.size()) return super.keyPressed(event);
			set(list.get(chosen), !isOn(list.get(chosen)));
			return true;
		}

		private int right() {
			return getX() + width - 9;
		}

		@Override
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
			int mouseX = (int) minecraft.mouseHandler.getScaledXPos(minecraft.getWindow());
			int mouseY = (int) minecraft.mouseHandler.getScaledYPos(minecraft.getWindow());
			int lit = rowAt(mouseX, mouseY);
			graphics.enableScissor(getX(), getY(), getX() + width, getY() + height);
			int y = getY() - (int) scrollAmount();
			if (header() > 0) {
				long on = list.stream().filter(SettingsScreen.this::isOn).count();
				graphics.text(font, category, getX() + 4, y + 3, ACCENT);
				List<FormattedCharSequence> about = font.split(Component.literal(ABOUT.getOrDefault(category, "")), right() - getX() - SWITCH - 12);
				for (int i = 0; i < Math.min(2, about.size()); i++) graphics.text(font, about.get(i), getX() + 4, y + 14 + i * 9, DIM, false);
				drawSwitch(graphics, right() - SWITCH, y + 3, on == list.size(), on > 0);
			}
			y += header();
			for (int i = 0; i < list.size(); i++, y += ROW) {
				if (y + ROW < getY() || y > getY() + height) continue;
				Row row = list.get(i);
				boolean on = isOn(row);
				if (i == lit || isFocused() && i == chosen) graphics.fill(getX(), y, right() + 2, y + ROW - 2, LIT);
				int end = right() - SWITCH - 6;
				if (row.file != null && mods.waits(row.file)) {
					restartMark(graphics, end - RESTART_SIZE, y + 8);
					end -= RESTART_SIZE + 5;
				}
				graphics.text(font, shorten(row.title(), end - getX() - 4), getX() + 4, y + 4, on ? WHITE : DIM);
				graphics.text(font, shorten(row.why(), end - getX() - 4), getX() + 4, y + 14, DIM, false);
				drawSwitch(graphics, right() - SWITCH, y + 7, on, on);
			}
			if (list.isEmpty()) graphics.text(font, "Nothing found", getX() + 4, getY() + 4, DIM);
			graphics.disableScissor();
			extractScrollbar(graphics);
			if (lit >= 0) graphics.setTooltipForNextFrame(font, tooltip(list.get(lit)), mouseX, mouseY);
		}

		/** What the row does, what happens without it, what goes with it, and when a change counts. */
		private List<FormattedCharSequence> tooltip(Row row) {
			List<FormattedCharSequence> lines = new ArrayList<>();
			line(lines, row.title(), ChatFormatting.AQUA);
			line(lines, row.why(), ChatFormatting.WHITE);
			if (row.without() != null) line(lines, "If you turn it off, " + row.without(), ChatFormatting.GRAY);
			if (row.file != null) {
				List<String> others = mods.alsoSwitched(row.file);
				if (!others.isEmpty()) line(lines, (isOn(row) ? "Also turns off: " : "Also turns on: ") + String.join(", ", others), ChatFormatting.GRAY);
			}
			line(lines, row.feature != null ? "Changes at once" : ModList.isMod(row.file) ? "Changes with the next start of the game" : "Changes when you close this screen",
				row.file != null && ModList.isMod(row.file) ? ChatFormatting.GOLD : ChatFormatting.GREEN);
			return lines;
		}

		private void line(List<FormattedCharSequence> lines, String text, ChatFormatting color) {
			lines.addAll(font.split(Component.literal(text).withStyle(color), TOOLTIP_WIDTH));
		}
	}
}