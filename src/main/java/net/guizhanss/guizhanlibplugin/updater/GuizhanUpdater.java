package net.guizhanss.guizhanlibplugin.updater;

import java.io.File;
import javax.annotation.ParametersAreNonnullByDefault;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import org.bukkit.plugin.Plugin;

/**
 * The universal updater wrapper.
 *
 * @author ybw0014
 * @deprecated For backward compatibility only. Use the {@link
 *     net.guizhanss.minecraft.guizhanlib.updater.GuizhanUpdater} in the new package instead.
 */
@Deprecated(since = "2.0.0", forRemoval = true)
@UtilityClass
public final class GuizhanUpdater {

    /**
     * Registers a Guizhan Builds project using the default updater settings.
     *
     * @param plugin plugin to update
     * @param file plugin JAR file
     * @param githubUser GitHub owner
     * @param githubRepo GitHub repository
     * @param githubBranch GitHub branch
     */
    @ParametersAreNonnullByDefault
    public static void start(
            Plugin plugin, File file, String githubUser, String githubRepo, String githubBranch) {
        net.guizhanss.minecraft.guizhanlib.updater.GuizhanUpdater.start(
                plugin, file, githubUser, githubRepo, githubBranch);
    }

    /**
     * Registers a Guizhan Builds project with explicit updater settings.
     *
     * @param plugin plugin to update
     * @param file plugin JAR file
     * @param githubUser GitHub owner
     * @param githubRepo GitHub repository
     * @param githubBranch GitHub branch
     * @param config updater settings
     */
    @ParametersAreNonnullByDefault
    public static void start(
            Plugin plugin,
            File file,
            String githubUser,
            String githubRepo,
            String githubBranch,
            UpdaterConfig config) {
        net.guizhanss.minecraft.guizhanlib.updater.GuizhanUpdater.start(
                plugin, file, githubUser, githubRepo, githubBranch, config);
    }

    /**
     * Registers a Guizhan Builds project with the legacy check-only setting.
     *
     * @param plugin plugin to update
     * @param file plugin JAR file
     * @param githubUser GitHub owner
     * @param githubRepo GitHub repository
     * @param githubBranch GitHub branch
     * @param checkOnly whether to check without downloading
     */
    @Deprecated
    @ParametersAreNonnullByDefault
    public static void start(
            Plugin plugin,
            File file,
            String githubUser,
            String githubRepo,
            String githubBranch,
            boolean checkOnly) {
        net.guizhanss.minecraft.guizhanlib.updater.GuizhanUpdater.start(
                plugin,
                file,
                githubUser,
                githubRepo,
                githubBranch,
                UpdaterConfig.builder().checkOnly(checkOnly).build());
    }
}
