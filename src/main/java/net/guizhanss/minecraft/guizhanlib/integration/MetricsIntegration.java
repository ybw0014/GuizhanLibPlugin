package net.guizhanss.minecraft.guizhanlib.integration;

import java.util.logging.Level;
import javax.annotation.Nonnull;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;

/**
 * bStats integration: registers the plugin's charts on the first server tick, when the whole enable
 * phase has completed. Per-plugin integrations (Slimefun, later Rebar) hook in here and are wired
 * only when their plugin is present.
 *
 * @author ybw0014
 */
public final class MetricsIntegration {

    private final GuizhanLib plugin;
    private final SlimefunIntegration slimefunIntegration;

    /**
     * Creates the integration. Does nothing until {@link #init} is called.
     *
     * @param plugin the plugin that owns the integration
     * @param slimefunIntegration the Slimefun integration contributing its version chart
     */
    public MetricsIntegration(
            @Nonnull GuizhanLib plugin, @Nonnull SlimefunIntegration slimefunIntegration) {
        this.plugin = plugin;
        this.slimefunIntegration = slimefunIntegration;
    }

    /**
     * Schedules metric registration for the first server tick, when the whole enable phase has
     * completed.
     */
    public void init() {
        plugin.getServer()
                .getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            try {
                                registerMetrics();
                            } catch (RuntimeException ex) {
                                plugin.getLogger().log(Level.WARNING, "Metrics setup failed", ex);
                            }
                        });
    }

    private void registerMetrics() {
        final Metrics metrics = new Metrics(plugin, 15713);

        metrics.addCustomChart(
                new SimplePie(
                        "auto_update",
                        () -> String.valueOf(plugin.getMainConfigStore().isSelfUpdateEnabled())));
        metrics.addCustomChart(
                new SimplePie(
                        "updater_location",
                        () -> {
                            var store = plugin.getUpdaterConfigStore();
                            return store.getUpdaterBaseUrl().isBlank()
                                            && (store.getUpdaterToken() == null
                                                    || store.getUpdaterToken().isBlank())
                                    ? "prod"
                                    : "custom";
                        }));
        // string lookup only: when Slimefun is absent its classes are never resolved
        if (plugin.getServer().getPluginManager().getPlugin("Slimefun") != null) {
            slimefunIntegration.registerVersionChart(metrics);
        }
    }
}
