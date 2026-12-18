package net.guizhanss.minecraft.guizhanlib.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import lombok.Getter;
import net.guizhanss.guizhanlib.minecraft.config.YamlConfig;
import net.guizhanss.minecraft.guizhanlib.config.migration.AbstractConfigMigrator;
import net.guizhanss.minecraft.guizhanlib.config.migration.UpdaterConfigMigrator;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

/** Store for {@code updater.yml}. */
@ParametersAreNonnullByDefault
public final class UpdaterConfigStore extends AbstractConfigStore {

    /** Policy switch being set. */
    public enum Switch {
        /** Controls automatic update checks. */
        ENABLED,
        /** Controls automatic update downloads. */
        DOWNLOAD
    }

    /**
     * Per-record policy.
     *
     * @param enabled whether automatic checks run for the record
     * @param download whether automatic downloads run for the record
     */
    public record Policy(boolean enabled, boolean download) {}

    /**
     * Immutable policy view. {@code records} holds legacy {@code projects} entries, which are
     * read-only fallbacks; {@code identities} holds identity-bound policy entries written by this
     * version.
     *
     * @param enabled global switch
     * @param download global download switch
     * @param records legacy per-record policies by literal key
     * @param identities identity-bound policies by escaped key
     */
    public record Snapshot(
            boolean enabled,
            boolean download,
            Map<String, Policy> records,
            Map<String, Policy> identities) {
        /**
         * Creates a policy view without identity-bound entries.
         *
         * @param enabled global check switch
         * @param download global download switch
         * @param records legacy per-record policies
         */
        public Snapshot(boolean enabled, boolean download, Map<String, Policy> records) {
            this(enabled, download, records, Map.of());
        }

        /**
         * Creates a policy view with defensive copies.
         *
         * @param enabled global check switch
         * @param download global download switch
         * @param records legacy per-record policies
         * @param identities identity-bound policies
         */
        public Snapshot {
            records = Map.copyOf(records);
            identities = Map.copyOf(identities);
        }
    }

    private final Plugin plugin;
    private final Path file;
    @Nullable private final YamlConfig config;

    /**
     * Returns the updater API base URL.
     *
     * @return the configured base URL
     */
    @Getter(onMethod_ = @Nonnull)
    private String updaterBaseUrl;

    /**
     * Returns the updater API token.
     *
     * @return the configured token
     */
    @Getter(onMethod_ = @Nonnull)
    private String updaterToken;

    /**
     * Indicates whether update results are filtered by Minecraft version.
     *
     * @return whether version filtering is enabled
     */
    @Getter private boolean updaterMcVersionFilter;

    @Nullable private volatile Snapshot snapshot;
    // set when a failed write could not be rolled back: the failed mutation may still sit in the
    // shared config object, so all further writes stay frozen rather than risk persisting it
    private boolean writeBroken;

    private UpdaterConfigStore(
            @Nonnull Plugin plugin,
            @Nonnull AbstractConfigMigrator migrator,
            @Nonnull AbstractConfigMigrator.Result status,
            @Nonnull Path file,
            @Nullable YamlConfig config,
            @Nullable ConfigurationSection values) {
        super(migrator, status);
        this.plugin = plugin;
        this.file = file;
        this.config = config;
        this.updaterBaseUrl = values == null ? "" : values.getString("api.base-url", "");
        this.updaterToken = values == null ? "" : values.getString("api.token", "");
        this.updaterMcVersionFilter =
                values == null || values.getBoolean("api.mc-version-filter", true);
    }

    /**
     * Opens the updater configuration, migrating it if necessary.
     *
     * @param plugin plugin providing the logger
     * @param updaterFile updater.yml path
     * @return the open store; use {@link #available()} and {@link #getMigrationStatus()} before use
     */
    @Nonnull
    public static UpdaterConfigStore open(Plugin plugin, Path updaterFile) {
        var migrator = new UpdaterConfigMigrator();
        var status = migrator.migrate(updaterFile, plugin.getLogger());
        if (status == AbstractConfigMigrator.Result.FAILED) {
            return new UpdaterConfigStore(plugin, migrator, status, updaterFile, null, null);
        }
        if (status == AbstractConfigMigrator.Result.READ_ONLY) {
            // newer schema: never construct YamlConfig, its reload() would rewrite the file
            try {
                var plain = new YamlConfiguration();
                plain.load(updaterFile.toFile());
                var store =
                        new UpdaterConfigStore(plugin, migrator, status, updaterFile, null, plain);
                store.snapshot = readSnapshot(plain);
                return store;
            } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
                plugin.getLogger()
                        .severe(
                                "Unable to load updater policy ("
                                        + ex.getClass().getSimpleName()
                                        + ")");
                return new UpdaterConfigStore(plugin, migrator, status, updaterFile, null, null);
            }
        }
        try {
            var config = new YamlConfig(plugin, "updater.yml");
            var store =
                    new UpdaterConfigStore(plugin, migrator, status, updaterFile, config, config);
            store.snapshot = readSnapshot(config);
            return store;
        } catch (RuntimeException ex) {
            plugin.getLogger()
                    .severe(
                            "Unable to initialize updater policy ("
                                    + ex.getClass().getSimpleName()
                                    + ")");
            return new UpdaterConfigStore(plugin, migrator, status, updaterFile, null, null);
        }
    }

    /**
     * Re-reads the policy from the file: the owned config reloads from disk, a read-only file is
     * read plainly, a denied store stays unavailable. The migration status is left unchanged, and a
     * failed read keeps the last good values. A frozen store is left alone entirely: its disk state
     * is unknown, and the underlying reload rewrites the file.
     */
    public synchronized void reload() {
        if (writeBroken) return;
        if (config != null) {
            try {
                config.reload();
                refresh(config);
            } catch (RuntimeException ex) {
                logFailure(Level.SEVERE, "Unable to load updater policy", ex);
            }
        } else if (getMigrationStatus() == AbstractConfigMigrator.Result.READ_ONLY) {
            // newer schema: never construct YamlConfig, its reload() would rewrite the file
            var plain = new YamlConfiguration();
            try {
                plain.load(file.toFile());
                refresh(plain);
            } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
                logFailure(Level.SEVERE, "Unable to load updater policy", ex);
            }
        }
    }

    /**
     * Assigns the read-out values only after the whole read has succeeded, so a failure keeps the
     * last good state.
     */
    private void refresh(@Nonnull ConfigurationSection values) {
        String baseUrl = values.getString("api.base-url", "");
        String token = values.getString("api.token", "");
        boolean mcVersionFilter = values.getBoolean("api.mc-version-filter", true);
        Snapshot snapshot = readSnapshot(values);
        this.updaterBaseUrl = baseUrl;
        this.updaterToken = token;
        this.updaterMcVersionFilter = mcVersionFilter;
        this.snapshot = snapshot;
    }

    /**
     * Indicates whether a policy snapshot is available.
     *
     * @return whether the store has a snapshot
     */
    public boolean available() {
        return snapshot != null;
    }

    /**
     * Returns the current immutable policy view.
     *
     * @return the snapshot, or null when unavailable
     */
    @Nullable public Snapshot snapshot() {
        return snapshot;
    }

    /**
     * Writes one policy switch.
     *
     * @param global true for a global switch; {@code recordKey} must be null
     * @param recordKey policy key when not global
     * @param setting which switch
     * @param value switch value
     * @return whether the write was persisted
     */
    @Nonnull
    public synchronized boolean set(
            boolean global, @Nullable String recordKey, @Nullable Switch setting, boolean value) {
        return set(global, recordKey, setting, value, null);
    }

    /**
     * Writes one policy switch, keeping the other effective value when the record section is new or
     * partially written.
     *
     * @param global true for a global switch; {@code recordKey} must be null
     * @param recordKey policy key when not global
     * @param setting which switch
     * @param value switch value
     * @param baseline effective policy used for a missing sibling leaf
     * @return whether the write was persisted
     */
    @Nonnull
    public synchronized boolean set(
            boolean global,
            @Nullable String recordKey,
            @Nullable Switch setting,
            boolean value,
            @Nullable Policy baseline) {
        if (config == null || writeBroken || setting == null || (!global && recordKey == null))
            return false;
        String leaf = setting == Switch.ENABLED ? "enabled" : "download";
        try {
            if (global) {
                config.set(leaf, value);
            } else {
                String base = "identities." + recordKey;
                boolean fallbackEnabled = baseline == null || baseline.enabled();
                boolean fallbackDownload = baseline != null && baseline.download();
                if (!config.contains(base + ".enabled")) {
                    config.set(
                            base + ".enabled", setting == Switch.ENABLED ? value : fallbackEnabled);
                }
                if (!config.contains(base + ".download")) {
                    config.set(
                            base + ".download",
                            setting == Switch.DOWNLOAD ? value : fallbackDownload);
                }
                config.set(base + "." + leaf, value);
            }
        } catch (RuntimeException ex) {
            freeze("policy switch", ex);
            return false;
        }
        return publish();
    }

    /**
     * Seeds {@code projects.<recordKey>} for a checkOnly registration: enabled with download off.
     * An existing record section is left untouched.
     *
     * @param recordKey policy key
     * @param originNote optional legacy origin comment (e.g. {@code owner/repo:branch})
     * @return whether the record is now known to the policy file
     */
    /**
     * Runs a decision against the current readable snapshot while holding the write lock, so a
     * policy switch cannot be saved between the policy check and its effect.
     *
     * @param action decision to run under the lock
     * @return decision result, or null when no readable snapshot is available
     */
    @Nullable public synchronized Boolean withSnapshot(
            @Nonnull java.util.function.Function<Snapshot, Boolean> action) {
        Snapshot current = snapshot;
        if (config == null || writeBroken || current == null) return null;
        return action.apply(current);
    }

    @Nonnull
    public synchronized boolean seedCheckOnly(String recordKey, @Nullable String originNote) {
        return seedCheckOnly(recordKey, java.util.List.of(), originNote);
    }

    /**
     * Seeds an identity-bound checkOnly entry unless the identity or one of its legacy keys already
     * has an entry, so seeding never masks an administrator's legacy decision.
     *
     * @param recordKey identity-bound policy key
     * @param legacyKeys legacy literal keys owned by this registration
     * @param originNote optional legacy origin comment (e.g. {@code owner/repo:branch})
     * @return whether the record is now known to the policy file
     */
    @Nonnull
    public synchronized boolean seedCheckOnly(
            String recordKey, java.util.List<String> legacyKeys, @Nullable String originNote) {
        if (config == null || writeBroken) return false;
        if (config.isConfigurationSection("identities." + recordKey)) return true;
        for (String legacy : legacyKeys) {
            if (config.isConfigurationSection("projects." + legacy)) return true;
        }
        try {
            config.set("identities." + recordKey + ".enabled", true);
            config.set("identities." + recordKey + ".download", false);
            if (originNote != null) {
                config.setComment("identities." + recordKey, "from builds " + originNote);
            }
        } catch (RuntimeException ex) {
            freeze("checkOnly seed", ex);
            return false;
        }
        return publish();
    }

    @SuppressWarnings("NullAway") // callers check config != null before publishing
    private boolean publish() {
        Snapshot next;
        try {
            // serialize first: a bad in-memory value fails here without touching the disk
            String contents = config.saveToString();
            next = readSnapshot(config);
            write(contents);
        } catch (IOException | RuntimeException ex) {
            logFailure(Level.SEVERE, "Unable to save updater policy", ex);
            restoreAfterFailedWrite();
            return false;
        }
        snapshot = next;
        return true;
    }

    // an in-memory mutation failed midway, so the config object may hold a partial change that a
    // later successful write would persist: freeze all writes and drop the readable state
    private void freeze(@Nonnull String what, @Nonnull RuntimeException ex) {
        writeBroken = true;
        snapshot = null;
        logFailure(Level.SEVERE, "Unable to update updater policy: " + what, ex);
    }

    // A failed publish leaves the file untouched (the atomic replace happens last), so re-reading
    // the disk reverts the in-memory mutation. The read is done plainly because the library reload
    // swallows read failures and then saves the object back, which could persist the dirty state.
    @SuppressWarnings("NullAway") // reached only from publish(), which checked config != null
    private void restoreAfterFailedWrite() {
        YamlConfiguration disk = new YamlConfiguration();
        try {
            String contents = Files.readString(file, StandardCharsets.UTF_8);
            disk.loadFromString(contents);
            for (String key : config.getKeys(true)) {
                if (!disk.contains(key)) config.set(key, null);
            }
            for (String key : disk.getKeys(true)) {
                config.set(key, disk.get(key));
            }
            refresh(config);
        } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
            logFailure(Level.SEVERE, "Unable to restore updater policy after a failed write", ex);
            writeBroken = true;
            snapshot = null;
        }
    }

    // YAML parser diagnostics can echo the offending source line, including an api.token value
    private void logFailure(Level level, String message, Throwable ex) {
        plugin.getLogger().log(level, message + " (" + ex.getClass().getSimpleName() + ")");
    }

    private void write(@Nonnull String contents) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        Path temp = Files.createTempFile(parent, "updater-", ".tmp");
        try {
            Files.writeString(temp, contents, StandardCharsets.UTF_8);
            Files.move(
                    temp,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException | RuntimeException cleanup) {
                plugin.getLogger()
                        .log(
                                Level.WARNING,
                                "Failed to remove updater config temp file ("
                                        + cleanup.getClass().getSimpleName()
                                        + ")");
            }
        }
    }

    private static Snapshot readSnapshot(@Nonnull ConfigurationSection source) {
        Map<String, Policy> records = readRecords(source, "projects");
        Map<String, Policy> identities = readRecords(source, "identities");
        return new Snapshot(
                bool(source, "enabled", true), bool(source, "download", true), records, identities);
    }

    private static Map<String, Policy> readRecords(
            @Nonnull ConfigurationSection source, @Nonnull String sectionName) {
        Map<String, Policy> records = new LinkedHashMap<>();
        Object raw = source.get(sectionName);
        if (raw instanceof ConfigurationSection sections) {
            for (String key : sections.getKeys(false)) {
                Object value = sections.get(key);
                if (value instanceof ConfigurationSection record) {
                    // a missing per-record download leaf never grants download permission
                    records.put(
                            key,
                            new Policy(
                                    bool(record, "enabled", true),
                                    bool(record, "download", false)));
                }
            }
        } else if (raw != null) {
            throw new IllegalArgumentException("Invalid policy section");
        }
        return records;
    }

    private static boolean bool(
            @Nonnull ConfigurationSection source, @Nonnull String key, boolean missing) {
        Object value = source.get(key);
        if (value == null) return missing;
        if (value instanceof Boolean b) return b;
        throw new IllegalArgumentException("Invalid policy type: " + key);
    }
}
