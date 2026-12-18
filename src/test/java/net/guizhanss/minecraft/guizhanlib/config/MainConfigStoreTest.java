package net.guizhanss.minecraft.guizhanlib.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.config.migration.AbstractConfigMigrator;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class MainConfigStoreTest {

    @Test
    void readOnlyMigrationKeepsFileAndReadsValues() throws Exception {
        MockBukkit.mock();
        try {
            GuizhanLib plugin = MockBukkit.load(GuizhanLib.class);
            var config = plugin.getDataFolder().toPath().resolve("config.yml");
            Files.createDirectories(config.getParent());
            String contents = "auto-update.enabled: true\nauto-update.download: true\n";
            Files.writeString(config, contents);
            byte[] before = Files.readAllBytes(config);
            var store = MainConfigStore.open(plugin, AbstractConfigMigrator.Result.READ_ONLY);
            assertTrue(store.isSelfUpdateEnabled());
            assertTrue(store.isSelfUpdateDownload());
            store.reload();
            assertTrue(store.isSelfUpdateEnabled());
            assertTrue(store.isSelfUpdateDownload());
            assertArrayEquals(before, Files.readAllBytes(config));
        } finally {
            MockBukkit.unmock();
        }
    }

    @Test
    void failedMigrationDisablesSelfUpdateInOpenAndReload() throws Exception {
        MockBukkit.mock();
        try {
            GuizhanLib plugin = MockBukkit.load(GuizhanLib.class);
            var config = plugin.getDataFolder().toPath().resolve("config.yml");
            Files.createDirectories(config.getParent());
            Files.writeString(config, "auto-update: false\n");
            var store = MainConfigStore.open(plugin, AbstractConfigMigrator.Result.FAILED);
            assertFalse(store.isSelfUpdateEnabled());
            assertFalse(store.isSelfUpdateDownload());
            // reload must keep the migration-failed safety even if the readable file asks for it
            Files.writeString(config, "auto-update.enabled: true\nauto-update.download: true\n");
            store.reload();
            assertFalse(store.isSelfUpdateEnabled());
            assertFalse(store.isSelfUpdateDownload());
        } finally {
            MockBukkit.unmock();
        }
    }
}
