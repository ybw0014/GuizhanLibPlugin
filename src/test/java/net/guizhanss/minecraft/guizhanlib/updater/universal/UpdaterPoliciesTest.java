package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import net.guizhanss.minecraft.guizhanlib.config.UpdaterConfigStore;
import org.junit.jupiter.api.Test;

/** Policy-key fallback for v2-migrated {@code projects} entries, and policy defaults. */
class UpdaterPoliciesTest {

    private static UpdaterRecord builds(String owner, String repo, String branch) {
        return UpdaterRecord.ofBuilds(null, new File("test.jar"), owner, repo, branch, null, null);
    }

    private static Map<String, UpdaterConfigStore.Policy> policies(String... keys) {
        Map<String, UpdaterConfigStore.Policy> map = new LinkedHashMap<>();
        for (String key : keys) {
            map.put(key, new UpdaterConfigStore.Policy(false, false));
        }
        return map;
    }

    private static UpdaterConfigStore.Snapshot snapshot(
            Map<String, UpdaterConfigStore.Policy> legacy,
            Map<String, UpdaterConfigStore.Policy> identities) {
        return new UpdaterConfigStore.Snapshot(true, true, legacy, identities);
    }

    @Test
    void unmappedLegacyFallsBackToLiteralKey() {
        UpdaterRecord record = builds("a-b", "c", "d");
        assertEquals("a%2Db-c-d", UpdaterPolicies.effectiveKey(record, Map.of()));
        assertEquals("a-b-c-d", UpdaterPolicies.effectiveKey(record, policies("a-b-c-d")));
    }

    @Test
    void identityEntryWinsOverCollidingLegacyKey() {
        UpdaterRecord record = builds("a-b", "c", "d");
        var legacy = policies("a-b-c-d");
        legacy.put("a-b-c-d", new UpdaterConfigStore.Policy(false, false));
        var identities = Map.of("a%2Db-c-d", new UpdaterConfigStore.Policy(true, true));
        var snap = snapshot(legacy, identities);
        assertEquals("a%2Db-c-d", UpdaterPolicies.effectiveKey(record, snap));
        assertEquals(
                new UpdaterConfigStore.Policy(true, true), UpdaterPolicies.policy(record, snap));
    }

    @Test
    void currentEscapedConfigKeyIsMatched() {
        UpdaterRecord record = builds("a-b", "c", "d");
        var snap =
                snapshot(
                        Map.of(), Map.of("a%2Db-c-d", new UpdaterConfigStore.Policy(false, false)));
        assertEquals("a%2Db-c-d", UpdaterPolicies.effectiveKey(record, snap));
    }

    @Test
    void dottedLegacyKeyIsMatched() {
        UpdaterRecord record = builds("a-b.c", "d", "e");
        // the migration escapes the dot of the literal key; configKey escapes dashes too
        assertEquals("a-b%2Ec-d-e", UpdaterPolicies.effectiveKey(record, policies("a-b%2Ec-d-e")));
    }

    @Test
    void resolvedRecordFallsBackToLegacyPolicy() {
        UpdaterRecord record = builds("a-b", "c", "d");
        record.resolve("GuizhanLibPlugin", null);
        // resolution changes the address, not the stored policy: until a slug entry exists the
        // legacy entry stays effective, including one with downloads disabled
        assertEquals("a-b-c-d", UpdaterPolicies.effectiveKey(record, policies("a-b-c-d")));
        var policy = UpdaterPolicies.policy(record, policies("a-b-c-d"));
        assertEquals(false, policy.download());
    }

    @Test
    void resolvedRecordNeverAdoptsSlugPolicyKey() {
        UpdaterRecord record = builds("a-b", "c", "d");
        record.resolve("GuizhanLibPlugin", null);
        // resolution changes the API address, not this record's policy anchor
        assertEquals(
                "a%2Db-c-d", UpdaterPolicies.effectiveKey(record, policies("GuizhanLibPlugin")));
    }

    @Test
    void identityBoundWriteKeyIsNotSharedByCollidingBuildsRecords() {
        UpdaterRecord first = builds("a", "b-c", "d");
        UpdaterRecord second = builds("a-b", "c", "d");
        assertNotEquals(first.configKey(), second.configKey());
        var legacy = new LinkedHashMap<String, UpdaterConfigStore.Policy>();
        legacy.put("a-b-c-d", new UpdaterConfigStore.Policy(true, true));
        var identities = Map.of(first.configKey(), new UpdaterConfigStore.Policy(true, true));
        var snap = snapshot(legacy, identities);
        assertEquals(
                new UpdaterConfigStore.Policy(true, true),
                UpdaterPolicies.policy(first, snap, java.util.List.of(first, second)));
        assertEquals(
                new UpdaterConfigStore.Policy(false, false),
                UpdaterPolicies.policy(second, snap, java.util.List.of(first, second)));
    }

    @Test
    void ambiguousLegacyKeyDeniesDownloadForBothRecords() {
        UpdaterRecord first = builds("a", "b-c", "d");
        UpdaterRecord second = builds("a-b", "c", "d");
        Map<String, UpdaterConfigStore.Policy> entries = policies("a-b-c-d");
        entries.put("a-b-c-d", new UpdaterConfigStore.Policy(true, true));
        assertEquals(
                new UpdaterConfigStore.Policy(false, false),
                UpdaterPolicies.policy(first, entries, java.util.List.of(first, second)));
        assertEquals(
                new UpdaterConfigStore.Policy(false, false),
                UpdaterPolicies.policy(second, entries, java.util.List.of(first, second)));
    }

    @Test
    void legacyEntryNeverAuthorizesDownload() {
        UpdaterRecord record = builds("a-b", "c", "d");
        Map<String, UpdaterConfigStore.Policy> entries =
                Map.of("a-b-c-d", new UpdaterConfigStore.Policy(true, true));
        assertEquals(
                new UpdaterConfigStore.Policy(true, false),
                UpdaterPolicies.policy(record, entries));
    }

    @Test
    void literalPercentBranchMatchesItsOwnLegacyKeyOnly() {
        UpdaterRecord record =
                UpdaterRecord.ofBuilds(
                        null,
                        new File("test.jar"),
                        "owner",
                        "repo",
                        "release%2D1",
                        new UpdaterConfig(true, null),
                        null);
        Map<String, UpdaterConfigStore.Policy> entries = new LinkedHashMap<>();
        entries.put("owner-repo-release%2D1", new UpdaterConfigStore.Policy(false, false));
        entries.put("owner-repo-release%252D1", new UpdaterConfigStore.Policy(true, true));
        assertEquals("owner-repo-release%2D1", UpdaterPolicies.effectiveKey(record, entries));
        assertEquals(
                new UpdaterConfigStore.Policy(false, false),
                UpdaterPolicies.policy(record, entries));
    }

    @Test
    void checkOnlyRecordDefaultsToNoDownload() {
        UpdaterRecord record =
                UpdaterRecord.ofBuilds(
                        null,
                        new File("test.jar"),
                        "a",
                        "b",
                        "c",
                        new UpdaterConfig(true, null),
                        null);
        // no policy entry yet: a checkOnly registration must not download
        assertEquals(
                new UpdaterConfigStore.Policy(true, false),
                UpdaterPolicies.policy(record, Map.of()));
        UpdaterRecord normal =
                UpdaterRecord.ofBuilds(
                        null,
                        new File("test.jar"),
                        "a",
                        "b",
                        "c",
                        new UpdaterConfig(false, null),
                        null);
        assertEquals(
                new UpdaterConfigStore.Policy(true, true),
                UpdaterPolicies.policy(normal, Map.of()));
    }
}
