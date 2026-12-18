package net.guizhanss.minecraft.guizhanlib.updater;

import java.io.File;
import javax.annotation.ParametersAreNonnullByDefault;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import org.bukkit.plugin.Plugin;

/**
 * The universal updater.
 *
 * <p>This class is the official entry point for auto-update integration. Do not call classes inside
 * the {@code universal} package directly: they are internal and may change at any time.
 *
 * @author ybw0014
 */
@UtilityClass
public final class GuizhanUpdater {

    /**
     * Call the corresponding updater for a Guizhan Builds project.
     *
     * @param plugin The {@link Plugin} instance
     * @param file The {@link File} of plugin
     * @param githubUser GitHub user
     * @param githubRepo GitHub repository
     * @param githubBranch GitHub branch
     * @deprecated The Guizhan Builds site has been replaced by Guizhan Resources. Use the
     *     slug-based {@link #start(Plugin, File, String)} instead.
     */
    @ParametersAreNonnullByDefault
    @Deprecated(forRemoval = true, since = "3.0")
    public static void start(
            Plugin plugin, File file, String githubUser, String githubRepo, String githubBranch) {
        start(plugin, file, githubUser, githubRepo, githubBranch, UpdaterConfig.DEFAULT);
    }

    /**
     * Call the corresponding updater for a Guizhan Builds project.
     *
     * @param plugin The {@link Plugin} instance
     * @param file The {@link File} of plugin
     * @param githubUser GitHub user
     * @param githubRepo GitHub repository
     * @param githubBranch GitHub branch
     * @param config The {@link UpdaterConfig}
     * @deprecated The Guizhan Builds site has been replaced by Guizhan Resources. Use the
     *     slug-based {@link #start(Plugin, File, String, UpdaterConfig)} instead.
     */
    @ParametersAreNonnullByDefault
    @Deprecated(forRemoval = true, since = "3.0")
    public static void start(
            Plugin plugin,
            File file,
            String githubUser,
            String githubRepo,
            String githubBranch,
            UpdaterConfig config) {
        GuizhanLib.getUniversalUpdater()
                .add(plugin, file, githubUser, githubRepo, githubBranch, config);
    }

    /**
     * Call the corresponding updater for a Guizhan Resources project.
     *
     * @param plugin The {@link Plugin} instance
     * @param file The {@link File} of plugin
     * @param slug The Guizhan Resources project slug or id
     */
    @ParametersAreNonnullByDefault
    public static void start(Plugin plugin, File file, String slug) {
        start(plugin, file, slug, UpdaterConfig.DEFAULT);
    }

    /**
     * Call the corresponding updater for a Guizhan Resources project.
     *
     * @param plugin The {@link Plugin} instance
     * @param file The {@link File} of plugin
     * @param slug The Guizhan Resources project slug or id
     * @param config The {@link UpdaterConfig}
     */
    @ParametersAreNonnullByDefault
    public static void start(Plugin plugin, File file, String slug, UpdaterConfig config) {
        GuizhanLib.getUniversalUpdater().add(plugin, file, slug, config);
    }

    /**
     * Call the corresponding updater for a Guizhan Resources project.
     *
     * @param plugin The {@link Plugin} instance
     * @param file The {@link File} of plugin
     * @param slug The Guizhan Resources project slug or id
     * @param config The {@link GuizhanUpdaterConfig}, which also carries plugin-specific options
     */
    @ParametersAreNonnullByDefault
    public static void start(Plugin plugin, File file, String slug, GuizhanUpdaterConfig config) {
        GuizhanLib.getUniversalUpdater()
                .add(plugin, file, slug, config.delegate(), config.versionOrder());
    }
}
