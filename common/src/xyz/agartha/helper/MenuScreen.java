package xyz.agartha.helper;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** The Agartha menu: one card for each thing the pack adds. Cards open the feature itself or a form for its command. */
final class MenuScreen extends BoxScreen {
	private static final int HEADER = 28;
	private static final int FOOTER = 28;
	private static final int GAP = 4;
	private static final int ROWS = 4;

	private int cards;

	MenuScreen(Helper helper) {
		super(helper, null, "Agartha");
	}

	@Override
	protected void init() {
		cards = 0;
		place(400, HEADER + ROWS * (36 + GAP) + FOOTER);
		card(Items.ARMOR_STAND, "Dances", "The dance wheel and all dances", helper.wheelKey, () -> helper.openDances(false));
		keyCard(Items.GOAT_HORN, "Voice chat", "Microphone, volume and range", Keys.VOICE);
		card(Items.LEATHER_CHESTPLATE, "Skins", "Pick, copy or reset your skin", null, () -> open(skins()));
		card(Items.MUSIC_DISC_CAT, "Music", "Put a song on a disc", null, () -> open(music()));
		card(Items.PAINTING, "Pictures", "Turn an image into maps", null, () -> open(pictures()));
		card(Items.PLAYER_HEAD, "Players", minecraft.getConnection().getListedOnlinePlayers().size() + " online", null,
			() -> open(new PlayersScreen(helper, this)));
		keyCard(Items.ENDER_EYE, "First-person body", "Show or hide your own body", Keys.FIRST_PERSON);
		keyCard(Items.NAME_TAG, "Player model", "Gestures and model editor", Keys.MODEL);

		int quarter = (boxWidth - 2 * PADDING - 3 * GAP) / 4;
		int y = top + boxHeight - 24;
		addRenderableWidget(Button.builder(Component.literal("Keys and tips"), button -> open(new GuideScreen(helper, this)))
			.bounds(left + PADDING, y, quarter, 18).build());
		addRenderableWidget(Button.builder(Component.literal("Change keys"), button -> changeKeys())
			.bounds(left + PADDING + quarter + GAP, y, quarter, 18).build());
		addRenderableWidget(Button.builder(Component.literal("Mods"), button -> helper.openMods(this))
			.bounds(left + PADDING + 2 * (quarter + GAP), y, quarter, 18).build()).active = helper.mods() != null;
		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
			.bounds(left + PADDING + 3 * (quarter + GAP), y, quarter, 18).build());
	}

	private void keyCard(Item icon, String title, String description, String keyName) {
		KeyMapping key = Keys.find(keyName);
		if (key == null) {
			card(icon, title, "Not installed", null, () -> {}).active = false;
		} else {
			card(icon, title, description, key, () -> {
				if (key.isUnbound()) changeKeys();
				else helper.pressAfterClosing(key);
			});
		}
	}

	private Card card(Item icon, String title, String description, KeyMapping key, Runnable action) {
		int cardWidth = (boxWidth - 2 * PADDING - GAP) / 2;
		int cardHeight = (boxHeight - HEADER - FOOTER) / ROWS - GAP;
		Card card = new Card(left + PADDING + cards % 2 * (cardWidth + GAP), top + HEADER + cards / 2 * (cardHeight + GAP),
			cardWidth, cardHeight, new ItemStack(icon), title, description, key, action);
		cards++;
		return addRenderableWidget(card);
	}

	private void open(BoxScreen screen) {
		minecraft.gui.setScreen(screen);
	}

	private void changeKeys() {
		minecraft.gui.setScreen(new KeyBindsScreen(this, minecraft.options));
	}

	private FormScreen skins() {
		return new FormScreen(helper, this, "Skins", "Everyone sees the skin you choose. You can change it every 30 seconds.")
			.field("Player name or link to a skin image", 256)
			.button("Use this skin", form -> {
				String skin = form.word(0);
				form.run(skin.startsWith("https://") ? "skin url " + skin : "skin set " + skin);
			}, 0)
			.button("Browse skins", form -> form.run("skins"))
			.button(helper.paidAccount() ? "Use my original skin" : "Reset my skin", form -> form.run("skin clear"));
	}

	private FormScreen music() {
		boolean disc = minecraft.player.getMainHandItem().has(DataComponents.JUKEBOX_PLAYABLE);
		return new FormScreen(helper, this, "Music", disc ? "Paste a link, or type a song to search for it. The results appear in chat."
			: "Hold a music disc in your main hand to put a song on it. You can already search.")
			.field("Link or song name", 256)
			.field("Name for the disc (optional)", 60)
			.button("Search", form -> form.run("disc search " + form.text(0)), 0)
			.button("Put on disc", form -> form.run(("disc burn " + form.word(0) + " " + form.text(1)).trim()), 0)
			.enabled(disc)
			.button("Make it a normal disc again", form -> form.run("disc erase"))
			.enabled(disc);
	}

	private FormScreen pictures() {
		return new FormScreen(helper, this, "Pictures", "You need one empty map for each tile, so 2 by 2 takes 4 maps.")
			.field("Name", 32)
			.field("Link to an image", 256)
			.field("Width in maps", 2, "1")
			.field("Height in maps", 2, "1")
			.button("Create picture", form -> form.run("imageframe create " + form.word(0) + " " + form.word(1) + " " + form.word(2) + " " + form.word(3)), 0, 1, 2, 3);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		PlayerInfo me = minecraft.getConnection().getPlayerInfo(minecraft.player.getUUID());
		if (me == null) return;
		String status = me.getProfile().name() + "  " + me.getLatency() + " ms";
		int right = left + boxWidth - PADDING;
		graphics.text(font, status, right - font.width(status), top + PADDING, 0xFFFFFFFF);
		PlayerFaceExtractor.extractRenderState(graphics, me.getSkin(), right - font.width(status) - 16, top + PADDING - 2, 12);
	}
}
