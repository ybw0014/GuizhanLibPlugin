package net.guizhanss.minecraft.guizhanlib.updater;

import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;

/**
 * Custom version comparison for an update record: decides whether the installed version is the
 * latest one. It replaces the built-in version format detection for that record.
 *
 * <p>A return value lower than zero means the remote release is newer and an update is available;
 * zero or positive means the installed version is up to date; {@code null} means the versions
 * cannot be compared. The comparison runs on the updater's async thread, so it must be thread-safe,
 * and it must not throw.
 *
 * @author ybw0014
 */
@FunctionalInterface
@ParametersAreNonnullByDefault
public interface VersionComparison {

    /**
     * Compares the installed version against the remote release info.
     *
     * @param local the installed version string, may be blank
     * @param remoteVersion the remote release version, may be blank
     * @param remoteName the remote release name, may be blank
     * @return a negative value when the remote release is newer, a non-negative value when the
     *     installed version is up to date, or {@code null} when the versions cannot be compared
     */
    @Nullable Integer compare(
            @Nullable String local, @Nullable String remoteVersion, @Nullable String remoteName);
}
