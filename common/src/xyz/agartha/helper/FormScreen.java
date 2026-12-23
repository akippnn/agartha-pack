package xyz.agartha.helper;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Text fields and buttons that fill in a server command, so players don't have to type it. */
final class FormScreen extends BoxScreen {
	private static final int ROW = 34;

	private record Field(String label, int maxLength) {}

	private static final class Action {
		final String label;
		final Consumer<FormScreen> run;
		final int[] required;
		boolean enabled = true;
		Button button;

		Action(String label, Consumer<FormScreen> run, int[] required) {
			this.label = label;
			this.run = run;
			this.required = required;
		}
	}

	private final String help;
	private final List<Field> fields = new ArrayList<>();
	private final List<String> values = new ArrayList<>();
	private final List<Action> actions = new ArrayList<>();
	private int helpHeight;

	FormScreen(Helper helper, Screen parent, String title, String help) {
		super(helper, parent, title);
		this.help = help;
	}

	FormScreen field(String label, int maxLength) {
		return field(label, maxLength, "");
	}

	FormScreen field(String label, int maxLength, String value) {
		fields.add(new Field(label, maxLength));
		values.add(value);
		return this;
	}

	/** Adds a button that stays disabled until the fields with these numbers are filled in. */
	FormScreen button(String label, Consumer<FormScreen> run, int... required) {
		actions.add(new Action(label, run, required));
		return this;
	}

	/** Enables or disables the button added last. */
	FormScreen enabled(boolean enabled) {
		actions.getLast().enabled = enabled;
		return this;
	}

	String text(int field) {
		return values.get(field).strip();
	}

	/** The field as a single command argument. */
	String word(int field) {
		return text(field).replaceAll("\\s+", "_");
	}

	void run(String command) {
		minecraft.gui.setScreen(null);
		command(command);
	}

	@Override
	protected void init() {
		int boxWide = Math.min(320, width - 12);
		helpHeight = font.wordWrapHeight(Component.literal(help), boxWide - 2 * PADDING);
		int buttonRows = (actions.size() + 2) / 2;
		place(320, 30 + helpHeight + fields.size() * ROW + buttonRows * 24 + PADDING);
		int inner = boxWidth - 2 * PADDING;
		int y = top + 30 + helpHeight;
		for (int i = 0; i < fields.size(); i++) {
			int index = i;
			EditBox box = new EditBox(font, left + PADDING, y + i * ROW + 10, inner, 18, Component.literal(fields.get(i).label));
			box.setMaxLength(fields.get(i).maxLength);
			box.setValue(values.get(i));
			box.setResponder(value -> {
				values.set(index, value);
				refresh();
			});
			addRenderableWidget(box);
			if (i == 0) setInitialFocus(box);
		}
		y += fields.size() * ROW + 4;
		int half = (inner - 4) / 2;
		for (int i = 0; i <= actions.size(); i++) {
			int x = left + PADDING + i % 2 * (half + 4);
			int buttonWidth = i == actions.size() && i % 2 == 0 ? inner : half;
			if (i == actions.size()) {
				addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose()).bounds(x, y + i / 2 * 24, buttonWidth, 20).build());
			} else {
				Action action = actions.get(i);
				action.button = addRenderableWidget(Button.builder(Component.literal(action.label), button -> action.run.accept(this))
					.bounds(x, y + i / 2 * 24, buttonWidth, 20).build());
			}
		}
		refresh();
	}

	private void refresh() {
		for (Action action : actions) {
			boolean ready = action.enabled;
			for (int field : action.required) ready &= !text(field).isEmpty();
			if (action.button != null) action.button.active = ready;
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		graphics.textWithWordWrap(font, Component.literal(help), left + PADDING, top + 24, boxWidth - 2 * PADDING, 0xFFC8D4DA);
		for (int i = 0; i < fields.size(); i++) {
			graphics.text(font, fields.get(i).label, left + PADDING, top + 30 + helpHeight + i * ROW, 0xFFA8B8C0, false);
		}
	}
}
