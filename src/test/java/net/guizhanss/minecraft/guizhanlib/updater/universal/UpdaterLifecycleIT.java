package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.config.UpdaterConfigStore;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Integration gates for the updater lifecycle: real plugin load, policy store creation and self
 * registration; plus a concurrent registration storm against the registry lock.
 */
class UpdaterLifecycleIT {

    private static GuizhanLib plugin;

    @BeforeAll
    static void setUp() {
        MockBukkit.mock();
        // Slimefun is not loaded: RC-37 bytecode expects org.bukkit.Sound as an enum and cannot
        // instantiate on 1.21.11 API; MockBukkit ignores plugin.yml depends, so none is needed
        plugin = MockBukkit.load(GuizhanLib.class);
    }

    @AfterAll
    static void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void releaseBuildDoesNotRegisterSelf() {
        // the plugin.yml version (3.1.0) is semver; only "Build N (git sha)" dev builds
        // register themselves for auto-update
        assertTrue(GuizhanLib.getUniversalUpdater().getRecords().isEmpty());
    }

    @Test
    void updaterInitializedAndPolicySeeded() throws Exception {
        UniversalUpdater updater = GuizhanLib.getUniversalUpdater();

        // MockBukkit loads run with isUnitTest, so the plugin skipped its own wiring;
        // the gate under test is the manual initialize path with a manually opened store
        var store =
                UpdaterConfigStore.open(
                        plugin, plugin.getDataFolder().toPath().resolve("updater.yml"));
        assertTrue(updater.initialize(store));
        assertTrue(
                PlainTextComponentSerializer.plainText()
                        .serialize(updater.list(null).get(0))
                        .startsWith("global"));

        Path policyFile = plugin.getDataFolder().toPath().resolve("updater.yml");
        assertTrue(Files.exists(policyFile));
        String policy = Files.readString(policyFile);
        assertTrue(policy.contains("enabled"));
        assertTrue(policy.contains("download"));

        // self registration through the public entry point
        updater.add(
                plugin,
                new File(plugin.getDataFolder(), "GuizhanLibPlugin.jar"),
                "GuizhanLibPlugin",
                UpdaterConfig.DEFAULT);
        UpdaterRecord self =
                updater.getRecords().stream()
                        .filter(record -> record.displayName().equals("GuizhanLibPlugin"))
                        .findFirst()
                        .orElseThrow();
        assertTrue(self.isSlugAddressed());

        // command surface answers without network on an empty-target miss
        UniversalUpdater.CommandResult miss = updater.check("NoSuchPlugin", null);
        assertFalse(miss.ok());
        assertNotNull(miss.message());
        assertFalse(PlainTextComponentSerializer.plainText().serialize(miss.message()).isBlank());
    }

    @Test
    void registryConcurrentRegistrationStorm() throws Exception {
        UniversalUpdater updater = GuizhanLib.getUniversalUpdater();
        File jar = new File(plugin.getDataFolder(), "GuizhanLibPlugin.jar");

        ExecutorService pool = Executors.newFixedThreadPool(16);
        for (int i = 0; i < 16 * 25; i++) {
            final String slug = i % 2 == 0 ? "GuizhanLibPlugin" : "StormPlugin";
            pool.submit(() -> updater.add(plugin, jar, slug, UpdaterConfig.DEFAULT));
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));

        List<UpdaterRecord> records = updater.getRecords();
        assertEquals(2, records.size());
    }

    @Test
    void initializationCoversRecordsRegisteredConcurrently() throws Exception {
        // a fresh updater so initialize() really runs; registrations race it on other threads
        var fresh = new UniversalUpdater();
        File jar = new File(plugin.getDataFolder(), "storm.jar");
        Path policy = plugin.getDataFolder().toPath().resolve("storm").resolve("updater.yml");
        Files.createDirectories(policy.getParent());
        var store = UpdaterConfigStore.open(plugin, policy);
        var badBase = new UpdaterConfig(false, "ftp://bad.example.com/api");

        ExecutorService pool = Executors.newFixedThreadPool(8);
        var initializing = pool.submit(() -> fresh.initialize(store));
        for (int i = 0; i < 40; i++) {
            final int n = i;
            pool.submit(() -> {
                if (n % 2 == 0) {
                    fresh.add(plugin, jar, "storm" + n, UpdaterConfig.DEFAULT);
                } else {
                    fresh.add(plugin, jar, "bad", "repo", "b" + n, badBase);
                }
            });
        }
        assertTrue(initializing.get(30, TimeUnit.SECONDS));
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));

        // every record was validated exactly once, whichever path took it
        assertEquals(40, fresh.getRecords().size());
        for (UpdaterRecord record : fresh.getRecords()) {
            if (record.owner() != null) {
                assertFalse(record.isUsable(), record.configKey());
            } else {
                assertTrue(record.isUsable(), record.configKey());
            }
        }

        // replacing a bad-base registration resets usability: a fixed base can take effect
        fresh.add(plugin, jar, "bad", "repo", "b1", UpdaterConfig.DEFAULT);
        var replacement =
                fresh.getRecords().stream()
                        .filter(record -> record.owner() != null && record.branch().equals("b1"))
                        .findFirst()
                        .orElseThrow();
        assertTrue(replacement.isUsable());
    }
}
