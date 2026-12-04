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
     * Immutable policy view.
     *
     * @param enabled global switch
     * @param download global download switch
     * @param records per-record policies by policy key
     */
    public record Snapshot(boolean enabled, boolean download, Map<String, Policy> records) {
        /**
         * Creates a policy view with a defensive copy of the records.
         *
         * @param enabled global check switch
         * @param download global download switch
         * @param records per-record policies
         */
        public Snapshot {
            records = Map.copyOf(records);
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
                plugin.getLogger().log(Level.SEVERE, "Unable to load updater policy", ex);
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
            plugin.getLogger().log(Level.SEVERE, "Unable to initialize updater policy", ex);
            return new UpdaterConfigStore(plugin, migrator, status, updaterFile, null, null);
        }
    }

    /**
     * Re-reads the policy from the file: the owned config reloads from disk, a read-only file is
     * read plainly, a denied store stays unavailable. The migration status is left unchanged, and a
     * failed read keeps the last good values.
     */
    public synchronized void reload() {
        if (config != null) {
            try {
                config.reload();
                refresh(config);
            } catch (RuntimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Unable to load updater policy", ex);
            }
        } else if (getMigrationStatus() == AbstractConfigMigrator.Result.READ_ONLY) {
            // newer schema: never construct YamlConfig, its reload() would rewrite the file
            var plain = new YamlConfiguration();
            try {
                plain.load(file.toFile());
                refresh(plain);
            } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Unable to load updater policy", ex);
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
        if (config == null || setting == null || (!global && recordKey == null)) return false;
        String leaf = setting == Switch.ENABLED ? "enabled" : "download";
        config.set(global ? leaf : "projects." + recordKey + "." + leaf, value);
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
    @Nonnull
    public synchronized boolean seedCheckOnly(String recordKey, @Nullable String originNote) {
        if (config == null) return false;
        if (config.isConfigurationSection("projects." + recordKey)) return true;
        config.set("projects." + recordKey + ".enabled", true);
        config.set("projects." + recordKey + ".download", false);
        if (originNote != null) {
            config.setComment("projects." + recordKey, "from builds " + originNote);
        }
        return publish();
    }

    /**
     * Persists the resolution of a legacy builds record: transfers its policy entry to the resolved
     * slug key and annotates it with the origin coordinates; a record with no existing entry is
     * materialized with the runtime default policy. An existing slug entry is never rewritten.
     *
     * @param buildsKey legacy record key
     * @param slugKey resolved slug policy key
     * @param originNote legacy origin comment (e.g. {@code owner/repo:branch})
     * @return whether the policy file now reflects the mapping
     */
    @Nonnull
    public synchronized boolean applyMapping(String buildsKey, String slugKey, String originNote) {
        if (config == null) return false;
        if (config.isConfigurationSection("projects." + slugKey)) return true;
        ConfigurationSection from = config.getConfigurationSection("projects." + buildsKey);
        if (from != null) {
            config.set("projects." + slugKey + ".enabled", bool(from, "enabled"));
            config.set("projects." + slugKey + ".download", bool(from, "download"));
            config.set("projects." + buildsKey, null);
        } else {
            // freshly registered record: materialize the runtime default policy so admins can
            // see and switch it
            config.set("projects." + slugKey + ".enabled", true);
            config.set("projects." + slugKey + ".download", true);
        }
        config.setComment("projects." + slugKey, "from builds " + originNote);
        return publish();
    }

    private boolean publish() {
        try {
            String contents = config.saveToString();
            write(contents);
            snapshot = readSnapshot(config);
            return true;
        } catch (IOException | RuntimeException ex) {
            return false;
        }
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
            Files.deleteIfExists(temp);
        }
    }

    private static Snapshot readSnapshot(@Nonnull ConfigurationSection source) {
        Map<String, Policy> records = new LinkedHashMap<>();
        Object raw = source.get("projects");
        if (raw instanceof ConfigurationSection projects) {
            for (String key : projects.getKeys(false)) {
                Object value = projects.get(key);
                if (value instanceof ConfigurationSection record) {
                    records.put(key, new Policy(bool(record, "enabled"), bool(record, "download")));
                }
            }
        } else if (raw != null) {
            throw new IllegalArgumentException("Invalid policy section");
        }
        return new Snapshot(bool(source, "enabled"), bool(source, "download"), records);
    }

    private static boolean bool(@Nonnull ConfigurationSection source, @Nonnull String key) {
        Object value = source.get(key);
        if (value == null) return true;
        if (value instanceof Boolean b) return b;
        throw new IllegalArgumentException("Invalid policy type: " + key);
    }
}
