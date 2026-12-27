package dev.progressionmaster.price;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.zip.GZIPInputStream;

/** Blocking GET for worker threads, with size and time limits. */
public final class HttpFetcher {
	/** Thrown for HTTP 429 with the time the server asked us to wait. */
	public static final class RateLimited extends IOException {
		public final long retryAfterMillis;

		RateLimited(long retryAfterMillis) {
			super("Rate limited");
			this.retryAfterMillis = retryAfterMillis;
		}
	}

	private static final int MAX_EXCHANGE = 8 * 1024 * 1024;
	private static final int MAX_BYTES = 32 * 1024 * 1024;
	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL).build();
	/** Never follows redirects, so an account id only reaches the address the player entered. */
	private final HttpClient direct = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();

	/** GET that also returns the JSON error answers of ProgressionMaster's own backend. */
	public String exchange(URI uri) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(45)).header("User-Agent", "ProgressionMaster-Mod").header("Accept", "application/json").GET().build();
		HttpResponse<InputStream> response = direct.send(request, HttpResponse.BodyHandlers.ofInputStream());
		try (InputStream in = response.body()) {
			byte[] all = in.readNBytes(MAX_EXCHANGE + 1);
			if (all.length > MAX_EXCHANGE) {
				throw new IOException("Response from " + uri.getHost() + " is too large");
			}
			boolean json = response.headers().firstValue("Content-Type").orElse("").startsWith("application/json");
			if (response.statusCode() != 200 && !json) {
				throw new IOException("HTTP " + response.statusCode() + " from " + uri.getHost());
			}
			return new String(all, StandardCharsets.UTF_8);
		}
	}

	public String get(URI uri) throws IOException, InterruptedException {
		HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
				.header("User-Agent", "ProgressionMaster-Mod").header("Accept-Encoding", "gzip").GET().build();
		HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
		try (InputStream raw = response.body()) {
			if (response.statusCode() == 429) {
				long seconds = response.headers().firstValue("Retry-After").filter(s -> s.matches("\\d{1,5}")).map(Long::parseLong).orElse(300L);
				throw new RateLimited(Math.max(30, seconds) * 1000);
			}
			if (response.statusCode() != 200) {
				throw new IOException("HTTP " + response.statusCode() + " from " + uri.getHost());
			}
			boolean gzip = response.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip");
			ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 16);
			try (InputStream in = gzip ? new GZIPInputStream(raw) : raw) {
				byte[] buffer = new byte[16384];
				for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
					if (out.size() + n > MAX_BYTES) {
						throw new IOException("Response from " + uri.getHost() + " is too large");
					}
					out.write(buffer, 0, n);
				}
			}
			return out.toString(StandardCharsets.UTF_8);
		}
	}
}
