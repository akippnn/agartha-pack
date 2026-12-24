package xyz.agartha.helper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntConsumer;

/**
 * Downloads over https from Modrinth and GitHub only. Each redirect is checked like the first address. It blocks.
 * The update program runs from a copy of this class, so it uses nothing but Java itself and has no inner classes.
 */
final class Download {
	private static final String RELEASE = "https://github.com/akippnn/agartha-pack/releases/latest/download/agartha-%s.json";
	/** The last two are where GitHub keeps the files of releases. */
	private static final Set<String> HOSTS = Set.of("cdn.modrinth.com", "github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com");
	/** For tests: another address for the list. Only a server on this computer is accepted. */
	private static final URI TEST = testAddress(System.getProperty("agartha.test.list"));
	private static final int MAX_REDIRECTS = 5;
	private static final int CONNECT_TIMEOUT_MS = 10_000;
	private static final int READ_TIMEOUT_MS = 20_000;

	private Download() {}

	private static URI testAddress(String address) {
		if (address == null) return null;
		URI uri = URI.create(address);
		if ("http".equals(uri.getScheme()) && ("127.0.0.1".equals(uri.getHost()) || "[::1]".equals(uri.getHost()))) return uri;
		System.err.println("Ignored agartha.test.list, because it is not on this computer");
		return null;
	}

	/**
	 * Reads the list of the newest release.
	 *
	 * @param totalMs how long the whole request may take, redirects included
	 * @throws IOException if there is no answer in time, no internet, or the list is longer than maxBytes
	 */
	static String list(String loader, int maxBytes, int totalMs) throws IOException {
		String address = TEST != null ? TEST.toString() : RELEASE.formatted(loader);
		String[] text = new String[1];
		IOException[] failure = new IOException[1];
		Thread reader = new Thread(() -> {
			try (InputStream in = open(address, totalMs, totalMs)) {
				byte[] json = in.readNBytes(maxBytes + 1);
				if (json.length > maxBytes) throw new IOException("the list is too long");
				text[0] = new String(json, StandardCharsets.UTF_8);
			} catch (IOException e) {
				failure[0] = e;
			}
		}, "Agartha list");
		reader.setDaemon(true);
		reader.start();
		try {
			reader.join(totalMs);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted", e);
		}
		if (reader.isAlive()) throw new IOException("no answer from the list in " + totalMs + " ms");
		if (failure[0] != null) throw failure[0];
		return text[0];
	}

	/**
	 * Writes the file to the target, which is only complete and correct if this returns normally. An exception thrown
	 * by the progress consumer stops the download.
	 */
	static void file(String url, String name, long size, String sha512, Path target, IntConsumer progress) throws IOException {
		try (InputStream in = open(url, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS); OutputStream out = Files.newOutputStream(target)) {
			byte[] buffer = new byte[1 << 16];
			long left = size;
			for (int count; (count = in.read(buffer)) >= 0; ) {
				left -= count;
				if (left < 0) break;
				out.write(buffer, 0, count);
				progress.accept(count);
			}
			if (left != 0) throw new IOException(name + " does not have the size in the list");
		}
		if (!ModSwitch.matches(target, sha512)) throw new IOException(name + " does not have the checksum in the list");
	}

	private static InputStream open(String address, int connectMs, int readMs) throws IOException {
		try {
			URI uri = new URI(address);
			for (int i = 0; i <= MAX_REDIRECTS; i++) {
				if (!isAllowed(uri)) throw new IOException("not an allowed address: " + uri.getScheme() + "://" + uri.getHost());
				HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
				connection.setInstanceFollowRedirects(false);
				connection.setConnectTimeout(connectMs);
				connection.setReadTimeout(readMs);
				connection.setRequestProperty("User-Agent", "agartha-pack");
				int status = connection.getResponseCode();
				if (status == 200) return connection.getInputStream();
				String next = connection.getHeaderField("Location");
				connection.disconnect();
				if (status < 300 || status >= 400 || next == null) throw new IOException("answer " + status + " from " + uri.getHost());
				uri = uri.resolve(new URI(next));
			}
			throw new IOException("too many redirects");
		} catch (URISyntaxException | IllegalArgumentException e) {
			throw new IOException("bad address", e);
		}
	}

	private static boolean isAllowed(URI uri) {
		if (uri.getHost() == null || uri.getUserInfo() != null) return false;
		if (TEST != null && TEST.getScheme().equals(uri.getScheme()) && TEST.getHost().equals(uri.getHost()) && TEST.getPort() == uri.getPort()) return true;
		return "https".equals(uri.getScheme()) && HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT)) && (uri.getPort() == -1 || uri.getPort() == 443);
	}
}
