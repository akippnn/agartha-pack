package xyz.agartha.helper;

import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.level.GameType;

/**
 * The list shown while the player list key is held: a card with a turning 3D skin for each player, or rows with only
 * faces when the cards would not fit. The game itself hides faces here on servers without Mojang login.
 */
final class PlayerList {
	private static final int HEADER = 20;
	private static final int PAD = 6;
	private static final int GAP = 4;
	private static final int MODEL_HEIGHT = 58;
	private static final int CARD_HEIGHT = MODEL_HEIGHT + 28;
	private static final int ROW_HEIGHT = 14;
	/** Height of the player model in its own units, and the middle it turns around. Same values as the skin screen. */
	private static final float MODEL_UNITS = 2.125F;
	private static final Comparator<PlayerInfo> ORDER = Comparator
		.comparing((PlayerInfo player) -> player.getGameMode() == GameType.SPECTATOR)
		.thenComparing(player -> player.getProfile().name(), String.CASE_INSENSITIVE_ORDER);

	private Model.Simple wide;
	private Model.Simple slim;

	void extract(GuiGraphicsExtractor graphics) {
		Minecraft client = Minecraft.getInstance();
		Font font = client.font;
		List<PlayerInfo> players = client.getConnection().getListedOnlinePlayers().stream().sorted(ORDER).toList();
		if (players.isEmpty()) return;

		int longest = players.stream().mapToInt(player -> font.width(player.getProfile().name())).max().orElse(0);
		int availableWidth = graphics.guiWidth() - 20 - 2 * PAD;
		int availableHeight = graphics.guiHeight() * 4 / 5 - HEADER - PAD;
		int cellWidth = Math.max(64, longest + 22);
		int columns = columns(players.size(), availableWidth, cellWidth);
		boolean cards = rows(players.size(), columns) * (CARD_HEIGHT + GAP) - GAP <= availableHeight;
		int cellHeight = cards ? CARD_HEIGHT : ROW_HEIGHT;
		if (!cards) {
			cellWidth = longest + 60;
			int perColumn = Math.max(1, (availableHeight + GAP) / (ROW_HEIGHT + GAP));
			columns = Math.min(rows(players.size(), perColumn), Math.max(1, (availableWidth + GAP) / (cellWidth + GAP)));
		}
		int rows = rows(players.size(), columns);

		int width = Math.max(columns * (cellWidth + GAP) - GAP, 110) + 2 * PAD;
		int height = HEADER + rows * (cellHeight + GAP) - GAP + PAD;
		int left = (graphics.guiWidth() - width) / 2;
		int top = 10;
		graphics.fill(left, top, left + width, top + height, 0xC0101820);
		graphics.outline(left, top, width, height, BoxScreen.ACCENT);
		graphics.text(font, "Agartha", left + PAD, top + PAD, BoxScreen.ACCENT);
		String count = players.size() + " online";
		graphics.text(font, count, left + width - PAD - font.width(count), top + PAD, 0xFFA8B8C0);

		for (int i = 0; i < players.size(); i++) {
			int row = i / columns;
			int inRow = Math.min(columns, players.size() - row * columns);
			int x = left + (width - inRow * (cellWidth + GAP) + GAP) / 2 + i % columns * (cellWidth + GAP);
			int y = top + HEADER + row * (cellHeight + GAP);
			graphics.fill(x, y, x + cellWidth, y + cellHeight, 0x80283C48);
			if (cards) card(graphics, font, players.get(i), x, y, cellWidth);
			else row(graphics, font, players.get(i), x, y, cellWidth);
		}
	}

	private static int columns(int count, int available, int cell) {
		return Math.clamp((available + GAP) / (cell + GAP), 1, count);
	}

	private static int rows(int count, int columns) {
		return (count + columns - 1) / columns;
	}

	private void card(GuiGraphicsExtractor graphics, Font font, PlayerInfo player, int x, int y, int width) {
		model(graphics, player.getSkin(), x, y + 2, width);
		String name = player.getProfile().name();
		int nameX = x + (width - font.width(name) - 12) / 2;
		int nameY = y + MODEL_HEIGHT + 6;
		PlayerFaceExtractor.extractRenderState(graphics, player.getSkin(), nameX, nameY, 8);
		graphics.text(font, name, nameX + 12, nameY, nameColor(player));
		String ping = player.getLatency() + " ms";
		graphics.text(font, ping, x + (width - font.width(ping)) / 2, nameY + 11, PlayersScreen.pingColor(player.getLatency()));
	}

	private static void row(GuiGraphicsExtractor graphics, Font font, PlayerInfo player, int x, int y, int width) {
		PlayerFaceExtractor.extractRenderState(graphics, player.getSkin(), x + 3, y + 3, 8);
		graphics.text(font, player.getProfile().name(), x + 15, y + 3, nameColor(player));
		String ping = player.getLatency() + " ms";
		graphics.text(font, ping, x + width - 3 - font.width(ping), y + 3, PlayersScreen.pingColor(player.getLatency()));
	}

	private void model(GuiGraphicsExtractor graphics, PlayerSkin skin, int x, int y, int width) {
		if (wide == null) {
			var models = Minecraft.getInstance().getEntityModels();
			wide = new Model.Simple(models.bakeLayer(ModelLayers.PLAYER), RenderTypes::entityTranslucent);
			slim = new Model.Simple(models.bakeLayer(ModelLayers.PLAYER_SLIM), RenderTypes::entityTranslucent);
		}
		float turn = 30 * (float) Math.sin(System.nanoTime() / 1.2e9);
		graphics.skin(skin.model() == PlayerModelType.SLIM ? slim : wide, skin.body().texturePath(),
			0.97F * MODEL_HEIGHT / MODEL_UNITS, -5, turn, -MODEL_UNITS / 2, x, y, x + width, y + MODEL_HEIGHT);
	}

	private static int nameColor(PlayerInfo player) {
		return player.getGameMode() == GameType.SPECTATOR ? 0xFF8A9AA2 : 0xFFFFFFFF;
	}
}
