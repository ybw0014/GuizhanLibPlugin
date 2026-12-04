package net.guizhanss.minecraft.guizhanlib.config;

import static org.junit.jupiter.api.Assertions.*;

import io.papermc.paper.plugin.configuration.PluginMeta;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;
import net.guizhanss.minecraft.guizhanlib.config.migration.AbstractConfigMigrator;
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
import org.junit.jupiter.api.io.TempDir;

class UpdaterConfigStoreTest {
    @TempDir Path directory;

    private static Plugin fakePlugin(Path folder) {
        return new FakePlugin(folder);
    }

    private UpdaterConfigStore open() {
        return UpdaterConfigStore.open(fakePlugin(directory), directory.resolve("updater.yml"));
    }

    @Test
    void seedIsIdempotentAndAnnotatedWithOrigin() throws Exception {
        Path file = directory.resolve("updater.yml");
        var store = open();
        assertTrue(store.available());
        assertTrue(store.seedCheckOnly("key", "owner/repo:master"));
        String seeded = Files.readString(file);
        assertTrue(seeded.contains("from builds owner/repo:master"));
        assertTrue(store.seedCheckOnly("key", null));
        assertEquals(seeded, Files.readString(file));
        assertEquals(
                new UpdaterConfigStore.Policy(true, false), store.snapshot().records().get("key"));
        assertTrue(store.set(true, null, UpdaterConfigStore.Switch.ENABLED, false));
        assertFalse(store.snapshot().enabled());
        assertEquals(
                new UpdaterConfigStore.Policy(true, false), store.snapshot().records().get("key"));
        assertTrue(store.set(false, "key", UpdaterConfigStore.Switch.DOWNLOAD, true));
        assertTrue(store.snapshot().records().get("key").download());
    }

    @Test
    void applyMappingTransfersOnce() throws Exception {
        Path file = directory.resolve("updater.yml");
        var store = open();
        assertTrue(store.set(false, "old%2Dkey", UpdaterConfigStore.Switch.DOWNLOAD, true));
        assertTrue(store.applyMapping("old%2Dkey", "slug1", "owner/repo:master"));
        var snap = store.snapshot();
        assertEquals(new UpdaterConfigStore.Policy(true, true), snap.records().get("slug1"));
        assertFalse(snap.records().containsKey("old%2Dkey"));
        assertTrue(Files.readString(file).contains("from builds owner/repo:master"));
        // write once: a later mapping never rewrites the slug entry
        assertTrue(store.set(false, "slug1", UpdaterConfigStore.Switch.ENABLED, false));
        String before = Files.readString(file);
        assertTrue(store.applyMapping("old%2Dkey", "slug1", "other"));
        assertEquals(before, Files.readString(file));
        assertEquals(
                new UpdaterConfigStore.Policy(false, true),
                store.snapshot().records().get("slug1"));
        // a mapping without an existing legacy entry creates nothing
        assertTrue(store.applyMapping("other", "slug2", "x"));
        assertFalse(store.snapshot().records().containsKey("slug2"));
    }

    @Test
    void newerSchemaIsReadOnly() throws Exception {
        Path file = directory.resolve("updater.yml");
        String content =
                "schema-version: 3\nenabled: true\ndownload: true\n"
                        + "projects:\n  key:\n    enabled: true\n    download: false\n";
        Files.writeString(file, content);
        var ro = UpdaterConfigStore.open(fakePlugin(directory), file);
        assertEquals(AbstractConfigMigrator.Result.READ_ONLY, ro.getMigrationStatus());
        assertTrue(ro.available());
        assertFalse(ro.set(true, null, UpdaterConfigStore.Switch.ENABLED, false));
        assertFalse(ro.seedCheckOnly("key2", null));
        assertFalse(ro.applyMapping("key", "slug", "x"));
        assertEquals(
                new UpdaterConfigStore.Policy(true, false), ro.snapshot().records().get("key"));
        assertEquals(content, Files.readString(file));
        // a read-only store still re-reads plainly on reload
        Files.writeString(file, content + "api:\n  token: tok\n");
        ro.reload();
        assertEquals("tok", ro.getUpdaterToken());
    }

    @Test
    void invalidValueIsUnavailable() throws Exception {
        Files.writeString(
                directory.resolve("updater.yml"),
                "schema-version: 2\nprojects:\n  key:\n    enabled: 'nope'\n");
        var store = open();
        assertFalse(store.available());
        assertEquals(AbstractConfigMigrator.Result.OK, store.getMigrationStatus());
        assertNull(store.snapshot());
    }

    @Test
    void failedSaveKeepsDiskAndSnapshot() throws Exception {
        Path file = directory.resolve("updater.yml");
        var store = open();
        var before = store.snapshot();
        String bytes = Files.readString(file);
        var permissions = Files.getPosixFilePermissions(directory);
        try {
            Files.setPosixFilePermissions(
                    directory,
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE));
            assertFalse(store.set(true, null, UpdaterConfigStore.Switch.ENABLED, false));
            assertSame(before, store.snapshot());
            assertEquals(bytes, Files.readString(file));
        } finally {
            Files.setPosixFilePermissions(directory, permissions);
        }
    }

    @Test
    void reloadRereadsThePolicy() throws Exception {
        Path file = directory.resolve("updater.yml");
        var store = open();
        assertTrue(store.snapshot().enabled());
        assertTrue(store.set(true, null, UpdaterConfigStore.Switch.ENABLED, false));
        assertFalse(store.snapshot().enabled());
        Files.writeString(
                file,
                "schema-version: 2\napi:\n  base-url: https://example.com\n  token: tok\n"
                        + "  mc-version-filter: false\nenabled: true\n");
        store.reload();
        assertTrue(store.snapshot().enabled());
        assertEquals("https://example.com", store.getUpdaterBaseUrl());
        assertEquals("tok", store.getUpdaterToken());
        assertFalse(store.isUpdaterMcVersionFilter());
    }

    private static final class FakePlugin extends PluginBase implements Plugin {
        private final Path folder;
        private final Logger logger = Logger.getLogger("test");

        private FakePlugin(Path folder) {
            this.folder = folder;
        }

        @Override
        public File getDataFolder() {
            return folder.toFile();
        }

        @Override
        public InputStream getResource(String filename) {
            return getClass().getResourceAsStream("/" + filename);
        }

        @Override
        public Logger getLogger() {
            return logger;
        }

        @Override
        public boolean onCommand(
                CommandSender sender, Command command, String label, String[] args) {
            return false;
        }

        @Override
        public List<String> onTabComplete(
                CommandSender sender, Command command, String label, String[] args) {
            return null;
        }

        @Override
        public PluginDescriptionFile getDescription() {
            throw new UnsupportedOperationException();
        }

        @Override
        public PluginMeta getPluginMeta() {
            throw new UnsupportedOperationException();
        }

        @Override
        public FileConfiguration getConfig() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveConfig() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveDefaultConfig() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveResource(String resourcePath, boolean replace) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void reloadConfig() {
            throw new UnsupportedOperationException();
        }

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
        public void onDisable() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void onLoad() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void onEnable() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isNaggable() {
            return false;
        }

        @Override
        public void setNaggable(boolean canNag) {
            throw new UnsupportedOperationException();
        }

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
}
