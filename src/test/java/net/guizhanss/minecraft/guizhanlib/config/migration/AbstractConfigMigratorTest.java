package net.guizhanss.minecraft.guizhanlib.config.migration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AbstractConfigMigratorTest {
    @TempDir Path directory;

    private static final class TestMigrator extends AbstractConfigMigrator {
        private final int version;

        TestMigrator(int version) {
            this.version = version;
        }

        @Override
        protected int currentVersion() {
            return version;
        }
    }

    private YamlConfiguration load(Path file) throws Exception {
        var yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        return yaml;
    }

    @Test
    void chainsMultipleSteps() throws Exception {
        Path file = directory.resolve("config.yml");
        Files.writeString(file, "schema-version: 1\nold: hello\n");
        TestMigrator migrator = new TestMigrator(3);
        migrator.addMigration(1, 2, b -> b.move("old", "mid"));
        migrator.addMigration(2, 3, b -> b.move("mid", "new"));
        assertEquals(AbstractConfigMigrator.Result.OK, migrator.migrate(file, null));
        var yaml = load(file);
        assertEquals("hello", yaml.get("new"));
        assertNull(yaml.get("mid"));
        assertEquals(3, yaml.getInt("schema-version"));
    }

    @Test
    void missingPathIsDeniedWithoutTouchingTheFile() throws Exception {
        Path file = directory.resolve("config.yml");
        byte[] bytes = "schema-version: 1\nold: hello\n".getBytes();
        Files.write(file, bytes);
        TestMigrator migrator = new TestMigrator(3);
        migrator.addMigration(2, 3, b -> b.move("old", "new"));
        var result = migrator.migrate(file, null);
        assertEquals(AbstractConfigMigrator.Result.FAILED, result);
        assertArrayEquals(bytes, Files.readAllBytes(file));
    }

    @Test
    void failingStepDeniesAndKeepsFile() throws Exception {
        Path file = directory.resolve("config.yml");
        byte[] bytes = "schema-version: 1\nold: hello\n".getBytes();
        Files.write(file, bytes);
        TestMigrator migrator = new TestMigrator(2);
        migrator.addMigration(
                1,
                2,
                b -> {
                    throw new IllegalStateException("boom");
                });
        var result = migrator.migrate(file, null);
        assertEquals(AbstractConfigMigrator.Result.FAILED, result);
        assertArrayEquals(bytes, Files.readAllBytes(file));
    }

    @Test
    void operationsFollowTheDocumentedSemantics() throws Exception {
        Path file = directory.resolve("config.yml");
        Files.writeString(file, "schema-version: 1\nsrc: 1\ndst: keep\nsection:\n  a: 1\n  b: 2\n");
        TestMigrator migrator = new TestMigrator(2);
        migrator.addMigration(
                1,
                2,
                b ->
                        b.move("missing", "x")
                                .move("src", "dst")
                                .transform("dst", value -> "t:" + value)
                                .transform("absent", value -> "t")
                                .remove("section"));
        assertEquals(AbstractConfigMigrator.Result.OK, migrator.migrate(file, null));
        var yaml = load(file);
        assertEquals("t:1", yaml.get("dst"));
        assertNull(yaml.get("x"));
        assertNull(yaml.get("absent"));
        assertNull(yaml.get("section"));
    }

    @Test
    void duplicateFromVersionIsRejected() {
        TestMigrator migrator = new TestMigrator(2);
        migrator.addMigration(1, 2, b -> {});
        assertThrows(IllegalArgumentException.class, () -> migrator.addMigration(1, 2, b -> {}));
    }

    @Test
    void nonIncreasingJumpIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new TestMigrator(2).addMigration(2, 1, b -> {}));
    }

    @Test
    void jumpBeyondCurrentVersionIsDenied() throws Exception {
        Path file = directory.resolve("config.yml");
        Files.writeString(file, "schema-version: 1\nold: hello\n");
        TestMigrator migrator = new TestMigrator(2);
        migrator.addMigration(1, 3, b -> b.move("old", "new"));
        var result = migrator.migrate(file, null);
        assertEquals(AbstractConfigMigrator.Result.FAILED, result);
    }
}
