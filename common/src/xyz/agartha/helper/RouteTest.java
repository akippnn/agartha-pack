package xyz.agartha.helper;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Times one way of reaching a Minecraft server with ordinary server-list pings. It blocks, so run it off the client
 * thread.
 *
 * <p>The result is an average, not a best case: lost packets show up as rare long waits, and a route with those feels
 * worse than a slightly slower steady one.
 */
final class RouteTest {
	private static final int SAMPLES = 6;
	private static final int TIMEOUT_MS = 3000;
	private static final int MAX_PACKET = 1 << 20;

	private RouteTest() {}

	/**
	 * Returns the average answer time in milliseconds. A sample that fails counts as the full timeout.
	 *
	 * @throws IOException if the first sample fails, which means that the route does not work at all
	 */
	static int measure(InetSocketAddress target, String host, int port, int protocol) throws IOException {
		long total = sample(target, host, port, protocol);
		for (int i = 1; i < SAMPLES; i++) {
			if (Thread.currentThread().isInterrupted()) throw new IOException("cancelled");
			try {
				total += sample(target, host, port, protocol);
			} catch (IOException e) {
				total += TIMEOUT_MS;
			}
		}
		return (int) (total / SAMPLES);
	}

	/** The server closes the connection after one ping, so every sample needs its own. */
	private static long sample(InetSocketAddress target, String host, int port, int protocol) throws IOException {
		try (Socket socket = new Socket()) {
			socket.setTcpNoDelay(true);
			socket.setSoTimeout(TIMEOUT_MS);
			socket.connect(target, TIMEOUT_MS);
			DataOutputStream out = new DataOutputStream(socket.getOutputStream());
			DataInputStream in = new DataInputStream(socket.getInputStream());

			ByteArrayOutputStream body = new ByteArrayOutputStream();
			DataOutputStream handshake = new DataOutputStream(body);
			byte[] name = host.getBytes(StandardCharsets.UTF_8);
			varInt(handshake, 0);
			varInt(handshake, protocol);
			varInt(handshake, name.length);
			handshake.write(name);
			handshake.writeShort(port);
			varInt(handshake, 1);

			ByteArrayOutputStream request = new ByteArrayOutputStream();
			DataOutputStream packets = new DataOutputStream(request);
			varInt(packets, body.size());
			body.writeTo(packets);
			packets.write(new byte[] {1, 0});
			long start = System.nanoTime();
			out.write(request.toByteArray());
			skipPacket(in);
			long status = System.nanoTime() - start;

			start = System.nanoTime();
			out.write(new byte[] {9, 1, 0, 0, 0, 0, 0, 0, 0, 0});
			skipPacket(in);
			long ping = System.nanoTime() - start;
			return (status + ping) / 2_000_000;
		}
	}

	private static void skipPacket(DataInputStream in) throws IOException {
		int size = 0;
		for (int shift = 0; ; shift += 7) {
			int next = in.readUnsignedByte();
			size |= (next & 127) << shift;
			if (next < 128) break;
			if (shift == 28) throw new IOException("bad packet size");
		}
		if (size <= 0 || size > MAX_PACKET) throw new IOException("bad packet size");
		in.readFully(new byte[size]);
	}

	private static void varInt(DataOutputStream out, int value) throws IOException {
		while ((value & ~127) != 0) {
			out.writeByte(value & 127 | 128);
			value >>>= 7;
		}
		out.writeByte(value);
	}
}
