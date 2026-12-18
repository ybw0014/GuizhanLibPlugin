package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Downloads a candidate jar into a hidden temp file inside the update directory, verifies it, and
 * publishes it under the local plugin jar's name.
 *
 * <p>Publishing is a hardlink creation, which is atomic and refuses to overwrite an existing
 * target; when the filesystem does not support hardlinks this fails closed (no direct-write
 * fallback). The temp file never has a {@code .jar} suffix, so a crash cannot leave a half-written
 * plugin for the server to load.
 */
public final class StagedJar implements AutoCloseable {

    /** Fetches the remote candidate into the given destination file. */
    public interface Downloader {
        /**
         * Fetches a candidate into the staging file.
         *
         * @param url candidate URL
         * @param destination staging file
         * @throws Exception if the download fails
         */
        void download(@Nonnull URI url, @Nonnull Path destination) throws Exception;
    }

    private static final byte[] ZIP_MAGIC = {'P', 'K', 3, 4};
    private static final Logger LOGGER = Logger.getLogger(StagedJar.class.getName());

    private final Path temp;
    private final Path target;
    private boolean published;

    private StagedJar(@Nonnull Path temp, @Nonnull Path target) {
        this.temp = temp;
        this.target = target;
    }

    /**
     * Downloads and verifies the candidate. The update folder is the staging area, so the temp file
     * shares its filesystem and hardlink publication is possible.
     *
     * @param updateDir the server's update folder
     * @param pluginJar the local plugin jar; only its file name becomes the target name
     * @param downloadUrl the stable download URL for the candidate
     * @param sha256 the candidate's checksum; required, missing or mismatched aborts
     * @param downloader the candidate fetcher
     * @return verified candidate ready for publication
     * @throws Exception if download or verification fails
     */
    @Nonnull
    @SuppressWarnings("NullAway") // validSha256() above rejected a null or malformed checksum
    public static StagedJar prepare(
            @Nonnull Path updateDir,
            @Nonnull Path pluginJar,
            @Nonnull URI downloadUrl,
            @Nullable String sha256,
            @Nonnull Downloader downloader)
            throws Exception {
        String targetName = pluginJar.getFileName().toString();
        if (!safeBasename(targetName) || !targetName.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            throw new IOException("Unsafe or non-JAR local plugin file name");
        }
        if (!validSha256(sha256)) {
            throw new IOException("Candidate checksum missing or invalid; refusing to download");
        }
        Files.createDirectories(updateDir);
        Path target = updateDir.resolve(targetName);
        // same-directory temp shares the update folder's filesystem and is not a loadable jar
        Path temp = Files.createTempFile(updateDir, ".guizhan-update-", ".tmp");
        boolean done = false;
        try {
            downloader.download(downloadUrl, temp);
            verifyJar(temp);
            verifyChecksum(temp, sha256);
            done = true;
        } finally {
            if (!done) {
                deleteQuietly(temp, "failed staging file");
            }
        }
        return new StagedJar(temp, target);
    }

    /**
     * Publishes the verified candidate under the local plugin jar's name. Fails when the target
     * already exists or the filesystem does not support hardlinks; the original target is never
     * modified.
     *
     * @return published update path
     * @throws IOException if publication fails
     */
    @Nonnull
    public Path publish() throws IOException {
        try {
            Files.createLink(target, temp);
        } catch (FileAlreadyExistsException ex) {
            throw new IOException("Update target already exists: " + target.getFileName(), ex);
        }
        published = true;
        return target;
    }

    /**
     * Removes an unpublished staging file.
     *
     * @throws IOException if cleanup fails
     */
    @Override
    public void close() throws IOException {
        if (!published) {
            Files.deleteIfExists(temp);
            return;
        }
        // publication already succeeded; a failed cleanup must not turn into a failure report,
        // the staged file only stays as a non-jar-named leftover the server cannot load
        deleteQuietly(temp, "staged file after publication");
    }

    // A jar-zip starts with the local file header magic and must parse as an archive with a
    // Bukkit/Paper plugin descriptor; the magic alone would accept any file that starts like a zip
    private static void verifyJar(@Nonnull Path file) throws IOException {
        if (Files.size(file) == 0) throw new IOException("Downloaded file is an empty archive");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] magic = new byte[ZIP_MAGIC.length];
            if (input.readNBytes(magic, 0, magic.length) != magic.length
                    || !Arrays.equals(magic, ZIP_MAGIC)) {
                throw new IOException("Downloaded file is not a JAR");
            }
        }
        try (ZipFile zip = new ZipFile(file.toFile())) {
            if (zip.size() == 0) {
                throw new IOException("Downloaded file is an empty archive");
            }
            if (!isFileEntry(zip, "plugin.yml") && !isFileEntry(zip, "paper-plugin.yml")) {
                throw new IOException("Downloaded file has no plugin.yml or paper-plugin.yml");
            }
        } catch (ZipException ex) {
            throw new IOException("Downloaded file is not a valid JAR archive", ex);
        }
    }

    // getEntry can match a directory entry by its exact name; only a real file is a descriptor
    private static boolean isFileEntry(@Nonnull ZipFile zip, @Nonnull String name) {
        var entry = zip.getEntry(name);
        return entry != null && !entry.isDirectory();
    }

    private static void verifyChecksum(@Nonnull Path file, @Nonnull String checksum)
            throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        if (!MessageDigest.isEqual(digest.digest(), HexFormat.of().parseHex(checksum))) {
            throw new IOException("SHA-256 checksum mismatch");
        }
    }

    static boolean safeBasename(@Nullable String name) {
        return name != null
                && !name.isBlank()
                && !name.equals(".")
                && !name.equals("..")
                && !name.contains("/")
                && !name.contains("\\")
                && !name.contains(":")
                && name.indexOf('\0') < 0;
    }

    private static boolean validSha256(@Nullable String checksum) {
        return checksum != null && checksum.matches("[0-9a-fA-F]{64}");
    }

    private static void deleteQuietly(@Nonnull Path file, @Nonnull String what) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ex) {
            LOGGER.log(Level.WARNING, "Could not delete " + what + ": " + file, ex);
        }
    }
}
