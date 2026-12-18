package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.net.URI;
import javax.annotation.Nullable;
import net.guizhanss.minecraft.guizhanlib.config.UpdaterConfigStore;

/**
 * Immutable wiring published once by initialization: the policy store, the validated API base and
 * global token, and the Minecraft version filter actually used by lookups. A null runtime on {@link
 * UniversalUpdater} means the updater is not initialized.
 */
final class UpdaterRuntime {

    final UpdaterConfigStore store;

    /** Validated directory-style API base for records without an explicit usable base. */
    final URI globalBase;

    @Nullable final String globalToken;

    /** Server Minecraft version when the filter is on, null to omit the query parameter. */
    @Nullable final String serverMcVersion;

    UpdaterRuntime(
            UpdaterConfigStore store,
            URI globalBase,
            @Nullable String globalToken,
            @Nullable String serverMcVersion) {
        this.store = store;
        this.globalBase = globalBase;
        this.globalToken = globalToken;
        this.serverMcVersion = serverMcVersion;
    }
}
