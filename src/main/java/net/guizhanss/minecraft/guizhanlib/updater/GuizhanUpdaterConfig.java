package net.guizhanss.minecraft.guizhanlib.updater;

import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;

/**
 * Updater settings for a Guizhan Resources project: the library's {@link UpdaterConfig} plus
 * options specific to this plugin.
 *
 * <p>Pass one to {@link GuizhanUpdater#start(org.bukkit.plugin.Plugin, java.io.File, String,
 * GuizhanUpdaterConfig)} instead of the library type when a record needs plugin-specific behaviour.
 *
 * @author ybw0014
 */
@ParametersAreNonnullByDefault
public final class GuizhanUpdaterConfig {

    /** The library defaults with the built-in version detection. */
    public static final GuizhanUpdaterConfig DEFAULT =
            new GuizhanUpdaterConfig(UpdaterConfig.DEFAULT);

    private final UpdaterConfig delegate;
    @Nullable private final VersionComparison versionOrder;

    /**
     * Wraps library settings, keeping the built-in version detection.
     *
     * @param delegate library settings
     */
    public GuizhanUpdaterConfig(UpdaterConfig delegate) {
        this(delegate, null);
    }

    /**
     * Wraps library settings with a custom version comparison.
     *
     * <p>The comparison replaces all built-in version rules for this record. It receives the local
     * version first, then the remote release version and name; a negative result means the remote
     * release is newer, and {@code null} means the versions cannot be compared. It runs on the
     * updater's async thread, must be thread-safe and must not throw.
     *
     * @param delegate library settings
     * @param versionOrder custom version comparison, or null for the built-in detection
     */
    public GuizhanUpdaterConfig(UpdaterConfig delegate, @Nullable VersionComparison versionOrder) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.versionOrder = versionOrder;
    }

    /**
     * @return wrapped library settings
     */
    @Nonnull
    public UpdaterConfig delegate() {
        return delegate;
    }

    /**
     * @return custom version comparison, or null for the built-in detection
     */
    @Nullable public VersionComparison versionOrder() {
        return versionOrder;
    }
}
