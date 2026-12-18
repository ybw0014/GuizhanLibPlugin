package net.guizhanss.minecraft.guizhanlib.config.migration;

import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Migrates {@code updater.yml}. */
public final class UpdaterConfigMigrator extends AbstractConfigMigrator {

    /** Current updater.yml schema version. */
    public static final int SCHEMA_VERSION = 2;

    /** Creates a migrator for the current updater configuration schema. */
    public UpdaterConfigMigrator() {
        addMigration(1, SCHEMA_VERSION, b -> b.custom(this::migrateLegacyLayout));
    }

    @Override
    protected int currentVersion() {
        return SCHEMA_VERSION;
    }

    @Override
    protected Result migrateMissing(@Nonnull Path file, @Nullable Logger logger) {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.set("enabled", true);
            config.set("download", true);
            config.set("schema-version", SCHEMA_VERSION);
            save(file, config, logger);
            return Result.OK;
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to create updater config", ex);
        }
    }

    private void migrateLegacyLayout(YamlConfiguration updater) {
        Object enabled = updater.get("enable");
        updater.set("enabled", enabled instanceof Boolean ? enabled : true);
        migrateRecords(updater, updater.getConfigurationSection("v2"), "");
        updater.set("enable", null);
        updater.set("v2", null);
    }

    private static void migrateRecords(
            YamlConfiguration updater, ConfigurationSection section, String prefix) {
        if (section == null) return;
        for (String part : section.getKeys(false)) {
            String key = prefix.isEmpty() ? part : prefix + "." + part;
            Object value = section.get(part);
            if (value instanceof ConfigurationSection child) {
                migrateRecords(updater, child, key);
            } else if (value instanceof Boolean enabled) {
                // v2 booleans were check switches: migration grants checks, never downloads
                put(updater, key, enabled, false);
            }
        }
    }

    private static void put(
            YamlConfiguration updater, String key, boolean enabled, boolean download) {
        String stored = key.contains(".") ? key.replace("%", "%25").replace(".", "%2E") : key;
        String path = "projects." + stored;
        updater.set(path + ".enabled", enabled);
        updater.set(path + ".download", download);
        String[] parts = key.split("-", -1);
        String comment =
                (parts.length == 3
                                && !parts[0].isEmpty()
                                && !parts[1].isEmpty()
                                && !parts[2].isEmpty())
                        ? "from builds " + parts[0] + "/" + parts[1] + ":" + parts[2]
                        : "from builds " + key;
        updater.setComments(path, List.of(comment));
    }
}
