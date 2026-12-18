package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import org.junit.jupiter.api.Test;

class UpdaterRecordTest {
    private static UpdaterRecord builds(String owner, String repo, String branch) {
        return UpdaterRecord.ofBuilds(null, new File("test.jar"), owner, repo, branch, null, null);
    }

    @Test
    void fieldBoundariesAreUnambiguous() {
        var first = builds("a-b", "c", "d");
        var second = builds("a", "b-c", "d");
        assertNotEquals(first.configKey(), second.configKey());
        assertNotEquals(first.identity(), second.identity());
    }

    @Test
    void keysEscapeFieldsAndPreserveMappingKey() {
        var slug = UpdaterRecord.ofSlug(null, new File("test.jar"), "a-b.c%", null);
        assertEquals("a%2Db%2Ec%25", slug.configKey());
        assertFalse(slug.configKey().contains("-"));
        var builds = builds("a-b.c%", "r.e%p-o", "b-r");
        assertEquals("a%2Db%2Ec%25-r%2Ee%25p%2Do-b%2Dr", builds.configKey());
        assertEquals(2, builds.configKey().chars().filter(c -> c == '-').count());
        assertEquals("a-b.c%/r.e%p-o:b-r", builds.mappingKey());
        assertEquals("owner-repo-branch", builds("owner", "repo", "branch").configKey());
    }

    @Test
    void usableFlagTracksValidation() {
        UpdaterRecord record = builds("a", "b", "c");
        assertTrue(record.isUsable());
        record.markUnusable();
        assertFalse(record.isUsable());
        // a replacement record starts usable again, so a fixed base-url can take effect
        assertTrue(builds("a", "b", "c").isUsable());
    }

    @Test
    void identicalRegistrationKeepsRecord() {
        var registry = new UpdaterRegistry();
        var file = new File("test.jar");
        assertEquals(
                UpdaterRegistry.Outcome.ADDED,
                registry.add(UpdaterRecord.ofSlug(null, file, "slug", null)));
        var old = registry.snapshot().getFirst();
        old.resolve("project", "channel");
        assertEquals(
                UpdaterRegistry.Outcome.SAME,
                registry.add(UpdaterRecord.ofSlug(null, file, "slug", null)));
        assertSame(old, registry.snapshot().getFirst());
        assertEquals(UpdaterRecord.Resolution.RESOLVED, old.resolution());
    }

    @Test
    void replacementStartsPending() {
        var registry = new UpdaterRegistry();
        var file = new File("test.jar");
        assertEquals(
                UpdaterRegistry.Outcome.ADDED,
                registry.add(UpdaterRecord.ofSlug(null, file, "slug", null)));
        var old = registry.snapshot().getFirst();
        old.resolve("project", "channel");
        assertEquals(
                UpdaterRegistry.Outcome.REPLACED,
                registry.add(UpdaterRecord.ofSlug(null, file, "slug", null, (l, rv, rn) -> 0)));
        var replacement = registry.snapshot().getFirst();
        assertNotSame(old, replacement);
        assertEquals(UpdaterRecord.Resolution.PENDING, replacement.resolution());
        assertNull(replacement.resolvedSlug());
        assertNull(replacement.resolvedChannel());
    }

    @Test
    void defaultRegistrationKeepsComparison() {
        var registry = new UpdaterRegistry();
        var file = new File("test.jar");
        var custom =
                UpdaterRecord.ofSlug(null, file, "slug", UpdaterConfig.DEFAULT, (l, rv, rn) -> 0);
        assertEquals(UpdaterRegistry.Outcome.ADDED, registry.add(custom));
        var incumbent = registry.snapshot().getFirst();
        assertEquals(
                UpdaterRegistry.Outcome.SAME,
                registry.add(UpdaterRecord.ofSlug(null, file, "slug", UpdaterConfig.DEFAULT)));
        assertSame(incumbent, registry.snapshot().getFirst());
    }

    @Test
    void comparisonRegistrationReplacesPlainRecord() {
        var registry = new UpdaterRegistry();
        var file = new File("test.jar");
        assertEquals(
                UpdaterRegistry.Outcome.ADDED,
                registry.add(UpdaterRecord.ofSlug(null, file, "slug", UpdaterConfig.DEFAULT)));
        var plain = registry.snapshot().getFirst();
        assertEquals(
                UpdaterRegistry.Outcome.REPLACED,
                registry.add(
                        UpdaterRecord.ofSlug(
                                null, file, "slug", UpdaterConfig.DEFAULT, (l, rv, rn) -> 0)));
        assertNotSame(plain, registry.snapshot().getFirst());
    }

    @Test
    void defaultRegistrationStillReplacesChangedConfig() {
        // fixing a broken custom base-url with the defaults must stay a replacement
        var registry = new UpdaterRegistry();
        var file = new File("test.jar");
        var broken = new UpdaterConfig(false, "https://bad.example/api/");
        assertEquals(
                UpdaterRegistry.Outcome.ADDED,
                registry.add(UpdaterRecord.ofSlug(null, file, "slug", broken)));
        assertEquals(
                UpdaterRegistry.Outcome.REPLACED,
                registry.add(UpdaterRecord.ofSlug(null, file, "slug", UpdaterConfig.DEFAULT)));
    }
}
