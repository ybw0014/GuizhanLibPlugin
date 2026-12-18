package net.guizhanss.minecraft.guizhanlib.config.migration;

import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bukkit.configuration.file.YamlConfiguration;

/** Migrates {@code config.yml}. */
public final class MainConfigMigrator extends AbstractConfigMigrator {

    /** Current config.yml schema version. */
    public static final int SCHEMA_VERSION = 2;

    /** Registers the main configuration's migration steps. */
    public MainConfigMigrator() {
        addMigration(1, SCHEMA_VERSION, b -> b.custom(this::migrateLegacyKeys).remove("updater"));
    }

    @Override
    protected int currentVersion() {
        return SCHEMA_VERSION;
    }

    /**
     * Conditionally rewrites the legacy keys: only a boolean {@code auto-update} is split into the
     * object form (a section-form v1 layout is left intact), and a blank {@code updater.lang} must
     * not produce a {@code lang} key.
     */
    private void migrateLegacyKeys(YamlConfiguration config) {
        Object old = config.get("auto-update");
        if (old instanceof Boolean enabled) {
            config.set("auto-update", null);
            config.set("auto-update.enabled", enabled);
            config.set("auto-update.download", true);
        }
        Object lang = config.get("updater.lang");
        if (lang instanceof String text && !text.isBlank()) {
            // legacy locale-style values map to the new language codes
            config.set(
                    "lang",
                    switch (text) {
                        case "en_US" -> "en";
                        case "zh_CN" -> "zh_cn";
                        default -> text;
                    });
        }
    }

    @Override
    protected Result onCorrupt(
            @Nonnull Path file, @Nonnull YamlConfiguration config, @Nullable Logger logger) {
        if (!backup(file, logger)) {
            // without a readable backup, overwriting the corrupt file would lose data
            return Result.FAILED;
        }
        // recover with self update off so the next start does not hit the same state
        try {
            Object download = config.get("auto-update.download");
            config.set("auto-update", null);
            config.set("auto-update.enabled", false);
            config.set("auto-update.download", download != null ? download : true);
            save(file, config, logger);
        } catch (IOException | RuntimeException ex) {
            if (logger != null) {
                logger.log(java.util.logging.Level.WARNING, "Unable to recover config.yml", ex);
            }
        }
        return Result.FAILED;
    }
}
