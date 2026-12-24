package xyz.agartha.helper;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks {@link Link} against stand-in gates that speak the frames of the gate and echo the game's bytes. The game is
 * told to connect to 127.0.0.1, also in a JVM that prefers IPv6.
 */
public final class LinkCheck {
	private static final byte[] SENT = "a login".getBytes();

	public static void main(String[] args) throws Exception {
		try (ServerSocket refusing = gate(false); ServerSocket accepting = gate(true)) {
			Link link = link(refusing, accepting);
			check(echoes(link), "a route that refuses the game is replaced by one that accepts it");
			link.close();

			link = link(refusing);
			check(!echoes(link), "a connection that every route refuses ends");
			check(link.isClosed() && link.failure() != null && link.failure().contains("Route 0"), "and says which route refused it");
		}
		System.out.println("link checks passed");
		System.exit(0);
	}

	private static void check(boolean passed, String what) {
		if (!passed) throw new AssertionError("not true: " + what);
	}

	private static boolean echoes(Link link) throws IOException {
		try (Socket game = new Socket("127.0.0.1", link.port())) {
			game.setSoTimeout(5_000);
			game.getOutputStream().write(SENT);
			return game.getInputStream().readNBytes(SENT.length).length == SENT.length;
		}
	}

	private static Link link(ServerSocket... gates) throws IOException, InterruptedException {
		List<Route> routes = new ArrayList<>();
		Map<Route, Path> opened = new HashMap<>();
		for (ServerSocket gate : gates) {
			Route route = new Route("Route " + routes.size(), "link://127.0.0.1:" + gate.getLocalPort());
			routes.add(route);
			opened.put(route, Path.open(route, 4_000));
		}
		Thread.sleep(700); // until the paths have measured themselves
		return new Link(routes, opened, routes.getFirst(), 30_000);
	}

	private static ServerSocket gate(boolean accepts) throws IOException {
		ServerSocket server = new ServerSocket(0, 8, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
		Thread.ofVirtual().start(() -> {
			try {
				while (true) {
					Socket path = server.accept();
					Thread.ofVirtual().start(() -> serve(path, accepts));
				}
			} catch (IOException e) {
				// The check closed the gate.
			}
		});
		return server;
	}

	private static void serve(Socket path, boolean accepts) {
		try (path) {
			DataInputStream in = new DataInputStream(path.getInputStream());
			DataOutputStream out = new DataOutputStream(path.getOutputStream());
			for (int packet = 0; packet < 2; packet++) in.readNBytes(in.readUnsignedByte()); // the greeting
			in.readNBytes(5);
			out.write(0);
			while (true) {
				switch (in.readUnsignedByte()) {
					case Path.PING -> {
						long stamp = in.readLong();
						out.write(Path.PONG);
						out.writeLong(stamp);
					}
					case Path.ACK -> in.readLong();
					case Path.ATTACH -> {
						in.readNBytes(24);
						out.write(Path.ATTACHED);
						out.write(accepts ? 0 : 1);
						out.writeLong(0);
					}
					case Path.DATA -> {
						byte[] data = in.readNBytes(in.readInt());
						out.write(Path.DATA);
						out.writeInt(data.length);
						out.write(data);
					}
					default -> {
						return;
					}
				}
			}
		} catch (IOException e) {
			// The link closed the path.
		}
	}
}
