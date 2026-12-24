package xyz.agartha.helper;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import org.slf4j.Logger;

/**
 * The dance wheel. The mouse points at a dance from the middle, and letting go of the key starts it. After only a tap on
 * the key the wheel stays open for a click. Scrolling, Q and E, or the arrows turn to another wheel, and a right click
 * changes a slot. The player's own figure in the middle shows the dance that was pointed at last.
 */
final class DanceWheel extends Screen {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final int TEXTURE = 256;
	/** Side of the square for the figure in the texture. A dancer may reach over the ring, whose hole is 96 wide. */
	private static final int FIGURE = 150;
	/** Radius in the texture where the names are. */
	private static final double NAMES = 87;
	private static final double DEAD = 12;
	private static final long TAP_MS = 220;
	/** A pause this long between two scroll events starts a new turn of the mouse wheel or swipe. */
	private static final long PAUSE_MS = 120;
	/** While scrolling goes on without a pause, the next page comes after this time. */
	private static final long REPEAT_MS = 400;
	private static final int DIM = 0xFFA8B8C0;
	private static final int GOLD = 0xFFFFD65C;
	private static final int ARROW = 20;
	private static final int CAP = 13;
	private static final Identifier RING = texture("wheel");
	private static final Identifier[] LIT = new Identifier[Dances.SLOTS];

	static {
		for (int i = 0; i < LIT.length; i++) LIT[i] = texture("wheel_" + i);
	}

	private static int page;

	private final Helper helper;
	private final long opened = System.currentTimeMillis();
	private boolean held;
	private int size;
	/** Scrolling that has not turned a page yet. Trackpads send many events with a small part of a step each. */
	private double scrolled;
	private long scrolledAt;
	private long turnedAt;
	/** Null if Emotecraft is missing or does not work with this version. */
	private DanceModel model;
	/** The dance that was pointed at last, and the one the figure does. */
	private String shown = "";
	private String danced = "";

	/** @param held whether the key is down, so that letting go of it chooses */
	DanceWheel(Helper helper, boolean held) {
		super(Component.literal("Dances"));
		this.helper = helper;
		this.held = held;
		try {
			model = new DanceModel(Minecraft.getInstance());
		} catch (LinkageError | RuntimeException e) {
			LOGGER.warn("The dance wheel shows only names", e);
		}
	}

	@Override
	public void tick() {
		if (model == null) return;
		int slot = pointed();
		String name = slot < 0 ? "" : helper.dances.at(page * Dances.SLOTS + slot);
		if (!name.isEmpty()) shown = name;
		try {
			List<String> wanted = new ArrayList<>();
			wanted.add(shown);
			for (int i = 0; i < Dances.SLOTS; i++) wanted.add(helper.dances.at(page * Dances.SLOTS + i));
			helper.previews.want(wanted, DanceModel.format());
			byte[] data = helper.previews.of(shown);
			if (data != null && !shown.equals(danced)) {
				model.dance(data);
				danced = shown;
			}
			model.tick();
		} catch (LinkageError | RuntimeException e) {
			LOGGER.warn("Cannot show the dance {}", shown, e);
			model = null;
		}
	}

	/** Whether the figure does the dance that was pointed at last. */
	private boolean isDancing() {
		return model != null && !danced.isEmpty() && danced.equals(shown);
	}

	private static Identifier texture(String name) {
		return Identifier.fromNamespaceAndPath("agartha", "textures/gui/" + name + ".png");
	}

	@Override
	protected void init() {
		size = Math.min(TEXTURE, Math.min(width - 2 * ARROW - 16, height - 52));
		addRenderableWidget(arrow("<", -1));
		addRenderableWidget(arrow(">", 1));
		int y = height - 22;
		KeyMapping others = Keys.find(Keys.EMOTES);
		addRenderableWidget(Button.builder(Component.literal("All dances"), button -> minecraft.gui.setScreen(new DanceStore(helper, this, -1)))
			.bounds(width / 2 - 102, y, 100, 18).build());
		addRenderableWidget(Button.builder(Component.literal("Other emotes"), button -> helper.pressAfterClosing(others))
			.bounds(width / 2 + 2, y, 100, 18).build()).active = others != null && !others.isUnbound();
	}

	/** @param side -1 for the button on the left of the wheel, 1 for the one on the right */
	private Button arrow(String sign, int side) {
		return Button.builder(Component.literal(sign), button -> {
			// The hand is on the mouse now, so letting go of the key must not start or close anything.
			held = false;
			turn(side);
		}).bounds(arrowX(side), (int) centerY() - ARROW / 2, ARROW, ARROW).build();
	}

	private int arrowX(int side) {
		return width / 2 + side * (size / 2 + 4 + ARROW / 2) - ARROW / 2;
	}

	private void turn(int pages) {
		page = Math.floorMod(page + pages, Dances.WHEELS);
	}

	/** Draws a small key with a letter on it. */
	private void cap(GuiGraphicsExtractor graphics, String letter, int centerX, int top) {
		int left = centerX - CAP / 2;
		graphics.fill(left, top, left + CAP, top + CAP + 2, 0xFF5B6B73);
		graphics.fill(left + 1, top + 1, left + CAP - 1, top + CAP - 1, 0xFFE4EEF0);
		graphics.text(font, letter, centerX - font.width(letter) / 2 + 1, top + 3, 0xFF20292E, false);
	}

	/** The slot the mouse points at on this wheel, or -1 in the middle and on a button. */
	private int pointed() {
		if (children().stream().anyMatch(child -> child instanceof Button button && button.isHovered())) return -1;
		double x = minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()) - width / 2.0;
		double y = minecraft.mouseHandler.getScaledYPos(minecraft.getWindow()) - centerY();
		if (Math.hypot(x, y) < DEAD || y > size / 2.0 + 4) return -1;
		return (int) Math.floorMod(Math.round(Math.toDegrees(Math.atan2(x, -y)) / 45), (long) Dances.SLOTS);
	}

	private double centerY() {
		return (height - 24) / 2.0;
	}

	private void choose(int slot) {
		if (slot < 0) return;
		String name = helper.dances.at(page * Dances.SLOTS + slot);
		if (name.isEmpty()) {
			change(slot);
			return;
		}
		minecraft.gui.setScreen(null);
		helper.dances.start(name);
	}

	private void change(int slot) {
		minecraft.gui.setScreen(new DanceStore(helper, this, page * Dances.SLOTS + slot));
	}

	/** Called again when the player comes back from the store, with the key long released. */
	void stay() {
		held = false;
	}

	@Override
	public boolean keyReleased(KeyEvent event) {
		if (!held || !helper.wheelKey.matches(event)) return super.keyReleased(event);
		held = false;
		int slot = pointed();
		if (slot >= 0) choose(slot);
		else if (System.currentTimeMillis() - opened > TAP_MS) onClose();
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (helper.wheelKey.matches(event)) {
			if (!held) onClose();
			return true;
		}
		if (event.key() == InputConstants.KEY_Q || event.key() == InputConstants.KEY_E) {
			turn(event.key() == InputConstants.KEY_Q ? -1 : 1);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) return true;
		int slot = pointed();
		if (slot < 0) return false;
		if (event.isRightMouse()) change(slot);
		else choose(slot);
		return true;
	}

	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		if (scrollY == 0) return true;
		long now = System.currentTimeMillis();
		boolean paused = now - scrolledAt > PAUSE_MS;
		scrolledAt = now;
		if (paused || scrolled * scrollY < 0) scrolled = 0;
		if (paused) turnedAt = 0;
		scrolled += scrollY;
		if (Math.abs(scrolled) < 1 || now - turnedAt < REPEAT_MS) return true;
		turn(scrolled < 0 ? 1 : -1);
		scrolled = 0;
		turnedAt = now;
		return true;
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		graphics.fill(0, 0, width, height, 0x60000000);
		int left = (width - size) / 2;
		int top = (int) (centerY() - size / 2.0);
		int lit = pointed();
		draw(graphics, RING, left, top);
		if (lit >= 0) draw(graphics, LIT[lit], left, top);
		int middle = (int) centerY();
		boolean dancing = isDancing();
		if (dancing) {
			model.place(width / 2, middle, FIGURE * size / TEXTURE);
			model.extractRenderState(graphics);
		}
		double radius = NAMES * size / TEXTURE;
		int wide = Math.max(40, (int) (radius * 0.72));
		for (int slot = 0; slot < Dances.SLOTS; slot++) {
			String name = helper.dances.at(page * Dances.SLOTS + slot);
			double angle = Math.toRadians(slot * 45);
			int x = (int) (width / 2.0 + Math.sin(angle) * radius);
			int y = (int) (centerY() - Math.cos(angle) * radius);
			List<FormattedCharSequence> lines = font.split(Component.literal(name.isEmpty() ? "+" : name), wide);
			int rows = Math.min(3, lines.size());
			if (helper.dances.isGroup(name)) Dances.mark(graphics, x - Dances.MARK_WIDTH / 2, y - rows * 5 - Dances.MARK_HEIGHT - 1);
			for (int i = 0; i < rows; i++)
				graphics.centeredText(font, lines.get(i), x, y - rows * 5 + i * 10 + 1, slot == lit ? 0xFFFFFFFF : name.isEmpty() ? DIM : 0xFFE4EEF0);
		}
		cap(graphics, "Q", arrowX(-1) + ARROW / 2, middle + ARROW / 2 + 4);
		cap(graphics, "E", arrowX(1) + ARROW / 2, middle + ARROW / 2 + 4);
		if (!dancing) {
			graphics.centeredText(font, page + 1 + " / " + Dances.WHEELS, width / 2, middle - 9, GOLD);
			graphics.centeredText(font, "Point at one", width / 2, middle + 2, DIM);
		}
		String hint = !helper.dances.isKnown() ? "Waiting for the server's dances..."
			: (dancing ? "Wheel " + (page + 1) + " of " + Dances.WHEELS + ". " : "") + "Right-click a slot to change it";
		graphics.centeredText(font, hint, width / 2, height - 34, DIM);
	}

	private void draw(GuiGraphicsExtractor graphics, Identifier texture, int x, int y) {
		graphics.blit(GuiPipeline.TEXTURED, texture, x, y, 0, 0, size, size, TEXTURE, TEXTURE, TEXTURE, TEXTURE);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
