package net.guizhanss.minecraft.guizhanlib.config;

import java.io.IOException;
import java.nio.file.Path;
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
            @Nullable YamlConfig config,
            boolean debugEnabled,
            @Nonnull String language,
            boolean selfUpdateEnabled,
            boolean selfUpdateDownload) {
        super(migrator, status);
        this.file = file;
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
        YamlConfiguration source;
        if (status == AbstractConfigMigrator.Result.OK) {
            source = new YamlConfig(plugin, "config.yml");
        } else {
            // never own a file the migrator did not bring to the current schema
            var plain = new YamlConfiguration();
            try {
                plain.load(file.toFile());
            } catch (IOException | InvalidConfigurationException | RuntimeException ignored) {
            }
            source = plain;
        }
        boolean debugEnabled = source.getBoolean("debug", false);
        String language = source.getString("lang", "en");
        boolean selfUpdateEnabled = source.getBoolean("auto-update.enabled", true);
        boolean selfUpdateDownload = source.getBoolean("auto-update.download", true);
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
        if (config != null) {
            config.reload();
            source = config;
        } else {
            // never own a file the migrator did not bring to the current schema
            var plain = new YamlConfiguration();
            try {
                plain.load(file.toFile());
            } catch (IOException | InvalidConfigurationException | RuntimeException ignored) {
            }
            source = plain;
        }
        debugEnabled = source.getBoolean("debug", false);
        language = source.getString("lang", "en");
        selfUpdateEnabled = source.getBoolean("auto-update.enabled", true);
        selfUpdateDownload = source.getBoolean("auto-update.download", true);
    }
}
