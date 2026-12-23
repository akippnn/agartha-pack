package xyz.agartha.helper;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.FittingMultiLineTextWidget;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * A server-defined panel: title, text and up to {@value #MAX_BUTTONS} buttons.
 * A button either reports its id to the server or opens an https link after the game's own confirmation.
 */
final class PanelScreen extends Screen {
	private static final int MAX_BUTTONS = 12;
	private static final int ACCENT = 0xFF55FFFF;

	private record Entry(String id, String label, URI link) {}

	private final String panel;
	private final String text;
	private final List<Entry> entries = new ArrayList<>();
	private int left;
	private int top;
	private int panelWidth;
	private int panelHeight;

	PanelScreen(JsonObject json) {
		super(Component.literal(json.get("title").getAsString()));
		panel = json.get("id").getAsString();
		text = json.get("text").getAsString();
		for (JsonElement element : json.getAsJsonArray("buttons")) {
			if (entries.size() == MAX_BUTTONS) break;
			JsonObject button = element.getAsJsonObject();
			URI link = button.has("link") ? URI.create(button.get("link").getAsString()) : null;
			if (link != null && !"https".equals(link.getScheme())) throw new IllegalArgumentException("Only https links are allowed");
			entries.add(new Entry(button.get("id").getAsString(), button.get("label").getAsString(), link));
		}
	}

	@Override
	protected void init() {
		panelWidth = Math.min(320, width - 20);
		int rows = (entries.size() + 1) / 2;
		int buttons = rows * 24 + 28;
		int textHeight = Math.max(20, Math.min(font.wordWrapHeight(Component.literal(text), panelWidth - 32) + 10, height - buttons - 60));
		panelHeight = 30 + textHeight + buttons;
		left = (width - panelWidth) / 2;
		top = Math.max(4, (height - panelHeight) / 2);

		addRenderableWidget(new FittingMultiLineTextWidget(left + 10, top + 24, panelWidth - 20, textHeight, Component.literal(text), font));
		int columnWidth = (panelWidth - 24) / 2;
		int y = top + 30 + textHeight;
		for (int i = 0; i < entries.size(); i++) {
			Entry entry = entries.get(i);
			boolean alone = i == entries.size() - 1 && i % 2 == 0;
			addRenderableWidget(Button.builder(Component.literal(entry.label), button -> press(entry))
				.bounds(left + 10 + (i % 2) * (columnWidth + 4), y + i / 2 * 24, alone ? panelWidth - 20 : columnWidth, 20).build());
		}
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
			.bounds(left + 10, y + rows * 24, panelWidth - 20, 20).build());
	}

	private void press(Entry entry) {
		if (entry.link != null) {
			ConfirmLinkScreen.confirmLinkNow(this, entry.link);
			return;
		}
		JsonObject click = new JsonObject();
		click.addProperty("panel", panel);
		click.addProperty("button", entry.id);
		ClientPlayNetworking.send(new Wire(Wire.CLICK, click.toString()));
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xD0101820);
		graphics.outline(left, top, panelWidth, panelHeight, ACCENT);
		graphics.centeredText(font, title, width / 2, top + 9, ACCENT);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
