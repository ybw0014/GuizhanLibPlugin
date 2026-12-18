package net.guizhanss.minecraft.guizhanlib.config;

import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import lombok.Getter;
import net.guizhanss.guizhanlib.minecraft.config.YamlConfig;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.config.migration.AbstractConfigMigrator;
import net.guizhanss.minecraft.guizhanlib.config.migration.MainConfigMigrator;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Store for {@code config.yml}.
 *
 * @author ybw0014
 */
@ParametersAreNonnullByDefault
public final class MainConfigStore extends AbstractConfigStore {

    private final Path file;
    private final Logger logger;
    @Nullable private final YamlConfig config;

    /**
     * Whether debug logging is enabled.
     *
     * @return whether debug logging is enabled
     */
    @Getter private boolean debugEnabled;

    /**
     * The configured language.
     *
     * @return the configured language
     */
    @Getter(onMethod_ = @Nonnull)
    private String language;

    /**
     * Whether automatic updates are enabled.
     *
     * @return whether automatic updates are enabled
     */
    @Getter private boolean selfUpdateEnabled;

    /**
     * Whether automatic updates are downloaded.
     *
     * @return whether automatic updates are downloaded
     */
    @Getter private boolean selfUpdateDownload;

    private MainConfigStore(
            @Nonnull MainConfigMigrator migrator,
            @Nonnull AbstractConfigMigrator.Result status,
            @Nonnull Path file,
            @Nonnull Logger logger,
            @Nullable YamlConfig config,
            boolean debugEnabled,
            @Nonnull String language,
            boolean selfUpdateEnabled,
            boolean selfUpdateDownload) {
        super(migrator, status);
        this.file = file;
        this.logger = logger;
        this.config = config;
        this.debugEnabled = debugEnabled;
        this.language = language;
        this.selfUpdateEnabled = selfUpdateEnabled;
        this.selfUpdateDownload = selfUpdateDownload;
    }

    /**
     * Opens the store: the schema migration runs first (logged by the migrator), then the switches
     * are read; only a file at the current schema is owned by the library config, otherwise it is
     * read plainly and never written.
     *
     * @param plugin the plugin whose configuration is opened
     * @return the opened configuration store
     */
    @Nonnull
    public static MainConfigStore open(GuizhanLib plugin) {
        var migrator = new MainConfigMigrator();
        var file = plugin.getDataFolder().toPath().resolve("config.yml");
        var status = migrator.migrate(file, plugin.getLogger());
        return open(plugin, migrator, status, file);
    }

    /**
     * Opens the store using an already completed migration, avoiding a second migration pass.
     *
     * @param plugin the plugin whose configuration is opened
     * @param status the migration outcome decided during {@code load()}
     * @return the opened configuration store
     */
    @Nonnull
    public static MainConfigStore open(
            GuizhanLib plugin, @Nonnull AbstractConfigMigrator.Result status) {
        var file = plugin.getDataFolder().toPath().resolve("config.yml");
        return open(plugin, new MainConfigMigrator(), status, file);
    }

    @Nonnull
    private static MainConfigStore open(
            @Nonnull GuizhanLib plugin,
            @Nonnull MainConfigMigrator migrator,
            @Nonnull AbstractConfigMigrator.Result status,
            @Nonnull Path file) {
        YamlConfiguration source;
        boolean readFailed = false;
        if (status == AbstractConfigMigrator.Result.OK) {
            source = new YamlConfig(plugin, "config.yml");
        } else {
            // never own a file the migrator did not bring to the current schema
            var plain = new YamlConfiguration();
            try {
                plain.load(file.toFile());
            } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
                readFailed = true;
                plugin.getLogger()
                        .log(
                                Level.SEVERE,
                                "Unable to load main configuration; using safe defaults",
                                ex);
            }
            source = plain;
        }
        boolean migrationFailed = status == AbstractConfigMigrator.Result.FAILED;
        if (migrationFailed) {
            plugin.getLogger()
                    .warning(
                            "Self update is disabled because main configuration migration failed.");
        }
        boolean debugEnabled = source.getBoolean("debug", false);
        String language = source.getString("lang", "en");
        boolean selfUpdateEnabled =
                readFailed || migrationFailed
                        ? false
                        : source.getBoolean("auto-update.enabled", true);
        boolean selfUpdateDownload =
                readFailed || migrationFailed
                        ? false
                        : source.getBoolean("auto-update.download", true);
        if (debugEnabled) {
            plugin.getLogger().info("Debug mode is enabled.");
            plugin.getLogger()
                    .info(
                            "Self update is "
                                    + (selfUpdateEnabled ? "enabled" : "disabled")
                                    + ", download "
                                    + (selfUpdateDownload ? "enabled" : "disabled")
                                    + ".");
        }
        return new MainConfigStore(
                migrator,
                status,
                file,
                plugin.getLogger(),
                source instanceof YamlConfig owned ? owned : null,
                debugEnabled,
                language,
                selfUpdateEnabled,
                selfUpdateDownload);
    }

    /**
     * Re-reads the switches from the file: the owned config reloads from disk, an unowned file is
     * read plainly. The migration status is left unchanged.
     */
    public synchronized void reload() {
        YamlConfiguration source;
        boolean readFailed = false;
        if (config != null) {
            try {
                config.reload();
                source = config;
            } catch (RuntimeException ex) {
                readFailed = true;
                logger.log(Level.SEVERE, "Unable to reload main configuration", ex);
                source = config;
            }
        } else {
            // never own a file the migrator did not bring to the current schema
            var plain = new YamlConfiguration();
            try {
                plain.load(file.toFile());
            } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
                readFailed = true;
                logger.log(Level.SEVERE, "Unable to reload main configuration", ex);
            }
            source = plain;
        }
        boolean migrationFailed = getMigrationStatus() == AbstractConfigMigrator.Result.FAILED;
        debugEnabled = !readFailed && source.getBoolean("debug", false);
        language = readFailed ? "en" : source.getString("lang", "en");
        selfUpdateEnabled =
                !readFailed && !migrationFailed && source.getBoolean("auto-update.enabled", true);
        selfUpdateDownload =
                !readFailed && !migrationFailed && source.getBoolean("auto-update.download", true);
    }
}
