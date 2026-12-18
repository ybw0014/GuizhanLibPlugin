package net.guizhanss.minecraft.guizhanlib.config.migration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Template for the one-time migration of a single config file to the current schema version.
 * Subclasses register per-version migration rules via {@link #addMigration}; the template handles
 * the missing file, corrupt backups, version dispatch, chain resolution and the atomic save.
 */
public abstract class AbstractConfigMigrator {

    /** Base class for per-file declarative migrators; instantiated only by subclasses. */
    protected AbstractConfigMigrator() {}

    /** The outcome of a migration attempt. */
    public enum Result {
        /** The configuration is ready for use. */
        OK,
        /** The configuration uses a newer schema and must not be written. */
        READ_ONLY,
        /** The configuration could not be prepared. */
        FAILED
    }

    private final Map<Integer, MigrationStep> steps = new HashMap<>();

    /**
     * One registered migration step.
     *
     * @param toVersion the schema version after this step
     * @param body the declarative operations to apply
     */
    private record MigrationStep(int toVersion, @Nonnull Consumer<MigrationBuilder> body) {}

    /**
     * Registers the migration from {@code fromVersion} to {@code toVersion}. Called from the
     * subclass constructor; the chain up to {@link #currentVersion()} is resolved step by step at
     * migrate time.
     *
     * @param fromVersion the schema version this step starts from
     * @param toVersion the schema version after this step, must be greater
     * @param body the operations to apply
     * @throws IllegalArgumentException on a non-increasing version jump or a duplicate {@code
     *     fromVersion}
     */
    protected final void addMigration(
            int fromVersion, int toVersion, @Nonnull Consumer<MigrationBuilder> body) {
        if (toVersion <= fromVersion) {
            throw new IllegalArgumentException("toVersion must be greater than fromVersion");
        }
        if (steps.putIfAbsent(fromVersion, new MigrationStep(toVersion, body)) != null) {
            throw new IllegalArgumentException(
                    "Migration from schema v" + fromVersion + " already registered");
        }
    }

    /**
     * Declarative operations for one migration step, applied to the in-memory configuration in the
     * order they are chained.
     */
    @ParametersAreNonnullByDefault
    protected static final class MigrationBuilder {

        private final YamlConfiguration config;

        private MigrationBuilder(YamlConfiguration config) {
            this.config = config;
        }

        /**
         * Moves the value at {@code from} to {@code to} and deletes the source; a missing source is
         * a no-op. Comments are not carried, and moving a whole section to a path nested inside
         * itself is not supported.
         *
         * @param from the source path, missing means no-op
         * @param to the target path, overwritten when it already has a value
         * @return this builder
         */
        @Nonnull
        public MigrationBuilder move(String from, String to) {
            Object value = config.get(from);
            if (value != null) {
                config.set(from, null);
                config.set(to, value);
            }
            return this;
        }

        /**
         * Removes the key or section at {@code path}.
         *
         * @param path the path to remove
         * @return this builder
         */
        @Nonnull
        public MigrationBuilder remove(String path) {
            config.set(path, null);
            return this;
        }

        /**
         * Replaces the value at {@code path} with the operator applied to it; a missing value is a
         * no-op and a null result removes the value.
         *
         * @param path the path to transform
         * @param operator the transformation to apply
         * @return this builder
         */
        @Nonnull
        public MigrationBuilder transform(String path, UnaryOperator<Object> operator) {
            Object value = config.get(path);
            if (value != null) {
                config.set(path, operator.apply(value));
            }
            return this;
        }

        /**
         * Escape hatch for logic beyond the named operations.
         *
         * @param body the imperative operations to apply
         * @return this builder
         */
        @Nonnull
        public MigrationBuilder custom(Consumer<YamlConfiguration> body) {
            body.accept(config);
            return this;
        }
    }

    /**
     * The schema version this code writes.
     *
     * @return the current schema version
     */
    protected abstract int currentVersion();

    /**
     * Behavior when the file does not exist. Default: nothing to migrate.
     *
     * @param file the path being migrated
     * @param logger plugin logger for diagnostics; null skips logging
     * @return the migration outcome
     */
    protected Result migrateMissing(@Nonnull Path file, @Nullable Logger logger) {
        return Result.OK;
    }

    /**
     * Behavior when the file cannot be parsed or is invalid. Default: back up as {@code .corrupt-N}
     * and fail, leaving the file untouched. The denial is logged by {@link #migrate}, not returned.
     *
     * @param file the path being migrated
     * @param config the configuration loaded so far
     * @param logger plugin logger used to report backup failures; null skips logging
     * @return the migration outcome
     */
    protected Result onCorrupt(
            @Nonnull Path file, @Nonnull YamlConfiguration config, @Nullable Logger logger) {
        backup(file, logger);
        return Result.FAILED;
    }

    /**
     * Migrates one config file in place and logs failures: a denied file or a file with a newer
     * schema version is reported as a warning. A successful migration is silent.
     *
     * @param file the path to migrate
     * @param logger plugin logger for the outcome; null skips logging (tests)
     * @return the migration outcome
     */
    @Nonnull
    public final Result migrate(@Nonnull Path file, @Nullable Logger logger) {
        String name = file.getFileName().toString();
        if (Files.notExists(file)) {
            try {
                Result result = migrateMissing(file, logger);
                if (result == Result.FAILED) {
                    log(logger, Level.WARNING, name + " could not be prepared.");
                }
                return result;
            } catch (RuntimeException ex) {
                log(logger, Level.WARNING, name + " could not be prepared.", ex);
                return Result.FAILED;
            }
        }
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file.toFile());
        } catch (IOException | InvalidConfigurationException | RuntimeException ex) {
            Result handled = onCorrupt(file, config, logger);
            log(logger, Level.WARNING, name + " could not be prepared.", ex);
            return handled;
        }
        int from = config.getInt("schema-version", 1);
        if (from > currentVersion()) {
            log(
                    logger,
                    Level.WARNING,
                    name + " uses a newer schema version; it will be read but never written.");
            return Result.READ_ONLY;
        }
        if (from == currentVersion()) return Result.OK;
        try {
            int v = from;
            while (v < currentVersion()) {
                MigrationStep step = steps.get(v);
                if (step == null || step.toVersion() > currentVersion()) {
                    log(
                            logger,
                            Level.WARNING,
                            name
                                    + " could not be prepared: no migration path from schema v"
                                    + v
                                    + ".");
                    return Result.FAILED;
                }
                step.body().accept(new MigrationBuilder(config));
                v = step.toVersion();
            }
            config.set("schema-version", currentVersion());
            save(file, config, logger);
            return Result.OK;
        } catch (Exception ex) {
            log(
                    logger,
                    Level.SEVERE,
                    name + " could not be prepared: Unable to save migrated configuration.",
                    ex);
            return Result.FAILED;
        }
    }

    private static void log(
            @Nullable Logger logger, @Nonnull Level level, @Nonnull String message) {
        if (logger != null) logger.log(level, message);
    }

    // parser diagnostics can echo the source line, so only the failure type is logged
    private static void log(
            @Nullable Logger logger,
            @Nonnull Level level,
            @Nonnull String message,
            @Nullable Throwable thrown) {
        if (logger == null) return;
        String detail = message;
        if (thrown != null) {
            detail += " (" + thrown.getClass().getSimpleName();
            for (Throwable suppressed : thrown.getSuppressed()) {
                detail += ", cleanup failed (" + suppressed.getClass().getSimpleName() + ")";
            }
            detail += ")";
        }
        logger.log(level, detail);
    }

    /**
     * Copies the file to the first free {@code <name>.corrupt-N} sibling.
     *
     * @param file the file to back up
     * @param logger plugin logger used to report a backup failure; null skips logging
     * @return whether the backup copy was written
     */
    protected final boolean backup(@Nonnull Path file, @Nullable Logger logger) {
        try {
            int index = 1;
            Path target;
            do {
                target = file.resolveSibling(file.getFileName() + ".corrupt-" + index++);
            } while (Files.exists(target));
            Files.copy(file, target);
            return true;
        } catch (IOException | RuntimeException ex) {
            log(
                    logger,
                    Level.WARNING,
                    "Unable to back up " + file.getFileName() + "; leaving the file untouched",
                    ex);
            return false;
        }
    }

    /**
     * Atomically replaces a configuration file with the migrated contents.
     *
     * @param file destination file
     * @param config configuration to save
     * @throws IOException if the file cannot be saved or replaced
     */
    protected static void save(@Nonnull Path file, @Nonnull YamlConfiguration config)
            throws IOException {
        save(file, config, null);
    }

    /**
     * Atomically replaces a configuration file with the migrated contents; a temp cleanup failure
     * after a successful move is only logged, and a cleanup failure on a failed save is attached as
     * suppressed.
     *
     * @param file destination file
     * @param config configuration to save
     * @param logger plugin logger for cleanup diagnostics; null skips logging
     * @throws IOException if the file cannot be saved or replaced
     */
    protected static void save(
            @Nonnull Path file, @Nonnull YamlConfiguration config, @Nullable Logger logger)
            throws IOException {
        Path temp =
                Files.createTempFile(
                        file.toAbsolutePath().getParent(), "config-migration-", ".tmp");
        Throwable failure = null;
        try {
            config.save(temp.toFile());
            Files.move(
                    temp,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            failure = ex;
            throw ex;
        } catch (RuntimeException | Error ex) {
            failure = ex;
            throw ex;
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException | RuntimeException | Error cleanup) {
                if (failure != null) {
                    failure.addSuppressed(cleanup);
                } else {
                    log(
                            logger,
                            Level.WARNING,
                            "Migrated "
                                    + file.getFileName()
                                    + " but could not remove temp file "
                                    + temp,
                            cleanup);
                }
            }
        }
    }
}
