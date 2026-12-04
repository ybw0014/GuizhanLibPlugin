package net.guizhanss.minecraft.guizhanlib.config.migration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainConfigMigratorTest {
    @TempDir Path directory;

    private final MainConfigMigrator migrator = new MainConfigMigrator();

    @Test
    void migratesOldBooleans() throws Exception {
        Path file = directory.resolve("config.yml");
        for (boolean value : new boolean[] {false, true}) {
            Files.writeString(file, "auto-update: " + value + "\n");
            assertEquals(AbstractConfigMigrator.Result.OK, migrator.migrate(file, null));
            var yaml = new YamlConfiguration();
            yaml.load(file.toFile());
            assertEquals(value, yaml.get("auto-update.enabled"));
            assertEquals(true, yaml.get("auto-update.download"));
            assertEquals(MainConfigMigrator.SCHEMA_VERSION, yaml.getInt("schema-version"));
        }
    }

    @Test
    void promotesUpdaterLanguageToTopLevel() throws Exception {
        Path file = directory.resolve("config.yml");
        Files.writeString(file, "updater:\n  lang: zh_CN\n  base-url: ''\n");
        assertEquals(AbstractConfigMigrator.Result.OK, migrator.migrate(file, null));
        var yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        assertEquals("zh_cn", yaml.getString("lang"));
        assertFalse(yaml.contains("updater"));
        assertFalse(Files.readString(file).contains("updater:"));
        Files.writeString(file, "updater:\n  lang: en_US\n");
        migrator.migrate(file, null);
        yaml.load(file.toFile());
        assertEquals("en", yaml.getString("lang"));
    }

    @Test
    void v2LayoutIsNotRewritten() throws Exception {
        Path file = directory.resolve("config.yml");
        String text =
                "# preserve this comment\nschema-version: 2\n"
                        + "auto-update:\n  enabled: false\n  download: true\n";
        Files.writeString(file, text);
        assertEquals(AbstractConfigMigrator.Result.OK, migrator.migrate(file, null));
        assertEquals(text, Files.readString(file));
    }

    @Test
    void v1ObjectLayoutGetsSchemaVersion() throws Exception {
        Path file = directory.resolve("config.yml");
        String text = "# preserve this comment\nauto-update:\n  enabled: false\n  download: true\n";
        Files.writeString(file, text);
        assertEquals(AbstractConfigMigrator.Result.OK, migrator.migrate(file, null));
        assertTrue(Files.readString(file).startsWith("# preserve this comment\n"));
        assertTrue(Files.readString(file).contains("schema-version: 2"));
        assertTrue(Files.readString(file).contains("enabled: false"));
    }

    @Test
    void corruptFileIsPreservedAndDisabled() throws Exception {
        Path file = directory.resolve("config.yml");
        byte[] bytes = "auto-update: [broken\n".getBytes();
        Files.write(file, bytes);
        assertEquals(AbstractConfigMigrator.Result.FAILED, migrator.migrate(file, null));
        assertArrayEquals(bytes, Files.readAllBytes(directory.resolve("config.yml.corrupt-1")));
        var yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        assertEquals(false, yaml.get("auto-update.enabled"));
    }

    @Test
    void failedSaveDoesNotPublishSuccess() throws Exception {
        Path file = directory.resolve("config.yml");
        Files.writeString(file, "auto-update: false\n");
        var permissions = Files.getPosixFilePermissions(directory);
        try {
            Files.setPosixFilePermissions(
                    directory,
                    Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_EXECUTE));
            assertEquals(AbstractConfigMigrator.Result.FAILED, migrator.migrate(file, null));
            assertEquals("auto-update: false\n", Files.readString(file));
        } finally {
            Files.setPosixFilePermissions(directory, permissions);
        }
    }
}
