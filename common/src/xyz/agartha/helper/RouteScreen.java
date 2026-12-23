package xyz.agartha.helper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.resolver.ResolvedServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Tests every route at the same time, then joins over the fastest. The player can also pick one, or cancel. */
final class RouteScreen extends BoxScreen {
	private static final int ROW = 24;
	/** A later route has to be faster by this much, so that small differences don't switch routes on every join. */
	private static final int MARGIN_MS = 10;
	private static final int TESTING = -1;
	private static final int FAILED = -2;

	private static final class Test {
		final Route route;
		volatile int result = TESTING;
		Thread thread;

		Test(Route route) {
			this.route = route;
		}
	}

	private final List<Test> tests = new ArrayList<>();
	private boolean joined;

	RouteScreen(Helper helper, Screen parent, List<Route> routes) {
		super(helper, parent, "Finding the fastest connection");
		for (Route route : routes) {
			Test test = new Test(route);
			test.thread = Thread.ofVirtual().name("agartha-route-test").start(() -> run(test));
			tests.add(test);
		}
	}

	private static void run(Test test) {
		try {
			ServerAddress address = ServerAddress.parseString(test.route.address());
			InetSocketAddress target = ServerNameResolver.DEFAULT.resolveAddress(address)
				.map(ResolvedServerAddress::asInetSocketAddress).orElseThrow(() -> new IOException("unknown host"));
			test.result = RouteTest.measure(target, address.getHost(), address.getPort(), SharedConstants.getProtocolVersion());
		} catch (IOException | RuntimeException e) {
			test.result = FAILED;
		}
	}

	@Override
	protected void init() {
		place(260, 72 + tests.size() * ROW);
		int y = top + 28;
		for (Test test : tests) {
			addRenderableWidget(Button.builder(Component.literal("Use"), button -> join(test.route))
				.bounds(left + boxWidth - PADDING - 40, y, 40, 18).build());
			y += ROW;
		}
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
			.bounds(left + PADDING, top + boxHeight - 28, boxWidth - 2 * PADDING, 20).build());
	}

	@Override
	public void tick() {
		if (joined) return;
		Test best = null;
		for (Test test : tests) {
			if (test.result == TESTING) return;
			if (test.result != FAILED && (best == null || test.result < best.result - MARGIN_MS)) best = test;
		}
		if (best != null) join(best.route);
	}

	private void join(Route route) {
		joined = true;
		helper.connect(parent, route.address());
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		int y = top + 33;
		boolean failed = true;
		for (Test test : tests) {
			int result = test.result;
			failed &= result == FAILED;
			String text = result == TESTING ? "testing" : result == FAILED ? "no answer" : result + " ms";
			graphics.text(font, test.route.name(), left + PADDING, y, 0xFFFFFFFF);
			graphics.text(font, text, left + boxWidth - PADDING - 48 - font.width(text), y,
				result == TESTING ? 0xFFA8B8C0 : result == FAILED ? Card.KEY_MISSING : PlayersScreen.pingColor(result));
			y += ROW;
		}
		if (failed) graphics.text(font, "Nothing answered. Is Tailscale on?", left + PADDING, y - 2, Card.KEY_MISSING);
	}

	@Override
	public void removed() {
		for (Test test : tests) test.thread.interrupt();
		super.removed();
	}
}
