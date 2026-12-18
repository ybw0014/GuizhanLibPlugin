package net.guizhanss.minecraft.guizhanlib.config.migration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UpdaterConfigMigratorTest {
    @TempDir Path dir;

    private final UpdaterConfigMigrator migrator = new UpdaterConfigMigrator();

    private AbstractConfigMigrator.Result migrate(String updaterContent) throws Exception {
        Path updater = dir.resolve("updater.yml");
        if (updaterContent != null) Files.writeString(updater, updaterContent);
        return migrator.migrate(updater, null);
    }

    @Test
    void migratesV1AndIsIdempotent() throws Exception {
        assertEquals(
                AbstractConfigMigrator.Result.OK,
                migrate(
                        "enable: false\nv2:\n  ybw0014-GuizhanLibPlugin-master: true\n  a.b-c-d: true\n"));
        Path updater = dir.resolve("updater.yml");
        YamlConfiguration result = new YamlConfiguration();
        result.load(updater.toFile());
        assertEquals(2, result.getInt("schema-version"));
        assertFalse(result.getBoolean("enabled"));
        assertTrue(result.getBoolean("projects.ybw0014-GuizhanLibPlugin-master.enabled"));
        // the v2 boolean was a check switch: no automatic downloads were ever granted
        assertFalse(result.getBoolean("projects.ybw0014-GuizhanLibPlugin-master.download"));
        assertTrue(result.getBoolean("projects.a%2Eb-c-d.enabled"));
        assertFalse(result.contains("enable"));
        assertFalse(result.contains("v2"));
        assertFalse(result.contains("lang"));
        String text = Files.readString(updater);
        assertTrue(text.contains("from builds ybw0014/GuizhanLibPlugin:master"));
        assertTrue(text.contains("from builds a.b/c:d"));
        byte[] updaterBytes = Files.readAllBytes(updater);
        assertEquals(AbstractConfigMigrator.Result.OK, migrate(null));
        assertArrayEquals(updaterBytes, Files.readAllBytes(updater));
    }

    @Test
    void createsMissingUpdater() throws Exception {
        assertEquals(AbstractConfigMigrator.Result.OK, migrate(null));
        YamlConfiguration result = new YamlConfiguration();
        Path updater = dir.resolve("updater.yml");
        result.load(updater.toFile());
        assertEquals(2, result.getInt("schema-version"));
        assertTrue(result.getBoolean("enabled"));
        assertTrue(result.getBoolean("download"));
        assertFalse(result.contains("lang"));
    }

    @Test
    void newerSchemaIsReadOnly() throws Exception {
        Path updater = dir.resolve("updater.yml");
        Files.writeString(updater, "schema-version: 3\n");
        byte[] updaterBytes = Files.readAllBytes(updater);
        assertEquals(AbstractConfigMigrator.Result.READ_ONLY, migrate(null));
        assertArrayEquals(updaterBytes, Files.readAllBytes(updater));
    }

    @Test
    void corruptUpdaterIsBackedUp() throws Exception {
        Path updater = dir.resolve("updater.yml");
        Files.writeString(updater, "[[[");
        assertEquals(AbstractConfigMigrator.Result.FAILED, migrate(null));
        assertEquals("[[[", Files.readString(updater));
        assertEquals("[[[", Files.readString(dir.resolve("updater.yml.corrupt-1")));
    }
}
