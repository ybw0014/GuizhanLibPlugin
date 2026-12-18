package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.util.List;
import java.util.logging.Logger;
import net.guizhanss.minecraft.guizhanlib.i18n.GuizhanLibTranslator;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginBase;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginLoader;
import org.junit.jupiter.api.Test;

class UniversalUpdaterOutputTest {
    private static final PlainTextComponentSerializer PLAIN =
            PlainTextComponentSerializer.plainText();
    private final GuizhanLibTranslator en = new GuizhanLibTranslator("en");

    private static UpdatePass.Result result(UpdatePass.Status status, UpdatePass.Reason reason) {
        return result(status, reason, null, null, null);
    }

    private static UpdatePass.Result result(
            UpdatePass.Status status,
            UpdatePass.Reason reason,
            String localVersion,
            String remoteVersion,
            URI downloadUrl) {
        return new UpdatePass.Result(
                UpdaterRecord.ofSlug(new FakePlugin(), new File("a.jar"), "A", null),
                status,
                reason,
                remoteVersion,
                localVersion,
                downloadUrl);
    }

    private List<String> summary(List<UpdatePass.Result> results, boolean check) {
        return UpdaterOutput.summaryLines(en, null, results, check).stream()
                .map(PLAIN::serialize)
                .toList();
    }

    /** Minimal plugin stub: only getName/getLogger are used by the output paths. */
    private static final class FakePlugin extends PluginBase implements Plugin {
        @Override
        public PluginDescriptionFile getDescription() {
            // PluginBase.getName() is final and delegates here
            return new PluginDescriptionFile("A", "1.0", "net.guizhanss.FakePlugin");
        }

        @Override
        public Logger getLogger() {
            return Logger.getLogger("test");
        }

        @Override
        public File getDataFolder() {
            throw new UnsupportedOperationException();
        }

        @Override
        public InputStream getResource(String filename) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean onCommand(
                CommandSender sender, Command command, String label, String[] args) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> onTabComplete(
                CommandSender sender, Command command, String label, String[] args) {
            throw new UnsupportedOperationException();
        }

        @Override
        public PluginMeta getPluginMeta() {
            // PluginBase.getName() is final and delegates here
            return (PluginMeta)
                    Proxy.newProxyInstance(
                            PluginMeta.class.getClassLoader(),
                            new Class<?>[] {PluginMeta.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "getName" -> "A";
                                        case "getVersion" -> "1.0";
                                        default -> null;
                                    });
        }

        @Override
        public FileConfiguration getConfig() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveConfig() {}

        @Override
        public void saveDefaultConfig() {}

        @Override
        public void saveResource(String resourcePath, boolean replace) {}

        @Override
        public void reloadConfig() {}

        @Override
        public PluginLoader getPluginLoader() {
            return null;
        }

        @Override
        public Server getServer() {
            return null;
        }

        @Override
        public boolean isEnabled() {
            return true;
        }

        @Override
        public void onDisable() {}

        @Override
        public void onLoad() {}

        @Override
        public void onEnable() {}

        @Override
        public boolean isNaggable() {
            return false;
        }

        @Override
        public void setNaggable(boolean canNag) {}

        @Override
        public ChunkGenerator getDefaultWorldGenerator(String worldName, String id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public BiomeProvider getDefaultBiomeProvider(String worldName, String id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public LifecycleEventManager<Plugin> getLifecycleManager() {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void summaryGroupsResultsIntoSections() {
        List<String> lines =
                summary(
                        List.of(
                                result(
                                        UpdatePass.Status.UP_TO_DATE,
                                        UpdatePass.Reason.DOWNLOAD_DISABLED),
                                result(UpdatePass.Status.FAILED, UpdatePass.Reason.LATEST_FAILED),
                                result(
                                        UpdatePass.Status.UPDATED,
                                        UpdatePass.Reason.DOWNLOAD_DISABLED),
                                result(UpdatePass.Status.HAS_UPDATE, UpdatePass.Reason.NO_MAPPING)),
                        false);
        assertTrue(lines.get(0).contains("Finished checking 4"));
        assertTrue(lines.stream().anyMatch(line -> line.contains("Up to date: A.")));
        assertTrue(lines.stream().anyMatch(line -> line.contains("Failed: A.")));
        assertTrue(lines.stream().anyMatch(line -> line.contains("Updated: A.")));
        assertTrue(lines.stream().anyMatch(line -> line.contains("Updates available: A.")));
        // a download pass ends with the restart reminder, not the check hint
        assertTrue(lines.stream().anyMatch(line -> line.contains("Restart")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("check all")));
    }

    @Test
    void checkSummaryHintsInsteadOfRestarting() {
        List<String> lines =
                summary(
                        List.of(result(UpdatePass.Status.HAS_UPDATE, UpdatePass.Reason.NO_MAPPING)),
                        true);
        assertTrue(lines.stream().anyMatch(line -> line.contains("Updates available")));
        assertTrue(lines.stream().anyMatch(line -> line.contains("check all")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("Restart")));
        // the updated section does not exist in check mode
        assertFalse(lines.stream().anyMatch(line -> line.contains("Updated:")));
    }

    @Test
    void externalUpdateIsReportedAsAvailable() {
        List<String> lines =
                summary(
                        List.of(result(UpdatePass.Status.HAS_UPDATE, UpdatePass.Reason.EXTERNAL)),
                        false);
        assertTrue(lines.stream().anyMatch(line -> line.contains("Updates available: A.")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("Failed: A.")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("See earlier errors")));
    }

    @Test
    void downloadDisabledAutoPassHintsManualDownload() {
        List<String> lines =
                summary(
                        List.of(
                                result(
                                        UpdatePass.Status.HAS_UPDATE,
                                        UpdatePass.Reason.DOWNLOAD_DISABLED,
                                        "1.0",
                                        "2.0",
                                        null)),
                        false);
        assertTrue(
                lines.stream()
                        .anyMatch(line -> line.contains("Updates available: A (1.0 → 2.0).")));
        assertTrue(
                lines.stream().anyMatch(line -> line.contains("Automatic downloads are disabled")));
        assertFalse(lines.stream().anyMatch(line -> line.contains("Restart")));
    }

    @Test
    void singleAndErrorLines() {
        String single =
                PLAIN.serialize(
                        UpdaterOutput.singleLine(
                                en,
                                null,
                                result(
                                        UpdatePass.Status.HAS_UPDATE,
                                        null,
                                        "1.0",
                                        "2.0",
                                        URI.create("https://example.com/download/1"))));
        assertTrue(single.contains("An update is available for A: 1.0 → 2.0."));
        assertTrue(single.contains("https://example.com/download/1"));

        String external =
                PLAIN.serialize(
                        UpdaterOutput.singleLine(
                                en,
                                null,
                                result(UpdatePass.Status.HAS_UPDATE, UpdatePass.Reason.EXTERNAL)));
        assertTrue(external.contains("manually"));

        String error =
                PLAIN.serialize(
                        UpdaterOutput.errorLine(en, null, UpdatePass.Reason.LATEST_FAILED, "A"));
        assertTrue(error.contains("A"));
    }

    @Test
    void emptySummaryOnlyHasTotal() {
        List<String> lines = summary(List.of(), false);
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("Finished checking 0"));
    }
}
