package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import javax.net.ssl.SSLSession;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import org.bukkit.plugin.Plugin;

/**
 * The Resources HTTP transport: origin-bound request contexts, redirect and credential policy,
 * timeouts, cancellation and bounded response bodies.
 */
@UtilityClass
@ParametersAreNonnullByDefault
final class ResourcesTransport {

    /** Shared client with redirects handled by the transport. */
    private static final HttpClient CLIENT =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();

    private static final Duration METADATA_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofSeconds(60);
    // guards against pathological or hostile responses; real payloads sit far below these
    private static final int MAX_METADATA_BYTES = 4 * 1024 * 1024;
    private static final long MAX_DOWNLOAD_BYTES = 512L * 1024 * 1024;
    private static final Logger LOGGER = Logger.getLogger("GuizhanLibPlugin");
    // body reads run on daemon virtual threads so a stuck response close cannot hold the run lease
    private static final ExecutorService BODY_EXECUTOR =
            Executors.newVirtualThreadPerTaskExecutor();

    /**
     * Binds credentials and user agent to an HTTPS base; credentials never follow cross-origin
     * redirects.
     *
     * @param adminBase HTTPS API directory
     * @param globalToken fallback token
     * @param recordConfig per-record overrides
     * @param plugin plugin supplying the default user agent
     * @return bound request context
     * @throws IllegalArgumentException if the base is not an HTTPS directory URI
     */
    @Nonnull
    public static Context bind(
            @Nonnull URI adminBase,
            @Nullable String globalToken,
            @Nonnull UpdaterConfig recordConfig,
            @Nonnull Plugin plugin) {
        return bind(adminBase, globalToken, recordConfig, plugin, CLIENT);
    }

    /**
     * Binds a context using a supplied HTTP client.
     *
     * @param adminBase HTTPS API directory
     * @param globalToken fallback token
     * @param recordConfig per-record overrides
     * @param plugin plugin supplying the default user agent
     * @param client HTTP client
     * @return bound request context
     * @throws IllegalArgumentException if the base is invalid
     */
    static Context bind(
            URI adminBase,
            @Nullable String globalToken,
            UpdaterConfig recordConfig,
            Plugin plugin,
            HttpClient client) {
        if (!"https".equalsIgnoreCase(adminBase.getScheme())
                || adminBase.getHost() == null
                || adminBase.getRawQuery() != null
                || adminBase.getRawFragment() != null) {
            throw new IllegalArgumentException("Admin base must be an HTTPS directory URI");
        }
        URI base =
                URI.create(adminBase.toString() + (adminBase.getPath().endsWith("/") ? "" : "/"));
        String token = recordConfig.apiKey();
        if (token == null || token.isBlank()) token = globalToken;
        String userAgent =
                recordConfig.userAgent() == null
                        ? plugin.getName() + "/" + metaVersion(plugin) + " (GuizhanLibPlugin)"
                        : recordConfig.userAgent();
        return new Context(base, token, userAgent, client);
    }

    /**
     * Local version via Paper {@code PluginMeta} (remapper-safe), falling back to the Bukkit
     * description on Paper &lt; 1.19.3 where {@code getPluginMeta()} does not exist.
     */
    private static String metaVersion(Plugin plugin) {
        try {
            return plugin.getPluginMeta().getVersion();
        } catch (LinkageError e) {
            return plugin.getDescription().getVersion();
        }
    }

    /** Request context that restricts token forwarding and insecure redirects. */
    @ParametersAreNonnullByDefault
    public static final class Context {
        private final URI base;
        @Nullable private final String token;
        private final String userAgent;
        private final HttpClient client;

        /**
         * Creates a context from already validated settings.
         *
         * @param base API directory
         * @param token optional bearer token
         * @param userAgent request identity
         * @param client HTTP client
         */
        Context(URI base, @Nullable String token, String userAgent, HttpClient client) {
            // endpoint paths are resolved relative to the base, so it must end with '/'
            this.base =
                    base.getPath() != null && base.getPath().endsWith("/")
                            ? base
                            : URI.create(base.toString() + "/");
            this.token = token;
            this.userAgent = userAgent;
            this.client = client;
        }

        /**
         * Identifies the API directory bound to this context.
         *
         * @return the bound API directory
         */
        @Nonnull
        public URI base() {
            return base;
        }

        /**
         * Fetches metadata without a run lease.
         *
         * @param uri request URI
         * @return HTTP response
         * @throws IOException if the request fails
         * @throws InterruptedException if interrupted
         */
        @Nonnull
        public HttpResponse<String> get(URI uri) throws IOException, InterruptedException {
            return get(uri, null);
        }

        /**
         * Fetches metadata with optional run cancellation and pacing.
         *
         * @param uri request URI
         * @param run optional run lease
         * @return HTTP response
         * @throws IOException if the request fails
         * @throws InterruptedException if interrupted or stopped
         */
        @Nonnull
        public HttpResponse<String> get(URI uri, @Nullable UpdateRunGate.Run run)
                throws IOException, InterruptedException {
            return request("GET", uri, null, null, METADATA_TIMEOUT, run);
        }

        /**
         * Posts JSON without a run lease.
         *
         * @param uri request URI
         * @param body JSON payload
         * @return HTTP response
         * @throws IOException if the request fails
         * @throws InterruptedException if interrupted
         */
        @Nonnull
        public HttpResponse<String> postJson(URI uri, String body)
                throws IOException, InterruptedException {
            return postJson(uri, body, null);
        }

        /**
         * Posts JSON with optional run cancellation and pacing.
         *
         * @param uri request URI
         * @param body JSON payload
         * @param run optional run lease
         * @throws IOException if the request fails
         * @throws InterruptedException if interrupted or stopped
         */
        @Nonnull
        public HttpResponse<String> postJson(URI uri, String body, @Nullable UpdateRunGate.Run run)
                throws IOException, InterruptedException {
            return request("POST", uri, body, null, METADATA_TIMEOUT, run);
        }

        /**
         * Downloads a successful response to a file without a run lease.
         *
         * @param uri download URI
         * @param destination file to replace
         * @throws IOException if the request or download fails
         * @throws InterruptedException if interrupted
         */
        public void downloadTo(URI uri, Path destination) throws IOException, InterruptedException {
            downloadTo(uri, destination, null);
        }

        /**
         * Downloads a successful response with optional run cancellation and pacing.
         *
         * @param uri download URI
         * @param destination file to replace
         * @param run optional run lease
         * @throws IOException if the request or download fails
         * @throws InterruptedException if interrupted or stopped
         */
        public void downloadTo(URI uri, Path destination, @Nullable UpdateRunGate.Run run)
                throws IOException, InterruptedException {
            HttpResponse<String> response =
                    request("GET", uri, null, destination, DOWNLOAD_TIMEOUT, run);
            if (response.statusCode() != 200)
                throw new IOException("Download failed: HTTP " + response.statusCode());
        }

        private HttpResponse<String> request(
                String method,
                URI target,
                @Nullable String body,
                @Nullable Path destination,
                Duration timeout,
                @Nullable UpdateRunGate.Run run)
                throws IOException, InterruptedException {
            URI uri = base.resolve(target);
            boolean sendToken = sameOrigin(base, uri);
            for (int redirects = 0; redirects <= 5; redirects++) {
                if (uri.getHost() == null
                        || !("https".equalsIgnoreCase(uri.getScheme())
                                || "http".equalsIgnoreCase(uri.getScheme()))) {
                    throw new IOException("Invalid HTTP URL");
                }
                var builder =
                        HttpRequest.newBuilder(uri)
                                .timeout(timeout)
                                .header("User-Agent", userAgent);
                if (sendToken
                        && "https".equalsIgnoreCase(uri.getScheme())
                        && sameOrigin(base, uri)
                        && token != null
                        && !token.isBlank()) {
                    builder.header("Authorization", "Bearer " + token);
                }
                if ("POST".equals(method))
                    builder.header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body));
                else builder.GET();
                var request = builder.build();
                CompletableFuture<HttpResponse<InputStream>> pending =
                        run == null
                                ? client.sendAsync(
                                        request, HttpResponse.BodyHandlers.ofInputStream())
                                : run.awaitSendSlot(() ->
                                        client.sendAsync(
                                                request,
                                                HttpResponse.BodyHandlers.ofInputStream()));
                AtomicBoolean cancelled = new AtomicBoolean();
                AtomicBoolean closeScheduled = new AtomicBoolean();
                AtomicReference<InputStream> bodySlot = new AtomicReference<>();
                AtomicReference<Future<?>> readerSlot = new AtomicReference<>();
                UpdateRunGate.Cancelable cancel =
                        () -> {
                            cancelled.set(true);
                            cancelPending(pending, closeScheduled);
                            Future<?> reader = readerSlot.getAndSet(null);
                            if (reader != null) reader.cancel(true);
                            InputStream pendingBody = bodySlot.getAndSet(null);
                            if (pendingBody != null) closeBodyAsync(pendingBody, closeScheduled);
                        };
                if (run != null) run.registerCancel(cancel);
                HttpResponse<InputStream> response = null;
                boolean redirect = false;
                String text = null;
                int status = -1;
                try {
                    try {
                        response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
                    } catch (TimeoutException ex) {
                        cancel.cancel();
                        if (run != null && run.stopped()) throw stopInterrupted();
                        throw new IOException("HTTP request timed out", ex);
                    } catch (InterruptedException ex) {
                        cancel.cancel();
                        throw ex;
                    } catch (CancellationException ex) {
                        if (run != null && run.stopped()) throw stopInterrupted();
                        throw new IOException("HTTP request cancelled", ex);
                    } catch (ExecutionException ex) {
                        if (run != null && run.stopped()) throw stopInterrupted();
                        Throwable cause = ex.getCause();
                        if (cause instanceof IOException io) throw io;
                        if (cause instanceof RuntimeException runtime) throw runtime;
                        if (cause instanceof Error error) throw error;
                        throw new IOException("HTTP request failed", cause);
                    }
                    bodySlot.set(response.body());
                    if (cancelled.get()) {
                        if (run != null && run.stopped()) throw stopInterrupted();
                        throw new IOException("HTTP request cancelled");
                    }
                    status = response.statusCode();
                    LOGGER.fine(method + " HTTP " + status);
                    redirect =
                            status == 301
                                    || status == 302
                                    || status == 303
                                    || status == 307
                                    || status == 308;
                    if (!redirect && (destination == null || status == 200)) {
                        InputStream input = bodySlot.get();
                        if (input == null) throw new IOException("Missing response body");
                        var reader =
                                BODY_EXECUTOR.submit(() -> {
                                    if (destination == null) return readMetadata(input);
                                    copyDownload(input, destination);
                                    return null;
                                });
                        readerSlot.set(reader);
                        if (cancelled.get()) {
                            reader.cancel(true);
                            if (run != null && run.stopped()) throw stopInterrupted();
                            throw new IOException("HTTP request cancelled");
                        }
                        try {
                            text = reader.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
                        } catch (TimeoutException ex) {
                            reader.cancel(true);
                            cancel.cancel();
                            if (run != null && run.stopped()) throw stopInterrupted();
                            throw new IOException("Response body timed out", ex);
                        } catch (InterruptedException ex) {
                            reader.cancel(true);
                            cancel.cancel();
                            throw ex;
                        } catch (CancellationException ex) {
                            if (run != null && run.stopped()) throw stopInterrupted();
                            throw new IOException("Response body read cancelled", ex);
                        } catch (ExecutionException ex) {
                            if (run != null && run.stopped()) throw stopInterrupted();
                            Throwable cause = ex.getCause();
                            if (cause instanceof IOException io) throw io;
                            if (cause instanceof RuntimeException runtime) throw runtime;
                            if (cause instanceof Error error) throw error;
                            throw new IOException("Response body read failed", cause);
                        }
                    }
                } finally {
                    readerSlot.set(null);
                    if (run != null) run.unregisterCancel(cancel);
                    InputStream leftover = bodySlot.getAndSet(null);
                    if (leftover != null) closeBodyAsync(leftover, closeScheduled);
                }
                if (response == null) throw new IOException("Missing HTTP response");
                if (!redirect) return new TextResponse(response, text);
                URI next =
                        uri.resolve(
                                response.headers()
                                        .firstValue("Location")
                                        .orElseThrow(() ->
                                                new IOException("Redirect without location")));
                checkRedirect(uri, next);
                if (!sameOrigin(base, next)) sendToken = false;
                if (status == 303 || ((status == 301 || status == 302) && "POST".equals(method))) {
                    method = "GET";
                    body = null;
                }
                uri = next;
            }
            throw new IOException("Too many redirects");
        }
    }

    private static InterruptedException stopInterrupted() {
        return new InterruptedException("Updater stopped");
    }

    private static void cancelPending(
            CompletableFuture<HttpResponse<InputStream>> pending, AtomicBoolean closeScheduled) {
        if (pending.cancel(true)) return;
        HttpResponse<InputStream> completed;
        try {
            completed = pending.getNow(null);
        } catch (RuntimeException ex) {
            return;
        }
        if (completed == null) return;
        InputStream body = completed.body();
        if (body != null) closeBodyAsync(body, closeScheduled);
    }

    private static void closeBodyAsync(InputStream input, AtomicBoolean closeScheduled) {
        if (!closeScheduled.compareAndSet(false, true)) return;
        Runnable closer =
                () -> {
                    try {
                        input.close();
                    } catch (Throwable ex) {
                        LOGGER.log(
                                Level.WARNING,
                                "Unable to close HTTP response body ("
                                        + ex.getClass().getSimpleName()
                                        + ")");
                    }
                };
        try {
            BODY_EXECUTOR.execute(closer);
        } catch (RuntimeException ex) {
            LOGGER.log(
                    Level.WARNING,
                    "Unable to schedule HTTP response body close ("
                            + ex.getClass().getSimpleName()
                            + ")");
        }
    }

    private static String readMetadata(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(MAX_METADATA_BYTES + 1);
        if (bytes.length > MAX_METADATA_BYTES)
            throw new IOException("Metadata response exceeds " + MAX_METADATA_BYTES + " bytes");
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void copyDownload(InputStream input, Path destination) throws IOException {
        try (OutputStream output = Files.newOutputStream(destination)) {
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = input.read(buffer)) >= 0) {
                total += read;
                if (total > MAX_DOWNLOAD_BYTES)
                    throw new IOException("Download exceeds " + MAX_DOWNLOAD_BYTES + " bytes");
                output.write(buffer, 0, read);
            }
        }
    }

    /**
     * Rejects redirects that downgrade HTTPS.
     *
     * @param from current URI
     * @param to redirect target
     * @throws IOException if the redirect downgrades HTTPS
     */
    static void checkRedirect(URI from, URI to) throws IOException {
        if ("https".equalsIgnoreCase(from.getScheme()) && !"https".equalsIgnoreCase(to.getScheme()))
            throw new IOException("Insecure redirect");
    }

    private static boolean sameOrigin(URI a, URI b) {
        return a.getHost() != null
                && b.getHost() != null
                && a.getScheme().equalsIgnoreCase(b.getScheme())
                && a.getHost().equalsIgnoreCase(b.getHost())
                && port(a) == port(b);
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0
                ? uri.getPort()
                : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private record TextResponse(HttpResponse<?> source, @Nullable String body)
            implements HttpResponse<String> {
        public int statusCode() {
            return source.statusCode();
        }

        public HttpRequest request() {
            return source.request();
        }

        public Optional<HttpResponse<String>> previousResponse() {
            return Optional.empty();
        }

        public HttpHeaders headers() {
            return source.headers();
        }

        public Optional<SSLSession> sslSession() {
            return source.sslSession();
        }

        public URI uri() {
            return source.uri();
        }

        public HttpClient.Version version() {
            return source.version();
        }
    }
}
