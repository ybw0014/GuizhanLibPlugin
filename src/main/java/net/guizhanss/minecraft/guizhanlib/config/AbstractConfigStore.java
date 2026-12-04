package net.guizhanss.minecraft.guizhanlib.config;

import javax.annotation.Nonnull;
import net.guizhanss.minecraft.guizhanlib.config.migration.AbstractConfigMigrator;

/**
 * Base for per-file config stores: holds the associated migrator and the migration outcome it
 * decided when the store was opened.
 */
public abstract class AbstractConfigStore {

    private final AbstractConfigMigrator migrator;

    private final AbstractConfigMigrator.Result status;

    /**
     * Associates a store with its migrator and migration outcome.
     *
     * @param migrator the associated migrator
     * @param status the outcome at open time
     */
    protected AbstractConfigStore(
            @Nonnull AbstractConfigMigrator migrator,
            @Nonnull AbstractConfigMigrator.Result status) {
        this.migrator = migrator;
        this.status = status;
    }

    /**
     * The migration outcome decided by the associated migrator at open time.
     *
     * @return the migration outcome
     */
    @Nonnull
    public AbstractConfigMigrator.Result getMigrationStatus() {
        return status;
    }
}
