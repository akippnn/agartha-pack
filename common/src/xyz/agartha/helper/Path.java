package xyz.agartha.helper;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * One open connection to the Agartha gate over one {@link Route}. It measures itself with a ping twice a second, so an
 * idle one shows whether its route would work. A {@link Link} decides which path carries the game.
 */
final class Path implements Closeable {
	/** The gate does not know this player's machine as an online Tailscale device. */
	static final class RefusedException extends IOException {
		RefusedException() {
			super("not on the Agartha network");
		}
	}

	static final int DATA = 1, ACK = 2, PING = 3, PONG = 4, ATTACH = 5, ATTACHED = 6, BYE = 7, END = 8;
	static final int MAX_DATA = 16_384;
	private static final byte[] MAGIC = {(byte) 0xFE, 'A', 'G', 'T', 1};
	private static final int PING_EVERY_MS = 500;
	/** The username that tells the gate that a path follows instead of a game. */
	private static final String GREETER = "Agartha_Link";

	final Route route;
	private final DataInputStream in;
	private final DataOutputStream out;
	private final Closeable transport;
	private final long opened = System.nanoTime();
	private volatile long answered = System.nanoTime();
	private volatile double rtt = -1;
	private volatile boolean closed;
	private volatile Link link;

	private Path(Route route, InputStream in, OutputStream out, Closeable transport) {
		this.route = route;
		this.in = new DataInputStream(in);
		this.out = new DataOutputStream(new BufferedOutputStream(out, MAX_DATA + 16));
		this.transport = transport;
	}

	/** Connects and waits until the gate accepts. Blocks for at most about twice the timeout. */
	static Path open(Route route, int timeoutMs) throws IOException {
		Path path;
		URI uri = URI.create(route.address());
		if (uri.getScheme().startsWith("ws")) {
			WebSocketStreams streams = new WebSocketStreams(uri, timeoutMs);
			path = new Path(route, streams.in, streams.out, streams);
		} else {
			Socket socket = new Socket();
			try {
				socket.setTcpNoDelay(true);
				socket.connect(new InetSocketAddress(uri.getHost(), uri.getPort()), timeoutMs);
				path = new Path(route, socket.getInputStream(), socket.getOutputStream(), socket);
				path.out.write(greeting(uri.getHost(), uri.getPort()));
			} catch (IOException e) {
				socket.close();
				throw e;
			}
		}
		Thread guard = Thread.ofVirtual().start(() -> {
			try {
				Thread.sleep(timeoutMs);
				path.close();
			} catch (InterruptedException e) {
				// The gate answered in time.
			}
		});
		try {
			path.out.write(MAGIC);
			path.out.flush();
			if (path.in.readUnsignedByte() != 0) throw new RefusedException();
		} catch (IOException e) {
			path.close();
			throw e;
		} finally {
			guard.interrupt();
		}
		Thread.ofVirtual().name("agartha-path-read").start(path::read);
		Thread.ofVirtual().name("agartha-path-ping").start(path::ping);
		return path;
	}

	/** The start of a Minecraft login. playit cuts connections that begin with anything else. */
	private static byte[] greeting(String host, int port) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream packets = new DataOutputStream(bytes);
		byte[] name = host.getBytes(StandardCharsets.US_ASCII);
		if (name.length > 100) throw new IOException("the address is too long");
		packets.writeByte(name.length + 6);
		packets.writeByte(0);
		packets.writeByte(0); // game version, which nobody reads
		packets.writeByte(name.length);
		packets.write(name);
		packets.writeShort(port);
		packets.writeByte(2);
		byte[] user = GREETER.getBytes(StandardCharsets.US_ASCII);
		packets.writeByte(user.length + 18);
		packets.writeByte(0);
		packets.writeByte(user.length);
		packets.write(user);
		packets.write(new byte[16]);
		return bytes.toByteArray();
	}

	/** Smoothed answer time in milliseconds, or -1 before the first answer. */
	int rtt() {
		return (int) Math.round(rtt);
	}

	/** Milliseconds since something last arrived. */
	long silence() {
		return (System.nanoTime() - answered) / 1_000_000;
	}

	long age() {
		return (System.nanoTime() - opened) / 1_000_000;
	}

	boolean isOpen() {
		return !closed;
	}

	void attach(Link link, long high, long low, long received) throws IOException {
		this.link = link;
		synchronized (out) {
			out.writeByte(ATTACH);
			out.writeLong(high);
			out.writeLong(low);
			out.writeLong(received);
			out.flush();
		}
	}

	void data(byte[] bytes, int size) throws IOException {
		synchronized (out) {
			out.writeByte(DATA);
			out.writeInt(size);
			out.write(bytes, 0, size);
			out.flush();
		}
	}

	void number(int type, long value) throws IOException {
		synchronized (out) {
			out.writeByte(type);
			out.writeLong(value);
			out.flush();
		}
	}

	void bye() throws IOException {
		synchronized (out) {
			out.writeByte(BYE);
			out.flush();
		}
	}

	private void ping() {
		try {
			while (!closed) {
				Link user = link;
				if (user != null) number(ACK, user.received());
				number(PING, System.nanoTime());
				Thread.sleep(PING_EVERY_MS);
			}
		} catch (IOException | InterruptedException e) {
			close();
		}
	}

	private void read() {
		try {
			while (true) {
				int type = in.readUnsignedByte();
				// While much is loading, the answer to a ping waits behind it. Whatever arrives shows that the route works.
				answered = System.nanoTime();
				switch (type) {
					case PONG -> {
						double took = (System.nanoTime() - in.readLong()) / 1e6;
						rtt = rtt < 0 ? took : rtt + (took - rtt) / 4;
					}
					case DATA -> {
						int size = in.readInt();
						if (size <= 0 || size > MAX_DATA) throw new IOException("bad size " + size);
						byte[] bytes = in.readNBytes(size);
						if (bytes.length < size || link == null || !link.deliver(this, bytes)) throw new IOException("not used any more");
					}
					case ACK -> {
						long count = in.readLong();
						if (link != null) link.acknowledged(this, count);
					}
					case ATTACHED -> {
						int status = in.readUnsignedByte();
						long count = in.readLong();
						if (link != null) link.attached(this, status == 0, count);
					}
					case END -> {
						if (link != null) link.ended(this);
					}
					default -> throw new IOException("unknown frame " + type);
				}
			}
		} catch (IOException e) {
			close();
		}
	}

	@Override
	public void close() {
		if (closed) return;
		closed = true;
		try {
			transport.close();
		} catch (IOException e) {
			// It is gone either way.
		}
		if (link != null) link.lost(this);
	}

	/** Makes a WebSocket look like a pair of streams. Every flush becomes one message. */
	private static final class WebSocketStreams implements WebSocket.Listener, Closeable {
		private static final byte[] LAST = {};
		private final LinkedBlockingQueue<byte[]> arrived = new LinkedBlockingQueue<>();
		private final HttpClient client;
		private final WebSocket socket;
		private volatile boolean closed;

		final InputStream in = new InputStream() {
			private ByteArrayInputStream now = new ByteArrayInputStream(LAST);

			@Override
			public int read() throws IOException {
				byte[] one = new byte[1];
				return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
			}

			@Override
			public int read(byte[] target, int from, int size) throws IOException {
				if (size == 0) return 0;
				while (now.available() == 0) {
					try {
						byte[] next = arrived.take();
						if (next == LAST) {
							arrived.add(LAST);
							return -1;
						}
						now = new ByteArrayInputStream(next);
						socket.request(1);
					} catch (InterruptedException e) {
						throw new IOException("interrupted", e);
					}
				}
				return now.read(target, from, size);
			}
		};

		final OutputStream out = new OutputStream() {
			@Override
			public void write(int value) throws IOException {
				write(new byte[] {(byte) value}, 0, 1);
			}

			@Override
			public void write(byte[] bytes, int from, int size) throws IOException {
				if (closed) throw new IOException("closed");
				try {
					socket.sendBinary(ByteBuffer.wrap(bytes, from, size), true).get();
				} catch (InterruptedException | ExecutionException e) {
					throw new IOException("cannot send", e);
				}
			}
		};

		WebSocketStreams(URI uri, int timeoutMs) throws IOException {
			client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofMillis(timeoutMs)).build();
			var opening = client.newWebSocketBuilder().connectTimeout(Duration.ofMillis(timeoutMs)).buildAsync(uri, this);
			try {
				socket = opening.get(timeoutMs * 2L, TimeUnit.MILLISECONDS);
			} catch (InterruptedException | ExecutionException | TimeoutException e) {
				opening.thenAccept(WebSocket::abort);
				client.shutdownNow();
				throw new IOException("cannot connect to " + uri.getHost(), e);
			}
		}

		@Override
		public void onOpen(WebSocket socket) {
			socket.request(8);
		}

		@Override
		public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer data, boolean last) {
			byte[] bytes = new byte[data.remaining()];
			data.get(bytes);
			if (bytes.length > 0) arrived.add(bytes);
			else socket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket socket, int status, String reason) {
			arrived.add(LAST);
			return null;
		}

		@Override
		public void onError(WebSocket socket, Throwable error) {
			arrived.add(LAST);
		}

		@Override
		public void close() {
			closed = true;
			arrived.add(LAST);
			socket.abort();
			client.shutdownNow();
		}
	}
}