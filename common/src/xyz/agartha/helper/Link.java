package xyz.agartha.helper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Carries one game connection to the Agartha gate and can move it to another route while the game runs.
 *
 * <p>The game connects to a port on this computer. Both ends count the bytes they got and keep what the other one has
 * not confirmed, so a new path goes on at the exact byte where the old one stopped. The other routes stay open and
 * measured in the meantime, which makes a move take one round trip.
 *
 * <p>Routes are given in the order they are preferred. The link leaves a route that stops answering or gets very slow,
 * and goes back to a better one after that has been fine for a while.
 */
final class Link {
	/** A route that does not answer for this long is left at once. */
	static final int DEAD_MS = 2_000;
	/** A route slower than this is left if another one is much faster. */
	static final int SLOW_MS = 300;
	private static final int GAIN_MS = 100;
	private static final int SLOW_FOR_MS = 3_000;
	private static final int GIVE_UP_MS = 20_000;
	private static final int OPEN_TIMEOUT_MS = 4_000;
	private static final int WINDOW = 1 << 22;
	private static final int BYE_MS = 1_000;
	private static final Logger LOGGER = LoggerFactory.getLogger("agartha");

	private final List<Route> routes;
	private final int settleMs;
	private final ServerSocket door;
	private final long high, low;
	private final Map<Route, Path> paths = new HashMap<>();
	private final Map<Route, Long> notBefore = new HashMap<>();
	/** Routes over which the gate would not carry this connection. */
	private final Set<Route> refused = new HashSet<>();
	private volatile String failure;
	private Socket game;

	/** Bytes from the game that the gate has not confirmed: positions confirmed to written, at position % WINDOW. */
	private final byte[] kept = new byte[WINDOW];
	private long confirmed, written, sent;

	/** Guards what goes to the game, separately, because the game may take its time to read. */
	private final Object delivery = new Object();
	private Path receiving;
	private volatile long received;

	private Path active;
	private boolean ready, gameDone;
	private volatile boolean closed;
	private long slowSince, withoutPath = System.nanoTime();
	private int moves;

	/**
	 * @param opened paths that are already open, by route; the link closes them in the end
	 * @param first the route to start with
	 * @param settleMs how long a better route has to be fine before the link goes back to it
	 */
	Link(List<Route> routes, Map<Route, Path> opened, Route first, int settleMs) throws IOException {
		this.routes = List.copyOf(routes);
		this.settleMs = settleMs;
		paths.putAll(opened);
		SecureRandom random = new SecureRandom();
		high = random.nextLong();
		low = random.nextLong();
		// The address the game is told to connect to. The loopback address Java picks can be ::1.
		door = new ServerSocket(0, 1, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
		door.setSoTimeout(30_000);
		Thread.ofVirtual().name("agartha-link").start(() -> run(first));
	}

	int port() {
		return door.getLocalPort();
	}

	/** The route the game uses now, or null while it changes. */
	synchronized Route route() {
		return active == null ? null : active.route;
	}

	synchronized int moves() {
		return moves;
	}

	boolean isClosed() {
		return closed;
	}

	long received() {
		return received;
	}

	/** Why the link gave up, in words for the player, or null if it did not. */
	String failure() {
		return failure;
	}

	private void run(Route first) {
		try {
			Socket accepted = door.accept();
			door.close();
			accepted.setTcpNoDelay(true);
			synchronized (this) {
				game = accepted;
				Path path = paths.get(first);
				if (path != null && path.isOpen()) use(path);
			}
			Thread.ofVirtual().name("agartha-link-game").start(this::readGame);
			Thread.ofVirtual().name("agartha-link-send").start(this::send);
			while (!closed) {
				watch();
				Thread.sleep(100);
			}
		} catch (IOException | InterruptedException e) {
			close();
		}
	}

	/** Decides whether another route should carry the game, and keeps the others open. */
	private synchronized void watch() {
		long now = System.nanoTime();
		for (Route route : routes) {
			Path path = paths.get(route);
			if (path != null && path != active && path.silence() > 2 * DEAD_MS) path.close();
			if ((path == null || !path.isOpen()) && !refused.contains(route) && now >= notBefore.getOrDefault(route, 0L)) {
				notBefore.put(route, now + 15_000_000_000L);
				Thread.ofVirtual().name("agartha-path-open").start(() -> reopen(route));
			}
		}
		if (active != null && active.isOpen() && active.silence() <= DEAD_MS) {
			Path better = null;
			if (active.rtt() > SLOW_MS) {
				if (slowSince == 0) slowSince = now;
				Path fastest = fastest();
				if (now - slowSince > SLOW_FOR_MS * 1_000_000L && fastest != null && fastest.rtt() + GAIN_MS < active.rtt()) better = fastest;
			} else {
				slowSince = 0;
				for (Route route : routes) {
					if (route == active.route) break;
					Path path = paths.get(route);
					if (usable(path) && path.age() > settleMs && path.rtt() < SLOW_MS && path.rtt() < active.rtt() + GAIN_MS) {
						better = path;
						break;
					}
				}
			}
			if (better != null) use(better);
			return;
		}
		if (active != null) {
			LOGGER.info("{} stopped answering", active.route.name());
			drop();
		}
		Path next = null;
		for (Route route : routes) {
			Path path = paths.get(route);
			if (usable(path) && path.rtt() < SLOW_MS) {
				next = path;
				break;
			}
		}
		if (next == null) next = fastest();
		if (next != null) use(next);
		else if (now - withoutPath > GIVE_UP_MS * 1_000_000L) fail("No route to Agartha answered for " + GIVE_UP_MS / 1000 + " seconds.");
	}

	private void fail(String why) {
		if (closed) return;
		if (!refused.isEmpty()) why += " Refused over " + String.join(", ", refused.stream().map(Route::name).toList()) + ".";
		failure = why;
		LOGGER.warn(why);
		close();
	}

	private boolean usable(Path path) {
		return path != active && works(path);
	}

	/** Whether this path is open, measured and answering. */
	static boolean works(Path path) {
		return path != null && path.isOpen() && path.rtt() >= 0 && path.silence() < DEAD_MS;
	}

	private Path fastest() {
		Path best = null;
		for (Path path : paths.values()) if (usable(path) && (best == null || path.rtt() < best.rtt())) best = path;
		return best;
	}

	private void reopen(Route route) {
		try {
			Path path = Path.open(route, OPEN_TIMEOUT_MS);
			synchronized (this) {
				Path old = paths.get(route);
				if (!closed && (old == null || !old.isOpen())) {
					paths.put(route, path);
					return;
				}
			}
			path.close();
		} catch (IOException | RuntimeException e) {
			LOGGER.debug("{} is not available: {}", route.name(), e.toString());
		}
	}

	private void drop() {
		Path old = active;
		active = null;
		ready = false;
		withoutPath = System.nanoTime();
		if (old != null) Thread.ofVirtual().start(old::close);
	}

	/** Moves the game to this path. Nothing is sent on it before the gate says how much it has. */
	private void use(Path path) {
		if (active != null) {
			LOGGER.info("Moving from {} ({} ms) to {} ({} ms)", active.route.name(), active.rtt(), path.route.name(), path.rtt());
			drop();
		}
		active = path;
		slowSince = 0;
		moves++;
		Thread.ofVirtual().name("agartha-path-attach").start(() -> {
			long count;
			synchronized (delivery) {
				receiving = path;
				count = received;
			}
			try {
				path.attach(this, high, low, count);
			} catch (IOException e) {
				path.close();
			}
		});
	}

	synchronized void attached(Path path, boolean accepted, long count) {
		if (path != active) return;
		if (!accepted) {
			// Each route shows the gate a different address, so another one may still be accepted.
			LOGGER.warn("The server refused this connection over {}", path.route.name());
			refused.add(path.route);
			path.close();
			if (refused.containsAll(routes)) fail("The server did not accept this connection.");
			return;
		}
		if (count < confirmed || count > written) {
			fail("The server lost this connection over " + path.route.name() + ".");
			return;
		}
		confirmed = sent = count;
		ready = true;
		notifyAll();
	}

	synchronized void acknowledged(Path path, long count) {
		if (path != active || !ready || count <= confirmed || count > sent) return;
		confirmed = count;
		notifyAll();
	}

	synchronized void lost(Path path) {
		if (path == active) drop();
	}

	/** Gives bytes to the game. Returns false if this path was replaced, so that nothing arrives twice. */
	boolean deliver(Path path, byte[] bytes) {
		synchronized (delivery) {
			if (receiving != path) return false;
			try {
				game.getOutputStream().write(bytes);
			} catch (IOException e) {
				// The game closed its side. What is still on the way to it does not matter any more.
			}
			received += bytes.length;
			return true;
		}
	}

	/** The server closed the connection, and everything before that has arrived. */
	void ended(Path path) {
		synchronized (delivery) {
			if (receiving != path) return;
		}
		close();
	}

	private void readGame() {
		byte[] bytes = new byte[Path.MAX_DATA];
		try {
			InputStream in = game.getInputStream();
			int size;
			while ((size = in.read(bytes)) >= 0) {
				synchronized (this) {
					while (written + size - confirmed > WINDOW && !closed) wait();
					int at = (int) (written % WINDOW), end = Math.min(size, WINDOW - at);
					System.arraycopy(bytes, 0, kept, at, end);
					System.arraycopy(bytes, end, kept, 0, size - end);
					written += size;
					notifyAll();
				}
			}
		} catch (IOException | InterruptedException e) {
			// The game closed its side.
		}
		synchronized (this) {
			gameDone = true;
			notifyAll();
		}
	}

	private void send() {
		byte[] bytes = new byte[Path.MAX_DATA];
		try {
			while (!closed) {
				Path path;
				int size;
				synchronized (this) {
					while (!closed && !(ready && (sent < written || gameDone))) wait();
					if (closed) return;
					path = active;
					size = (int) Math.min(bytes.length, written - sent);
					int at = (int) (sent % WINDOW), end = Math.min(size, WINDOW - at);
					System.arraycopy(kept, at, bytes, 0, end);
					System.arraycopy(kept, 0, bytes, end, size - end);
					sent += size;
				}
				try {
					if (size > 0) {
						path.data(bytes, size);
					} else {
						path.bye();
						// The gate answers with its own end, which closes the link. Closing first could lose the message.
						Thread.sleep(BYE_MS);
						close();
					}
				} catch (IOException e) {
					path.close();
				}
			}
		} catch (InterruptedException e) {
			close();
		}
	}

	/** Ends the game connection and closes all paths. */
	void close() {
		List<Path> open;
		synchronized (this) {
			if (closed) return;
			closed = true;
			active = null;
			ready = false;
			open = List.copyOf(paths.values());
			notifyAll();
		}
		try {
			door.close();
			if (game != null) game.close();
		} catch (IOException e) {
			// Nothing is left to close.
		}
		for (Path path : open) Thread.ofVirtual().start(path::close);
	}
}
