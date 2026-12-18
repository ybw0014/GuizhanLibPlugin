package net.guizhanss.minecraft.guizhanlib;

import java.util.Objects;
import java.util.logging.Level;
import javax.annotation.Nonnull;
import net.guizhanss.guizhanlib.minecraft.plugin.AbstractJavaPlugin;
import net.guizhanss.guizhanlib.minecraft.plugin.Environment;
import net.guizhanss.guizhanlib.minecraft.utils.MinecraftVersionUtil;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import net.guizhanss.minecraft.guizhanlib.commands.UpdaterCommand;
import net.guizhanss.minecraft.guizhanlib.config.MainConfigStore;
import net.guizhanss.minecraft.guizhanlib.config.UpdaterConfigStore;
import net.guizhanss.minecraft.guizhanlib.config.migration.AbstractConfigMigrator;
import net.guizhanss.minecraft.guizhanlib.config.migration.MainConfigMigrator;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import net.guizhanss.minecraft.guizhanlib.i18n.GuizhanLibTranslator;
import net.guizhanss.minecraft.guizhanlib.integration.MetricsIntegration;
import net.guizhanss.minecraft.guizhanlib.integration.SlimefunIntegration;
import net.guizhanss.minecraft.guizhanlib.updater.GuizhanUpdater;
import net.guizhanss.minecraft.guizhanlib.updater.universal.UniversalUpdater;
import net.kyori.adventure.translation.GlobalTranslator;

/**
 * GuizhanLib plugin version.
 *
 * @author ybw0014
 */
@SuppressWarnings("deprecation")
public class GuizhanLib extends AbstractJavaPlugin {

    @SuppressWarnings("NullAway.Init") // static lazy singleton, assigned in load()
    private static UniversalUpdater universalUpdater;

    private MainConfigStore mainConfigStore;

    @SuppressWarnings("NullAway.Init") // assigned in load()
    private AbstractConfigMigrator.Result mainMigrationStatus;

    private UpdaterConfigStore updaterConfigStore;
    private GuizhanLibTranslator translator;
    private SlimefunIntegration slimefunIntegration;
    private MetricsIntegration metricsIntegration;

    /** Creates the plugin instance managed by the server. */
    @SuppressWarnings("NullAway.Init") // fields are assigned in enable()
    public GuizhanLib() {
        super();
    }

    /**
     * Accesses the active plugin instance.
     *
     * @return the plugin instance
     */
    @Nonnull
    public static GuizhanLib getInstance() {
        return (GuizhanLib) getPlatformInstance();
    }

    /**
     * Accesses the plugin's main configuration store.
     *
     * @return the main configuration store
     */
    @Nonnull
    public static MainConfigStore getMainConfigStore() {
        return getInstance().mainConfigStore;
    }

    /**
     * Accesses the plugin's updater configuration store.
     *
     * @return the updater configuration store
     */
    @Nonnull
    public static UpdaterConfigStore getUpdaterConfigStore() {
        return getInstance().updaterConfigStore;
    }

    /**
     * Accesses the plugin's message translator.
     *
     * @return the message translator
     */
    @Nonnull
    public static GuizhanLibTranslator getTranslator() {
        return getInstance().translator;
    }

    /**
     * Accesses the universal updater after plugin loading.
     *
     * @return the universal updater
     * @throws NullPointerException if the updater has not been initialized
     */
    @Nonnull
    public static UniversalUpdater getUniversalUpdater() {
        return Objects.requireNonNull(universalUpdater, "Universal updater is not initialized yet");
    }

    @Override
    @SuppressWarnings("NullAway.Init") // static lazy singleton, assigned exactly once
    public void load() {
        // migrate before the library base class constructs its YamlConfig in onEnable: that
        // constructor reloads and rewrites the file with the jar defaults merged in, which
        // would stamp the current schema version onto an old file and make migration a no-op
        var dataFolder = getDataFolder().toPath();
        mainMigrationStatus =
                new MainConfigMigrator().migrate(dataFolder.resolve("config.yml"), getLogger());
        // initialized before enable so consumer plugins that enable earlier (e.g. softdepend)
        // can register without hitting the not-enabled-yet instance check
        universalUpdater = new UniversalUpdater();
    }

    @Override
    @SuppressWarnings("NullAway") // the command is declared in plugin.yml
    public void enable() {
        if (!MinecraftVersionUtil.isAtLeast(1, 18, 2)) {
            getLogger().severe("GuizhanLibPlugin requires Minecraft 1.18.2 or newer.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        mainConfigStore = MainConfigStore.open(this, mainMigrationStatus);

        updaterConfigStore =
                UpdaterConfigStore.open(this, getDataFolder().toPath().resolve("updater.yml"));

        translator = new GuizhanLibTranslator(mainConfigStore.getLanguage());
        GlobalTranslator.translator().addSource(translator);

        setupMinecraftLanguage();

        setupAutoUpdate();
        // created unconditionally so the metrics hook below always has the instance, even when
        // the updater is disabled
        slimefunIntegration = new SlimefunIntegration(this);
        boolean updaterReady = universalUpdater.start();
        if (updaterReady) {
            new UpdaterCommand(getCommand("guizhanlibplugin"), universalUpdater).register();
            // registration first, then the automatic pass, in one sync task so the first
            // snapshot deterministically includes records registered here (e.g. Slimefun's)
            getServer()
                    .getScheduler()
                    .runTask(
                            this,
                            () -> {
                                try {
                                    slimefunIntegration.init();
                                } catch (RuntimeException | LinkageError ex) {
                                    // an optional integration must not block the first pass
                                    getLogger()
                                            .log(Level.WARNING, "Slimefun integration failed", ex);
                                }
                                universalUpdater.runAutoPass();
                            });
        }

        if (getEnvironment() != Environment.TEST) {
            metricsIntegration = new MetricsIntegration(this, slimefunIntegration);
            metricsIntegration.init();
        }
    }

    @Override
    public void disable() {
        // a server too old to enable skips translator setup; GlobalTranslator rejects null sources
        if (translator != null) {
            GlobalTranslator.translator().removeSource(translator);
        }
        universalUpdater.stop();
    }

    private void setupAutoUpdate() {
        if (!pluginVersion().startsWith("Build")) return;
        boolean enabled = mainConfigStore.isSelfUpdateEnabled();
        boolean download = mainConfigStore.isSelfUpdateDownload();
        if (!enabled) return;
        var config = UpdaterConfig.builder().checkOnly(!download).build();
        GuizhanUpdater.start(this, getFile(), "GuizhanLibPlugin", config);
    }

    private String pluginVersion() {
        try {
            return getPluginMeta().getVersion();
        } catch (LinkageError ex) {
            // Paper < 1.19.3 has no getPluginMeta()
            return getDescription().getVersion();
        }
    }

    private void setupMinecraftLanguage() {
        try {
            MinecraftLocalization.load(
                    getLogger(), getServer().getMinecraftVersion(), getDataFolder());
        } catch (Exception ex) {
            getLogger().log(Level.SEVERE, "无法加载 Minecraft 本地化资源", ex);
        }
    }
}
