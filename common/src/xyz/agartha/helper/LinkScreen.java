package xyz.agartha.helper;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;

/**
 * Opens a {@link Path} over every route and joins over the most preferred one that works well. The others stay open, so
 * that the {@link Link} can move to them during the game. If no path opens, it goes on with the plain addresses.
 */
final class LinkScreen extends BoxScreen {
	private static final int ROW = 16;
	private static final int OPEN_TIMEOUT_MS = 4_000;
	/** How long a preferred route may keep a working one waiting. */
	private static final int PATIENCE_MS = 2_500;
	/** A route this much slower than the fastest one is not worth preferring. */
	private static final int MUCH_SLOWER_MS = 100;
	private static final int SETTLE_MS = 30_000;

	private final List<Route> routes;
	private final Map<Route, Path> opened = new ConcurrentHashMap<>();
	private final Map<Route, String> failed = new ConcurrentHashMap<>();
	private long firstWorked;
	private boolean done;

	LinkScreen(Helper helper, Screen parent, List<Route> routes) {
		super(helper, parent, "Connecting to Agartha");
		this.routes = routes;
		for (Route route : routes) Thread.ofVirtual().name("agartha-path-open").start(() -> open(route));
	}

	private void open(Route route) {
		try {
			Path path = Path.open(route, OPEN_TIMEOUT_MS);
			synchronized (opened) {
				if (!done) {
					opened.put(route, path);
					return;
				}
			}
			path.close();
		} catch (Path.RefusedException e) {
			failed.put(route, "Tailscale is off");
		} catch (IOException | RuntimeException e) {
			failed.put(route, "no answer");
		}
	}

	@Override
	protected void init() {
		place(240, 66 + routes.size() * ROW);
		addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
			.bounds(left + PADDING, top + boxHeight - 28, boxWidth - 2 * PADDING, 20).build());
	}

	@Override
	public void tick() {
		if (done) return;
		int fastest = Integer.MAX_VALUE;
		for (Path path : opened.values()) if (Link.works(path)) fastest = Math.min(fastest, path.rtt());
		if (fastest == Integer.MAX_VALUE) {
			if (routes.stream().allMatch(this::isOver)) {
				finish().values().forEach(Path::close);
				helper.toast("Trying without route switching", routes.stream()
					.map(route -> route.name() + ": " + failed.getOrDefault(route, "no answer")).collect(Collectors.joining(", ")));
				helper.joinPlainly(parent);
			}
			return;
		}
		long now = System.nanoTime();
		if (firstWorked == 0) firstWorked = now;
		boolean patient = now - firstWorked < PATIENCE_MS * 1_000_000L;
		for (Route route : routes) {
			Path path = opened.get(route);
			if (Link.works(path)) {
				if (path.rtt() > fastest + MUCH_SLOWER_MS) continue;
				join(route);
				return;
			}
			if (patient && !isOver(route)) return;
		}
	}

	private boolean isOver(Route route) {
		Path path = opened.get(route);
		return failed.containsKey(route) || path != null && (!path.isOpen() || path.rtt() < 0 && path.age() > OPEN_TIMEOUT_MS);
	}

	private void join(Route first) {
		Map<Route, Path> paths = finish();
		try {
			helper.connect(parent, new Link(routes, paths, first, SETTLE_MS));
		} catch (IOException e) {
			paths.values().forEach(Path::close);
			helper.joinPlainly(parent);
		}
	}

	/** Stops waiting for more paths and hands over the open ones. */
	private Map<Route, Path> finish() {
		synchronized (opened) {
			done = true;
			Map<Route, Path> paths = new HashMap<>(opened);
			opened.clear();
			return paths;
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		int y = top + 30;
		for (Route route : routes) {
			Path path = opened.get(route);
			String problem = failed.get(route);
			String text = problem != null ? problem : Link.works(path) ? path.rtt() + " ms" : "trying";
			graphics.text(font, route.name(), left + PADDING, y, 0xFFFFFFFF);
			graphics.text(font, text, left + boxWidth - PADDING - font.width(text), y,
				problem != null ? Card.KEY_MISSING : Link.works(path) ? PlayersScreen.pingColor(path.rtt()) : 0xFFA8B8C0);
			y += ROW;
		}
	}

	@Override
	public void removed() {
		if (!done) finish().values().forEach(Path::close);
		super.removed();
	}
}
