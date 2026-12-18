package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StagedJarTest {

    private static final String SHA = repeat("ab", 32);

    private static String repeat(String s, int n) {
        return s.repeat(n);
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of()
                .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static byte[] jarBytes(int size) {
        // a minimal but structurally valid jar: manifest, plugin descriptor and filler padding
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            zip.write("Manifest-Version: 1.0\n\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("plugin.yml"));
            zip.write("name: p\nversion: 1.0\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("padding.bin"));
            zip.write(new byte[Math.max(0, size)]);
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static StagedJar.Downloader serving(byte[] data) {
        return (url, destination) -> Files.write(destination, data);
    }

    private static StagedJar.Downloader failing(AtomicInteger attempts) {
        return (url, destination) -> {
            attempts.incrementAndGet();
            Files.write(destination, jarBytes(16));
            throw new IOException("interrupted");
        };
    }

    @Test
    void publishesUnderLocalJarName(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        byte[] payload = jarBytes(64);
        Path localJar = tmp.resolve("My-Plugin-1.0.jar");
        Files.write(localJar, new byte[0]);

        try (StagedJar staged =
                StagedJar.prepare(
                        update,
                        localJar,
                        URI.create("https://resources.example.com/download"),
                        sha256(payload),
                        serving(payload))) {
            Path target = staged.publish();
            assertEquals("My-Plugin-1.0.jar", target.getFileName().toString());
            assertArrayEquals(payload, Files.readAllBytes(target));
            staged.close();
            assertTrue(
                    Files.list(update).noneMatch(p -> p.getFileName().toString().endsWith(".tmp")),
                    "no temp file may remain");
        }
    }

    @Test
    void tempFileIsNotAJar(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        StagedJar.Downloader waiting =
                (url, destination) -> {
                    Files.write(destination, jarBytes(16));
                    assertTrue(
                            Files.list(update)
                                    .noneMatch(p -> p.getFileName().toString().endsWith(".jar")),
                            "target must not exist before publish");
                };
        try (StagedJar staged =
                StagedJar.prepare(
                        update,
                        localJar,
                        URI.create("https://resources.example.com/download"),
                        sha256(jarBytes(16)),
                        waiting)) {
            // noop, prepare succeeded
        }
    }

    @Test
    void checksumIsRequired(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        assertThrows(
                Exception.class,
                () ->
                        StagedJar.prepare(
                                update,
                                localJar,
                                URI.create("https://resources.example.com/download"),
                                null,
                                serving(jarBytes(16))));
        assertThrows(
                Exception.class,
                () ->
                        StagedJar.prepare(
                                update,
                                localJar,
                                URI.create("https://resources.example.com/download"),
                                "nothex",
                                serving(jarBytes(16))));
    }

    @Test
    void mismatchedChecksumAborts(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        assertThrows(
                Exception.class,
                () ->
                        StagedJar.prepare(
                                update,
                                localJar,
                                URI.create("https://resources.example.com/download"),
                                SHA,
                                serving(jarBytes(16))));
        assertFalse(Files.exists(update.resolve("p-1.jar")));
        assertTrue(
                Files.list(update).noneMatch(p -> p.getFileName().toString().endsWith(".tmp")),
                "failed prepare must clean its temp file");
    }

    @Test
    void nonJarPayloadRejected(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        byte[] payload = new byte[32];
        IOException ex =
                assertThrows(
                        IOException.class,
                        () ->
                                StagedJar.prepare(
                                        update,
                                        localJar,
                                        URI.create("https://resources.example.com/download"),
                                        sha256(payload),
                                        serving(payload)));
        assertEquals("Downloaded file is not a JAR", ex.getMessage());
    }

    @Test
    void emptyArchiveRejected(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        byte[] payload = new byte[0];
        IOException ex =
                assertThrows(
                        IOException.class,
                        () ->
                                StagedJar.prepare(
                                        update,
                                        localJar,
                                        URI.create("https://resources.example.com/download"),
                                        sha256(payload),
                                        serving(payload)));
        assertEquals("Downloaded file is an empty archive", ex.getMessage());
    }

    @Test
    void archiveWithoutDescriptorRejected(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("only.bin"));
            zip.write(new byte[16]);
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] payload = bytes.toByteArray();
        IOException ex =
                assertThrows(
                        IOException.class,
                        () ->
                                StagedJar.prepare(
                                        update,
                                        localJar,
                                        URI.create("https://resources.example.com/download"),
                                        sha256(payload),
                                        serving(payload)));
        assertTrue(ex.getMessage().contains("plugin.yml"));
    }

    @Test
    void archiveWithManifestButNoDescriptorRejected(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            zip.write("Manifest-Version: 1.0\n\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] payload = bytes.toByteArray();
        IOException ex =
                assertThrows(
                        IOException.class,
                        () ->
                                StagedJar.prepare(
                                        update,
                                        localJar,
                                        URI.create("https://resources.example.com/download"),
                                        sha256(payload),
                                        serving(payload)));
        assertTrue(ex.getMessage().contains("plugin.yml"));
    }

    @Test
    void unsafeLocalNameRejected(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("bad:name.jar");
        byte[] payload = jarBytes(16);
        IOException ex =
                assertThrows(
                        IOException.class,
                        () ->
                                StagedJar.prepare(
                                        update,
                                        localJar,
                                        URI.create("https://resources.example.com/download"),
                                        sha256(payload),
                                        serving(payload)));
        assertTrue(ex.getMessage().contains("Unsafe"));
    }

    @Test
    void interruptedDownloadLeavesNothing(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        AtomicInteger attempts = new AtomicInteger();
        assertThrows(
                Exception.class,
                () ->
                        StagedJar.prepare(
                                update,
                                localJar,
                                URI.create("https://resources.example.com/download"),
                                SHA,
                                failing(attempts)));
        assertEquals(1, attempts.get());
        assertFalse(Files.exists(update.resolve("p-1.jar")));
        assertTrue(
                Files.list(update).noneMatch(p -> p.getFileName().toString().endsWith(".tmp")),
                "interrupted download must clean its temp file");
    }

    @Test
    void publishRefusesExistingTarget(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        byte[] original = jarBytes(32);
        Path target = update.resolve("p-1.jar");
        Files.write(target, original);

        Path localJar = tmp.resolve("p-1.jar");
        try (StagedJar staged =
                StagedJar.prepare(
                        update,
                        localJar,
                        URI.create("https://resources.example.com/download"),
                        sha256(jarBytes(64)),
                        serving(jarBytes(64)))) {
            assertThrows(IOException.class, staged::publish);
            assertArrayEquals(original, Files.readAllBytes(target));
        }
    }

    @Test
    void publishRefusesTargetCreatedAfterPrepare(@TempDir Path tmp) throws Exception {
        Path update = Files.createDirectories(tmp.resolve("update"));
        Path localJar = tmp.resolve("p-1.jar");
        try (StagedJar staged =
                StagedJar.prepare(
                        update,
                        localJar,
                        URI.create("https://resources.example.com/download"),
                        sha256(jarBytes(64)),
                        serving(jarBytes(64)))) {
            Files.write(update.resolve("p-1.jar"), new byte[] {1});
            assertThrows(IOException.class, staged::publish);
            assertArrayEquals(new byte[] {1}, Files.readAllBytes(update.resolve("p-1.jar")));
        }
    }
}
