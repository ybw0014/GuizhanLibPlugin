package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.logging.StreamHandler;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ResourcesApiTest {
    private static final String FOUND =
            "{\"code\":0,\"data\":{\"id\":\"v1\",\"version\":\"1\",\"name\":\"Version\",\"files\":[{\"id\":\"f1\",\"name\":\"x.jar\"}]}}";

    @TempDir Path temp;

    @Test
    void pathsBatchingAndIndividualOutcomes() throws Exception {
        List<String> paths = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    paths.add(exchange.getRequestURI().toString());
                    String response;
                    if (exchange.getRequestMethod().equals("POST")) {
                        var keys =
                                JsonParser.parseString(
                                                new String(
                                                        exchange.getRequestBody().readAllBytes(),
                                                        StandardCharsets.UTF_8))
                                        .getAsJsonObject()
                                        .getAsJsonArray("keys");
                        sizes.add(keys.size());
                        response =
                                "{\"code\":0,\"data\":{\"k0\":{\"project\":{\"slug\":\"p\"},\"channel\":{\"slug\":\"c\"}},\"k1\":null,\"k3\":{}}}";
                    } else response = FOUND;
                    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        server.start();
        try {
            for (String suffix : List.of("", "/")) {
                var context = context(server, suffix);
                List<String> keys = new ArrayList<>();
                for (int i = 0; i < 101; i++) keys.add("k" + i);
                keys.add("k0");
                var result = ResourcesApi.resolveBatch(context, keys, null);
                assertEquals(101, result.size());
                assertEquals(ResourcesApi.BatchStatus.FOUND, result.get("k0").status());
                assertEquals(new ResourcesApi.Mapping("p", "c"), result.get("k0").mapping());
                assertEquals(ResourcesApi.BatchStatus.NO_MAPPING, result.get("k1").status());
                assertEquals(ResourcesApi.BatchStatus.INCOMPLETE, result.get("k2").status());
                assertEquals(ResourcesApi.BatchStatus.INCOMPLETE, result.get("k3").status());
                assertEquals(
                        ResourcesApi.LatestStatus.FOUND,
                        ResourcesApi.latest(context, "p", null, null, null).status());
            }
            assertEquals(List.of(100, 1, 100, 1), sizes);
            assertTrue(paths.stream().allMatch(p -> p.startsWith("/api/v1/")));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void retriesAndFilteredFallback() throws Exception {
        AtomicInteger count = new AtomicInteger();
        List<String> paths = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    paths.add(exchange.getRequestURI().toString());
                    int n = count.incrementAndGet();
                    int status = n == 1 || n >= 4 && n <= 6 ? 429 : n == 2 ? 404 : 200;
                    String response = status == 404 ? "{\"code\":5300}" : FOUND;
                    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(status, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        server.start();
        try {
            var context = context(server, "");
            assertEquals(
                    ResourcesApi.LatestStatus.FOUND,
                    ResourcesApi.latest(context, "p", "c", "1.21", null).status());
            assertTrue(paths.get(1).contains("mc=1.21"));
            assertFalse(paths.get(2).contains("mc="));
            assertEquals(
                    ResourcesApi.LatestStatus.UNAVAILABLE,
                    ResourcesApi.latest(context, "p", null, null, null).status());
            assertEquals(6, count.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void errorsAndIncompleteData() throws Exception {
        String[] bodies = {
            "{\"code\":2}",
            "{\"code\":5000}",
            "{\"code\":5200}",
            "{\"code\":0,\"data\":{\"id\":\"v\",\"version\":\"1\",\"files\":[]}}",
            "{\"code\":0,\"data\":{\"id\":\"v\",\"files\":[{}]}}"
        };
        AtomicInteger count = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    int n = count.getAndIncrement();
                    byte[] bytes = bodies[n].getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(n < 3 ? 404 : 200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        server.start();
        try {
            var context = context(server, "");
            for (var expected :
                    List.of(
                            ResourcesApi.LatestStatus.UNAVAILABLE,
                            ResourcesApi.LatestStatus.PROJECT_MISSING,
                            ResourcesApi.LatestStatus.CHANNEL_MISSING,
                            ResourcesApi.LatestStatus.INCOMPLETE,
                            ResourcesApi.LatestStatus.INCOMPLETE)) {
                assertEquals(
                        expected, ResourcesApi.latest(context, "p", null, null, null).status());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void bindingRejectsHttpAndDowngrade() {
        var config = UpdaterConfig.builder().userAgent("test").build();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        ResourcesTransport.bind(
                                URI.create("http://localhost/api"), null, config, null));
        assertThrows(
                java.io.IOException.class,
                () ->
                        ResourcesTransport.checkRedirect(
                                URI.create("https://localhost/a"),
                                URI.create("http://localhost/b")));
    }

    @Test
    void httpsRequestsRedirectsCredentialsAndLogs() throws Exception {
        Path store = temp.resolve("server.p12");
        var process =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "keytool")
                                        .toString(),
                                "-genkeypair",
                                "-alias",
                                "test",
                                "-keyalg",
                                "RSA",
                                "-keystore",
                                store.toString(),
                                "-storetype",
                                "PKCS12",
                                "-storepass",
                                "changeit",
                                "-keypass",
                                "changeit",
                                "-dname",
                                "CN=localhost",
                                "-validity",
                                "1",
                                "-ext",
                                "SAN=dns:localhost,ip:127.0.0.1",
                                "-noprompt")
                        .redirectErrorStream(true)
                        .start();
        process.getInputStream().readAllBytes();
        assertEquals(0, process.waitFor());
        var keys = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(store)) {
            keys.load(input, "changeit".toCharArray());
        }
        var km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(keys, "changeit".toCharArray());
        var tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(keys);
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(km.getKeyManagers(), tm.getTrustManagers(), null);
        var server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(ssl));
        var lastPath = new AtomicReference<String>();
        var lastAuth = new AtomicReference<String>();
        var middleAuth = new AtomicReference<String>();
        var lastBody = new AtomicReference<String>();
        var lastType = new AtomicReference<String>();
        server.createContext(
                "/",
                exchange -> {
                    String path = exchange.getRequestURI().getPath();
                    lastPath.set(path);
                    lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                    lastType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
                    lastBody.set(
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8));
                    int port = server.getAddress().getPort();
                    String location =
                            switch (path) {
                                case "/api/v1/same" -> "/api/v1/final";
                                case "/api/v1/cross" ->
                                        "https://127.0.0.1:" + port + "/api/v1/middle";
                                case "/api/v1/middle" -> {
                                    middleAuth.set(lastAuth.get());
                                    yield "https://localhost:" + port + "/api/v1/final";
                                }
                                case "/api/v1/loop301",
                                        "/api/v1/loop302",
                                        "/api/v1/loop303",
                                        "/api/v1/loop307",
                                        "/api/v1/loop308" ->
                                        path;
                                default -> null;
                            };
                    if (location != null) {
                        exchange.getResponseHeaders().set("Location", location);
                        exchange.sendResponseHeaders(
                                path.contains("/loop")
                                        ? Integer.parseInt(path.substring(path.length() - 3))
                                        : 302,
                                -1);
                    } else {
                        byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(200, body.length);
                        exchange.getResponseBody().write(body);
                    }
                    exchange.close();
                });
        server.start();
        var logger = Logger.getLogger("GuizhanLibPlugin");
        var oldLevel = logger.getLevel();
        var output = new ByteArrayOutputStream();
        var handler = new StreamHandler(output, new SimpleFormatter());
        logger.setLevel(Level.FINE);
        handler.setLevel(Level.FINE);
        logger.addHandler(handler);
        try {
            var client =
                    HttpClient.newBuilder()
                            .sslContext(ssl)
                            .followRedirects(HttpClient.Redirect.NEVER)
                            .build();
            int port = server.getAddress().getPort();
            URI base = URI.create("https://localhost:" + port + "/api/v1");
            var config = UpdaterConfig.builder().apiKey("record-secret").userAgent("test").build();
            var context = ResourcesTransport.bind(base, "global-secret", config, null, client);
            assertEquals("ok", context.get(URI.create("endpoint?secret=record-secret")).body());
            assertEquals("/api/v1/endpoint", lastPath.get());
            assertEquals("Bearer record-secret", lastAuth.get());
            var trailing =
                    ResourcesTransport.bind(URI.create(base + "/"), null, config, null, client);
            trailing.get(URI.create("endpoint"));
            assertEquals("/api/v1/endpoint", lastPath.get());
            context.get(URI.create("same"));
            assertEquals("Bearer record-secret", lastAuth.get());
            context.get(URI.create("cross"));
            assertNull(middleAuth.get());
            assertNull(lastAuth.get());
            for (int status : new int[] {301, 302, 303, 307, 308}) {
                assertThrows(
                        java.io.IOException.class, () -> context.get(URI.create("loop" + status)));
            }
            var global =
                    ResourcesTransport.bind(
                            base,
                            "global-secret",
                            UpdaterConfig.builder().userAgent("test").build(),
                            null,
                            client);
            global.get(URI.create("https://127.0.0.1:" + port + "/api/v1/final"));
            assertNull(lastAuth.get());
            context.postJson(URI.create("post"), "{\"ok\":true}");
            assertEquals("{\"ok\":true}", lastBody.get());
            assertEquals("application/json", lastType.get());
            handler.flush();
            assertFalse(output.toString(StandardCharsets.UTF_8).contains("record-secret"));
            assertFalse(output.toString(StandardCharsets.UTF_8).contains("global-secret"));
        } finally {
            logger.removeHandler(handler);
            logger.setLevel(oldLevel);
            handler.close();
            server.stop(0);
        }
    }

    private static ResourcesTransport.Context context(HttpServer server, String suffix) {
        return new ResourcesTransport.Context(
                URI.create(
                        "http://localhost:" + server.getAddress().getPort() + "/api/v1" + suffix),
                null,
                "test",
                HttpClient.newHttpClient());
    }

    @Test
    void pathsConsistentUnderCustomPrefix() throws Exception {
        List<String> paths = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    paths.add(exchange.getRequestURI().getPath());
                    byte[] bytes = FOUND.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        server.start();
        try {
            var context =
                    new ResourcesTransport.Context(
                            URI.create(
                                    "http://localhost:"
                                            + server.getAddress().getPort()
                                            + "/prefix/api/v1"),
                            null,
                            "test",
                            HttpClient.newHttpClient());
            ResourcesApi.resolveBatch(context, List.of("k"), null);
            ResourcesApi.latest(context, "p", null, null, null);
            var url =
                    ResourcesApi.downloadUrl(
                            context,
                            "p",
                            new ResourcesApi.Latest(
                                    ResourcesApi.LatestStatus.FOUND,
                                    "v1",
                                    "1",
                                    "Version",
                                    "x.jar",
                                    "f1",
                                    null,
                                    false));
            assertEquals("/prefix/api/v1/data/guizhan-builds-mappings", paths.get(0));
            assertEquals("/prefix/api/v1/projects/p/versions/latest", paths.get(1));
            assertEquals(
                    "http://localhost:"
                            + server.getAddress().getPort()
                            + "/prefix/api/v1/projects/p/versions/v1/download/f1",
                    url.toString());
        } finally {
            server.stop(0);
        }
    }
}
