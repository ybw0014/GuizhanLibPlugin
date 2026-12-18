package net.guizhanss.minecraft.guizhanlib.integration;

import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.updater.VersionComparison;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.DrilldownPie;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Slimefun integration: registers Slimefun's auto-update on its behalf and contributes its version
 * chart to the shared bStats metrics. Invoked only when the Slimefun plugin is present; the
 * integration package is the only place allowed to import Slimefun classes.
 *
 * @author ybw0014
 */
public final class SlimefunIntegration {

    private static final String GITHUB_USER = "SlimefunGuguProject";
    private static final String GITHUB_REPO = "Slimefun4";
    private static final String BRANCH_RELEASE = "release";
    private static final String BRANCH_MASTER = "master";

    /**
     * Fork build versions are commit shas, which have no order, so equality with the remote release
     * name decides freshness; the {@code -Beta} and {@code -release} suffixes name the branch, not
     * the version.
     */
    static final VersionComparison SLIMEFUN_VERSIONS =
            (local, remoteVersion, remoteName) -> {
                String l = localSha(local);
                String r = nameSha(remoteName);
                if (l == null || r == null) return null;
                return l.equals(r) ? 0 : -1;
            };

    private final GuizhanLib plugin;

    /**
     * Creates the integration. Does nothing until {@link #init} or {@link #registerVersionChart} is
     * called.
     *
     * @param plugin the plugin that owns the integration
     */
    public SlimefunIntegration(@Nonnull GuizhanLib plugin) {
        this.plugin = plugin;
    }

    /**
     * Registers the updater synchronously; the caller must invoke this on a tick after Slimefun's
     * enable phase has completed and its config file exists.
     */
    public void init() {
        registerUpdater();
    }

    /**
     * Registers Slimefun's auto-update on its behalf. The Slimefun fork normally registers through
     * reflection on the legacy updater shell, but its registration task runs on a later tick than
     * this plugin's first automatic check, so it would miss the snapshot; it can also fail silently
     * (falling back to the legacy builds-site updater). This plugin performs the equivalent
     * registration instead, mirroring the fork's own auto-update and branch gates, and adds the
     * sha-based version comparison the built-in detection cannot provide.
     *
     * <p>Called from the main class's deferred sync task, directly before the first automatic pass,
     * so this registration is deterministically inside the pass's registry snapshot.
     */
    private void registerUpdater() {
        var manager = plugin.getServer().getPluginManager();
        Plugin slimefun = manager.getPlugin("Slimefun");
        if (!(slimefun instanceof JavaPlugin java)) {
            return;
        }
        if (!java.getConfig().getBoolean("options.auto-update", true)) {
            return;
        }
        String branch = branchFor(java.getDescription().getVersion());
        if (branch == null) {
            return;
        }
        File file = fileOf(java);
        if (file == null) {
            return;
        }
        GuizhanLib.getUniversalUpdater()
                .addBuilds(
                        java,
                        file,
                        GITHUB_USER,
                        GITHUB_REPO,
                        branch,
                        UpdaterConfig.DEFAULT,
                        SLIMEFUN_VERSIONS);
    }

    /**
     * Reads the installed jar of a plugin. {@link JavaPlugin#getFile} is protected, so this uses
     * reflection, the same access the fork itself relies on.
     *
     * @param plugin the plugin whose jar is read
     * @return the installed jar, or null when reflection is blocked
     */
    @Nullable private static File fileOf(@Nonnull JavaPlugin plugin) {
        try {
            var method = JavaPlugin.class.getDeclaredMethod("getFile");
            method.setAccessible(true);
            return (File) method.invoke(plugin);
        } catch (ReflectiveOperationException ex) {
            plugin.getLogger()
                    .log(
                            java.util.logging.Level.WARNING,
                            "Could not read Slimefun plugin jar; skipping update registration",
                            ex);
            return null;
        }
    }

    /**
     * Mirrors the Slimefun fork's own branch selection: only builds whose version names a tracked
     * branch are registered.
     *
     * @param version the Slimefun plugin version
     * @return the repository branch for the version, or null when it is not a build of a tracked
     *     branch
     */
    @Nullable static String branchFor(@Nonnull String version) {
        if (version.endsWith("release")) {
            return BRANCH_RELEASE;
        } else if (version.endsWith("Beta")) {
            return BRANCH_MASTER;
        } else {
            return null;
        }
    }

    /**
     * Strips the branch suffix from a fork build version, leaving the build sha. Only versions
     * naming a tracked branch ({@code -Beta}, {@code -release}) are build strings; anything else
     * cannot be compared.
     *
     * @param version a fork build version
     * @return the sha part, or null when the input is not a fork build version
     */
    @Nullable private static String localSha(@Nullable String version) {
        if (version == null) {
            return null;
        }
        String v = version.trim();
        if (v.endsWith("-Beta")) {
            return prefix(v, "-Beta");
        }
        if (v.endsWith("-release")) {
            return prefix(v, "-release");
        }
        return null;
    }

    /**
     * Strips the branch suffix from a remote release name, leaving the build sha or version.
     *
     * @param name a remote release name
     * @return the sha part, or null when the input is blank
     */
    @Nullable private static String nameSha(@Nullable String name) {
        if (name == null) {
            return null;
        }
        String n = name.trim();
        if (n.endsWith("-Beta")) {
            n = n.substring(0, n.length() - "-Beta".length());
        } else if (n.endsWith("-release")) {
            n = n.substring(0, n.length() - "-release".length());
        }
        return n.isBlank() ? null : n;
    }

    @Nullable private static String prefix(@Nonnull String value, @Nonnull String suffix) {
        String sha = value.substring(0, value.length() - suffix.length());
        return sha.isBlank() ? null : sha;
    }

    /**
     * Adds the Slimefun version drilldown to the metrics registry.
     *
     * @param metrics the registry receiving the chart
     */
    public void registerVersionChart(@Nonnull Metrics metrics) {
        metrics.addCustomChart(
                new DrilldownPie(
                        "slimefun_version",
                        () -> {
                            Map<String, Map<String, Integer>> outerMap = new HashMap<>();
                            Map<String, Integer> innerMap = new HashMap<>();
                            String sfVersion = Slimefun.getVersion();
                            String branch = "Other";

                            innerMap.put(sfVersion, 1);
                            if (sfVersion.startsWith("Dev")) {
                                branch = "Official Dev";
                            } else if (sfVersion.startsWith("RC")) {
                                branch = "Official RC";
                            } else if (sfVersion.endsWith("-Insider")) {
                                branch = "Insider";
                            } else if (sfVersion.endsWith("-canary")
                                    || sfVersion.endsWith("-Beta")) {
                                branch = "Beta";
                            } else if (sfVersion.endsWith("-release")
                                    || sfVersion.startsWith("Build")) {
                                branch = "Release";
                            }
                            outerMap.put(branch, innerMap);

                            return outerMap;
                        }));
    }
}
