package xyz.agartha.helper;

import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.CommonComponents;

/** Who is online and how good their connection is. */
final class PlayersScreen extends BoxScreen {
	private static final int ROW = 16;

	PlayersScreen(Helper helper, Screen parent) {
		super(helper, parent, "Players");
	}

	private List<PlayerInfo> players() {
		return minecraft.getConnection().getListedOnlinePlayers().stream()
			.sorted(Comparator.comparing(player -> player.getProfile().name(), String.CASE_INSENSITIVE_ORDER)).toList();
	}

	static int pingColor(int ping) {
		return ping < 100 ? 0xFF7CE38B : ping < 200 ? 0xFFFFC04D : 0xFFFF6B6B;
	}

	@Override
	protected void init() {
		place(240, 60 + Math.max(1, players().size()) * ROW);
		addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose())
			.bounds(left + PADDING, top + boxHeight - 26, boxWidth - 2 * PADDING, 20).build());
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		int y = top + 28;
		for (PlayerInfo player : players()) {
			if (y + ROW > top + boxHeight - 28) break;
			PlayerFaceExtractor.extractRenderState(graphics, player.getSkin(), left + PADDING, y, 12);
			graphics.text(font, player.getProfile().name(), left + PADDING + 18, y + 2, 0xFFFFFFFF);
			int ping = player.getLatency();
			String text = ping + " ms";
			graphics.text(font, text, left + boxWidth - PADDING - font.width(text), y + 2, pingColor(ping));
			y += ROW;
		}
	}
}
