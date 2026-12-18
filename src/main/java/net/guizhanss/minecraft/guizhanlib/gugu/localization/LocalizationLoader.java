package net.guizhanss.minecraft.guizhanlib.gugu.localization;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;

/**
 * 本地化文件加载器
 *
 * @author ybw0014
 */
@ParametersAreNonnullByDefault
final class LocalizationLoader {

    private static final Gson GSON = new Gson();
    // @formatter:off
    private static final Type LANG_TYPE = new TypeToken<Map<String, String>>() {}.getType();
    // @formatter:on
    private static final HttpClient HTTP_CLIENT =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    /**
     * The 15s HTTP timeout only bounds the response headers, so a body deadline is enforced too.
     */
    private static final Duration DEADLINE = Duration.ofSeconds(15);

    /** A language file is well under 1 MiB; the cap stops a runaway body from filling the disk. */
    private static final long MAX_LANGUAGE_FILE_BYTES = 4 * 1024 * 1024;

    private final Map<String, String> lang = new HashMap<>();
    private final Logger logger;
    private final String fullVersion;
    private final File localeFile;
    private final Object publishLock = new Object();
    // set once the download deadline passed: a late worker must not publish over the fallback
    private final AtomicBoolean abandoned = new AtomicBoolean();

    public LocalizationLoader(Logger logger, String fullVersion, File dataFolder) {
        this.logger = logger;
        this.fullVersion = fullVersion;

        // create minecraft-lang folder if not exists
        File langFolder = new File(dataFolder, "minecraft-lang");
        if (!langFolder.exists()) {
            boolean created = langFolder.mkdirs();
            if (!created && !langFolder.exists()) {
                logger.log(Level.WARNING, () -> "无法创建目录: " + langFolder.getAbsolutePath());
            }
        }

        localeFile = new File(dataFolder, "minecraft-lang/" + fullVersion + ".json");

        prepareFile();
        if (!loadFile() && localeFile.exists()) {
            logger.log(Level.WARNING, "本地化缓存文件无法解析，将删除后重建");
            try {
                Files.deleteIfExists(localeFile.toPath());
            } catch (IOException ex) {
                logger.log(Level.SEVERE, "无法删除损坏的本地化缓存文件", ex);
                return;
            }
            prepareBackupFile();
            loadFile();
        }
    }

    Map<String, String> getResult() {
        return Collections.unmodifiableMap(lang);
    }

    private void prepareFile() {
        logger.log(Level.INFO, () -> "开始加载 Minecraft 本地化文件");
        logger.log(Level.INFO, () -> "当前版本: " + fullVersion);

        final String remoteUrl =
                "https://cdn.jsdelivr.net/gh/InventivetalentDev/minecraft-assets@"
                        + fullVersion
                        + "/assets/minecraft/lang/zh_cn.json";

        try {
            if (!localeFile.exists()) {
                logger.log(Level.INFO, () -> "当前版本的本地化文件不存在，正在尝试下载（15秒未完成下载则超时）");
                downloadRemote(remoteUrl);
                logger.log(Level.INFO, () -> "已下载当前版本的本地化文件");
            }
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            logger.log(Level.SEVERE, "加载 Minecraft 本地化资源时发生错误，尝试备用方案", e);
            logger.log(Level.INFO, () -> "你可以手动下载本地化文件并放置到指定位置，以供插件下次加载时直接使用。");
            logger.log(Level.INFO, () -> "下载链接: " + remoteUrl);
            logger.log(Level.INFO, () -> "放置位置: " + localeFile.getAbsolutePath());
            prepareBackupFile();
        }
    }

    private void prepareBackupFile() {
        logger.log(Level.INFO, "开始加载本地备用 Minecraft 本地化文件（可能不是当前版本最新）");
        boolean loaded = false;
        try {
            final String[] versionParts = fullVersion.split("\\.");
            int majorVersion = Integer.parseInt(versionParts[0]);
            int minorVersion = versionParts.length > 1 ? Integer.parseInt(versionParts[1]) : 0;

            // 年份版本
            if (majorVersion >= 26) {
                int mcYear = majorVersion;
                int startMinor = Math.max(minorVersion, 1);

                outer:
                while (mcYear >= 26) {
                    for (int m = startMinor; m >= 1; m--) {
                        if (writeBackupResource(mcYear + "." + m)) {
                            loaded = true;
                            break outer;
                        }
                    }
                    startMinor = 3;
                    mcYear--;
                }
            }

            // 旧格式版本 (1.x)
            if (!loaded) {
                int mcVersion = (majorVersion == 1) ? minorVersion : 21;
                while (mcVersion >= 18) {
                    if (writeBackupResource("1." + mcVersion)) {
                        loaded = true;
                        break;
                    }
                    mcVersion--;
                }
            }

            if (!loaded) {
                logger.log(Level.WARNING, "未找到可用的备用本地化文件");
            }
        } catch (Exception e) {
            logger.log(Level.SEVERE, "加载本地备用 Minecraft 本地化资源失败", e);
        }
    }

    /** Writes one backup resource by version; false means it is missing or failed to write. */
    private boolean writeBackupResource(String versionToTry) {
        final String filename = "/minecraft-lang/" + versionToTry + "/zh_cn.json";
        try (InputStream input = LocalizationLoader.class.getResourceAsStream(filename)) {
            if (input == null) return false;
            writeAtomically(input, MAX_LANGUAGE_FILE_BYTES, false, null);
            logger.log(Level.INFO, "已加载备用本地化文件: " + versionToTry);
            return true;
        } catch (IOException ex) {
            // a failed write must not stop the search for an older backup version
            logger.log(Level.WARNING, "备用本地化文件 " + versionToTry + " 写入失败，继续尝试更旧版本", ex);
            return false;
        }
    }

    /**
     * Fetches the language file on a worker thread with a hard deadline: without it a stalled
     * response body hangs startup beyond what {@link HttpRequest#timeout} can bound.
     */
    private void downloadRemote(String remoteUrl) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<InputStream> bodyRef = new AtomicReference<>();
        AtomicBoolean published = new AtomicBoolean();
        Thread worker =
                new Thread(
                        () -> {
                            try {
                                HttpRequest request =
                                        HttpRequest.newBuilder()
                                                .uri(URI.create(remoteUrl))
                                                .GET()
                                                .timeout(DEADLINE)
                                                .build();
                                HttpResponse<InputStream> response =
                                        HTTP_CLIENT.send(
                                                request, HttpResponse.BodyHandlers.ofInputStream());
                                InputStream responseBody = response.body();
                                bodyRef.set(responseBody);
                                int status = response.statusCode();
                                try {
                                    if (status < 200 || status >= 300) {
                                        try (InputStream ignored = responseBody) {
                                        } catch (IOException closeFailure) {
                                            logger.log(
                                                    Level.FINE,
                                                    "关闭本地化响应失败 ("
                                                            + closeFailure
                                                                    .getClass()
                                                                    .getSimpleName()
                                                            + ")");
                                        }
                                        throw new IOException("HTTP status " + status);
                                    }
                                    try (InputStream body = responseBody) {
                                        writeAtomically(
                                                body, MAX_LANGUAGE_FILE_BYTES, true, published);
                                    }
                                } finally {
                                    bodyRef.compareAndSet(responseBody, null);
                                }
                            } catch (Throwable t) {
                                if (abandoned.get()) {
                                    // the deadline already abandoned this download
                                    logger.log(
                                            t instanceof Error ? Level.WARNING : Level.FINE,
                                            "迟到的本地化下载结果 (" + t.getClass().getSimpleName() + ")");
                                } else {
                                    failure.set(t);
                                }
                            }
                        },
                        "guizhanlib-lang-download");
        worker.setDaemon(true);
        worker.start();
        try {
            worker.join(DEADLINE.toMillis());
        } catch (InterruptedException ex) {
            if (abandon(worker, bodyRef, published)) {
                Thread.currentThread().interrupt();
                return;
            }
            throw ex;
        }
        if (worker.isAlive()) {
            if (abandon(worker, bodyRef, published)) return;
            throw new IOException("下载超时");
        }
        Throwable t = failure.get();
        if (t == null) return;
        // an Error is a broken VM/classpath: report it instead of degrading to a backup file
        if (t instanceof Error err) throw err;
        if (t instanceof Exception ex) throw ex;
        throw new IOException(t);
    }

    private boolean abandon(
            Thread worker, AtomicReference<InputStream> bodyRef, AtomicBoolean published) {
        boolean done;
        synchronized (publishLock) {
            abandoned.set(true);
            done = published.get();
        }
        worker.interrupt();
        InputStream body = bodyRef.getAndSet(null);
        if (body != null) {
            Thread closer =
                    new Thread(
                            () -> {
                                try {
                                    body.close();
                                } catch (Throwable ex) {
                                    logger.log(
                                            ex instanceof Error ? Level.WARNING : Level.FINE,
                                            "关闭被放弃的本地化响应失败 ("
                                                    + ex.getClass().getSimpleName()
                                                    + ")");
                                }
                            },
                            "guizhanlib-lang-close");
            closer.setDaemon(true);
            closer.start();
        }
        return done;
    }

    /**
     * Writes the stream to a unique staged temp file and atomically moves it into place: a crash
     * mid-write can never leave a truncated cache, and concurrent writers (an abandoned timed-out
     * download and the backup path) cannot tear each other's files.
     */
    private boolean writeAtomically(
            InputStream inputStream,
            long maxBytes,
            boolean validateJson,
            @Nullable AtomicBoolean published)
            throws IOException {
        File parent = localeFile.getParentFile();
        if (parent != null && !parent.exists()) {
            boolean created = parent.mkdirs();
            if (!created && !parent.exists()) {
                logger.log(Level.WARNING, () -> "无法创建本地化文件父目录: " + parent.getAbsolutePath());
            }
        }

        File temp = File.createTempFile(localeFile.getName() + "-", ".tmp", parent);
        try {
            try (InputStream in = inputStream;
                    FileOutputStream output = new FileOutputStream(temp)) {
                byte[] buffer = new byte[8192];
                long total = 0;
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (validateJson && abandoned.get()) throw new IOException("下载已放弃");
                    total += count;
                    if (total > maxBytes) {
                        throw new IOException("本地化文件超过大小上限");
                    }
                    output.write(buffer, 0, count);
                }
            }
            if (validateJson) {
                validateLanguageFile(temp);
            }
            synchronized (publishLock) {
                if (validateJson && abandoned.get()) return false;
                Files.move(
                        temp.toPath(),
                        localeFile.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                if (validateJson && published != null) published.set(true);
                return true;
            }
        } finally {
            try {
                Files.deleteIfExists(temp.toPath());
            } catch (IOException ex) {
                // a leftover unique temp is inert; log without masking the primary failure
                logger.log(Level.WARNING, "无法删除本地化临时文件: " + temp, ex);
            }
        }
    }

    private void validateLanguageFile(File temp) throws IOException {
        if (abandoned.get()) throw new IOException("下载已放弃");
        try (BufferedReader reader =
                Files.newBufferedReader(temp.toPath(), StandardCharsets.UTF_8)) {
            Map<String, String> parsed = GSON.fromJson(reader, LANG_TYPE);
            if (abandoned.get()) throw new IOException("下载已放弃");
            if (parsed == null) {
                throw new IOException("本地化文件为空");
            }
        } catch (RuntimeException ex) {
            throw new IOException("本地化文件不是有效的语言映射 JSON", ex);
        }
    }

    private boolean loadFile() {
        try (BufferedReader reader =
                Files.newBufferedReader(localeFile.toPath(), StandardCharsets.UTF_8)) {
            Map<String, String> parsed = GSON.fromJson(reader, LANG_TYPE);
            if (parsed == null) {
                throw new IOException("本地化文件为空");
            }
            lang.clear();
            lang.putAll(parsed);
            logger.log(Level.INFO, "加载成功");
            return true;
        } catch (Exception ex) {
            logger.log(Level.SEVERE, "加载 Minecraft 本地化文件时发生错误", ex);
            return false;
        }
    }
}
