package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.guizhanss.minecraft.guizhanlib.updater.VersionComparison;
import org.junit.jupiter.api.Test;

class UpdatePassTest {

    @Test
    void comparesDevBuildVersions() {
        // local dev build version vs remote build name (the build-number form)
        assertEquals(
                VersionOrder.Order.NEWER,
                VersionOrder.compare(
                        null,
                        null,
                        "Build 158 (git def)",
                        "GuizhanLibPlugin-Build 157 (git abc).jar",
                        "Build 157 (git abc)"));
        assertEquals(
                VersionOrder.Order.NOT_NEWER,
                VersionOrder.compare(
                        null,
                        null,
                        "Build 156 (git def)",
                        "GuizhanLibPlugin-Build 157 (git abc).jar",
                        "Build 157 (git abc)"));
        assertEquals(
                VersionOrder.Order.UNKNOWN,
                // semver and build numbers are not comparable (conservative, pre-existing
                // semantics)
                VersionOrder.compare(
                        null,
                        "3.2.0",
                        null,
                        "GuizhanLibPlugin-Build 157 (git abc).jar",
                        "Build 157 (git abc)"));
    }

    private static UpdaterRecord slug(String name) {
        return UpdaterRecord.ofSlug(null, new File(name + ".jar"), name, null);
    }

    private static UpdaterRecord builds(String name) {
        return UpdaterRecord.ofBuilds(
                null, new File(name + ".jar"), name, "repo", "main", null, null);
    }

    private static ResourcesApi.Latest latest(String version, String sha, boolean external) {
        return new ResourcesApi.Latest(
                ResourcesApi.LatestStatus.FOUND,
                "id",
                version,
                null,
                "other.jar",
                "file",
                sha,
                external);
    }

    private static ResourcesApi.BatchOutcome outcome(ResourcesApi.BatchStatus status) {
        return new ResourcesApi.BatchOutcome(
                status,
                status == ResourcesApi.BatchStatus.FOUND
                        ? new ResourcesApi.Mapping("mapped", "stable")
                        : null);
    }

    private static final class Fake implements UpdatePass.Services {
        boolean enabled = true,
                download = true,
                pluginEnabled = true,
                commit = true,
                stale,
                prepareFails;
        int prepares, commits, closes, summaries, latestCalls, cancelAt;
        String descriptionVersion = "1.0";
        URI downloadUrl;
        final List<UpdatePass.Result> results = new ArrayList<>(), singles = new ArrayList<>();
        List<UpdatePass.Result> summary;
        final Map<UpdaterRecord, ResourcesApi.Latest> versions = new HashMap<>();
        final Map<UpdaterRecord, UpdatePass.ContextKey> contexts = new HashMap<>();
        final Map<String, ResourcesApi.BatchOutcome> mappings = new HashMap<>();
        final Map<UpdatePass.ContextKey, List<String>> batches = new LinkedHashMap<>();
        final List<String> queries = new ArrayList<>();

        public boolean enabled(UpdaterRecord r) {
            return enabled;
        }

        public boolean downloadEnabled(UpdaterRecord r) {
            return download;
        }

        public boolean pluginEnabled(UpdaterRecord r) {
            return pluginEnabled;
        }

        public UpdatePass.ContextKey context(UpdaterRecord r) {
            return contexts.get(r);
        }

        public Map<String, ResourcesApi.BatchOutcome> resolveBatch(
                UpdatePass.ContextKey c, List<String> keys, UpdateRunGate.Run run) {
            batches.put(c, keys);
            return mappings;
        }

        public void storeMapping(UpdaterRecord r, ResourcesApi.Mapping m) {
            if (m == null) r.markResolution(UpdaterRecord.Resolution.UNRESOLVED);
        }

        public ResourcesApi.Latest latest(
                UpdaterRecord r, String slug, String channel, UpdateRunGate.Run run)
                throws InterruptedException {
            if (++latestCalls == cancelAt) throw new InterruptedException();
            queries.add(slug + ":" + channel);
            return versions.getOrDefault(r, UpdatePassTest.latest("2.0", "hash", false));
        }

        public String descriptionVersion(UpdaterRecord r) {
            return descriptionVersion;
        }

        public URI downloadUrl(UpdaterRecord r, ResourcesApi.Latest l) {
            return downloadUrl;
        }

        public AutoCloseable prepare(UpdaterRecord r, ResourcesApi.Latest l, UpdateRunGate.Run run)
                throws Exception {
            prepares++;
            if (prepareFails) throw new IOException("Bearer signed-secret");
            return () -> closes++;
        }

        public UpdatePass.CommitResult commitIfCurrent(UpdaterRecord r, AutoCloseable p) {
            commits++;
            if (stale) return UpdatePass.CommitResult.STALE;
            return commit ? UpdatePass.CommitResult.PUBLISHED : UpdatePass.CommitResult.REJECTED;
        }

        public void result(UpdatePass.Result r) {
            results.add(r);
        }

        public void single(UpdatePass.Result r) {
            singles.add(r);
        }

        public void summary(List<UpdatePass.Result> r) {
            summaries++;
            summary = r;
        }

        void run(
                UpdatePass.Mode mode,
                boolean globalDownload,
                boolean single,
                UpdaterRecord... records) {
            UpdatePass.run(
                    new UpdatePass.Params(
                            mode, List.of(records), globalDownload, single, this, null));
        }
    }

    @Test
    void fourStatesAndEmptySummary() {
        Fake f = new Fake();
        var a = slug("a");
        var b = slug("b");
        var c = slug("c");
        var d = slug("d");
        f.versions.put(a, latest("1.0", "hash", false));
        f.versions.put(b, latest("unknown", "hash", false));
        f.versions.put(d, latest("2.0", "hash", true));
        f.run(UpdatePass.Mode.AUTO, true, false, a, b, c, d);
        assertEquals(
                List.of(
                        UpdatePass.Status.UP_TO_DATE,
                        UpdatePass.Status.FAILED,
                        UpdatePass.Status.UPDATED,
                        UpdatePass.Status.HAS_UPDATE),
                f.summary.stream().map(UpdatePass.Result::status).toList());
        assertEquals(4, f.summary.size());
        assertEquals(1, f.summaries);
        Fake empty = new Fake();
        empty.run(UpdatePass.Mode.AUTO, true, false);
        assertEquals(0, empty.summary.size());
        assertEquals(1, empty.summaries);
        Fake skipped = new Fake();
        skipped.enabled = false;
        skipped.run(UpdatePass.Mode.AUTO, true, false, a);
        assertTrue(skipped.summary.isEmpty());
    }

    @Test
    void checkResultsCarryVersionsAndUrl() {
        Fake f = new Fake();
        f.downloadUrl = URI.create("https://example.com/download/1");
        var a = slug("a");
        f.versions.put(a, latest("2.0", "hash", false));
        f.run(UpdatePass.Mode.CHECK, true, false, a);
        var result = f.summary.getFirst();
        assertEquals(UpdatePass.Status.HAS_UPDATE, result.status());
        assertEquals("1.0", result.localVersion());
        assertEquals("2.0", result.remoteVersion());
        assertEquals(f.downloadUrl, result.downloadUrl());
    }

    @Test
    void missingProjectAndChannelKeepDistinctReasons() {
        Fake f = new Fake();
        var missingProject = slug("missing-project");
        var missingChannel = slug("missing-channel");
        f.versions.put(
                missingProject,
                new ResourcesApi.Latest(
                        ResourcesApi.LatestStatus.PROJECT_MISSING,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        false));
        f.versions.put(
                missingChannel,
                new ResourcesApi.Latest(
                        ResourcesApi.LatestStatus.CHANNEL_MISSING,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        false));
        f.run(UpdatePass.Mode.CHECK, true, false, missingProject, missingChannel);
        assertEquals(
                List.of(UpdatePass.Reason.PROJECT_MISSING, UpdatePass.Reason.CHANNEL_MISSING),
                f.results.stream().map(UpdatePass.Result::reason).toList());
    }

    @Test
    void customComparatorReplacesBuiltinDetection() {
        Fake f = new Fake();
        f.descriptionVersion = "b123";
        List<String> seen = new ArrayList<>();
        VersionComparison buildOrder =
                (local, remoteVersion, remoteName) -> {
                    seen.add(remoteVersion + "|" + remoteName + "|" + local);
                    return Integer.compare(
                            Integer.parseInt(local.substring(1)),
                            Integer.parseInt(remoteVersion.substring(1)));
                };
        // raw strings reach the comparison: the built-in detection would return UNKNOWN for "b123"
        var newer = UpdaterRecord.ofSlug(null, new File("newer.jar"), "newer", null, buildOrder);
        f.versions.put(
                newer,
                new ResourcesApi.Latest(
                        ResourcesApi.LatestStatus.FOUND,
                        "id",
                        "b124",
                        "n124",
                        "other.jar",
                        "file",
                        "hash",
                        false));
        f.run(UpdatePass.Mode.CHECK, true, false, newer);
        assertEquals(UpdatePass.Status.HAS_UPDATE, f.summary.getFirst().status());
        assertEquals("b124|n124|b123", seen.getFirst());

        var current = UpdaterRecord.ofSlug(null, new File("cur.jar"), "cur", null, buildOrder);
        f.descriptionVersion = "b124";
        f.versions.put(current, latest("b124", "hash", false));
        f.run(UpdatePass.Mode.CHECK, true, false, current);
        assertEquals(UpdatePass.Status.UP_TO_DATE, f.summary.getFirst().status());
    }

    @Test
    void nullComparisonResultIsUndecidable() {
        Fake f = new Fake();
        var undecidable =
                UpdaterRecord.ofSlug(null, new File("und.jar"), "und", null, (l, rv, rn) -> null);
        f.versions.put(undecidable, latest("2.0", "hash", false));
        f.run(UpdatePass.Mode.CHECK, true, false, undecidable);
        assertEquals(UpdatePass.Status.FAILED, f.summary.getFirst().status());
        assertEquals(UpdatePass.Reason.VERSION_UNKNOWN, f.summary.getFirst().reason());
    }

    @Test
    void mappingGroupsAndFailures() {
        Fake f = new Fake();
        var a = builds("a");
        var b = builds("b");
        var c = builds("c");
        var d = builds("d");
        var one = new UpdatePass.ContextKey(URI.create("https://example.com/api/"), "one");
        var two = new UpdatePass.ContextKey(URI.create("https://example.com/api/"), "two");
        var three = new UpdatePass.ContextKey(URI.create("https://other.example/api/"), "one");
        f.contexts.put(a, one);
        f.contexts.put(b, one);
        f.contexts.put(c, two);
        f.contexts.put(d, three);
        f.mappings.put(a.mappingKey(), outcome(ResourcesApi.BatchStatus.FOUND));
        f.mappings.put(b.mappingKey(), outcome(ResourcesApi.BatchStatus.NO_MAPPING));
        f.mappings.put(c.mappingKey(), outcome(ResourcesApi.BatchStatus.UNAVAILABLE));
        f.mappings.put(d.mappingKey(), outcome(ResourcesApi.BatchStatus.INCOMPLETE));
        f.run(UpdatePass.Mode.CHECK, true, false, a, b, c, d);
        assertEquals(3, f.batches.size());
        assertEquals(List.of(a.mappingKey(), b.mappingKey()), f.batches.get(one));
        assertEquals(List.of(c.mappingKey()), f.batches.get(two));
        assertEquals(List.of(d.mappingKey()), f.batches.get(three));
        assertEquals(List.of("mapped:stable"), f.queries);
        assertEquals(UpdaterRecord.Resolution.RESOLVED, a.resolution());
        assertEquals(UpdaterRecord.Resolution.UNRESOLVED, b.resolution());
        assertEquals(UpdaterRecord.Resolution.PENDING, c.resolution());
        assertEquals(
                List.of(
                        nullReason(),
                        UpdatePass.Reason.NO_MAPPING,
                        UpdatePass.Reason.RESOLVE_UNAVAILABLE,
                        UpdatePass.Reason.MAPPING_INCOMPLETE),
                f.results.stream()
                        .map(r -> r.reason() == null ? nullReason() : r.reason())
                        .toList());
    }

    private static UpdatePass.Reason nullReason() {
        return UpdatePass.Reason.DOWNLOAD_DISABLED;
    }

    @Test
    void manualModesAndSafety() {
        Fake f = new Fake();
        f.enabled = false;
        f.download = false;
        var a = slug("a");
        f.run(UpdatePass.Mode.DOWNLOAD, false, false, a);
        assertEquals(UpdatePass.Status.UPDATED, f.results.getFirst().status());
        assertEquals(1, f.commits);
        Fake check = new Fake();
        check.run(UpdatePass.Mode.CHECK, true, true, slug("a"), slug("b"));
        assertEquals(0, check.prepares);
        assertEquals(0, check.commits);
        assertEquals(0, check.closes);
        assertEquals(2, check.singles.size());
        assertEquals(1, check.summaries);
        assertTrue(
                check.results.stream().allMatch(r -> r.status() == UpdatePass.Status.HAS_UPDATE));
        Fake safety = new Fake();
        var external = slug("external");
        var noHash = slug("nohash");
        safety.versions.put(external, latest("2.0", "hash", true));
        safety.versions.put(noHash, latest("2.0", " ", false));
        safety.run(UpdatePass.Mode.DOWNLOAD, true, false, external, noHash);
        assertEquals(
                List.of(UpdatePass.Reason.EXTERNAL, UpdatePass.Reason.CHECKSUM_MISSING),
                safety.results.stream().map(UpdatePass.Result::reason).toList());
        assertEquals(0, safety.prepares);
        for (var mode :
                List.of(UpdatePass.Mode.CHECK, UpdatePass.Mode.DOWNLOAD, UpdatePass.Mode.AUTO)) {
            Fake checkExternal = new Fake();
            var externalNoHash = slug("external-no-hash");
            checkExternal.versions.put(externalNoHash, latest("2.0", null, true));
            checkExternal.run(mode, true, false, externalNoHash);
            assertEquals(UpdatePass.Status.HAS_UPDATE, checkExternal.results.getFirst().status());
            assertEquals(UpdatePass.Reason.EXTERNAL, checkExternal.results.getFirst().reason());
            assertEquals(0, checkExternal.prepares);
            assertEquals(0, checkExternal.commits);
            Fake internalNoHash = new Fake();
            var internalNoHashRecord = slug("internal-no-hash");
            internalNoHash.versions.put(internalNoHashRecord, latest("2.0", null, false));
            internalNoHash.run(mode, true, false, internalNoHashRecord);
            if (mode == UpdatePass.Mode.CHECK) {
                assertEquals(
                        UpdatePass.Status.HAS_UPDATE, internalNoHash.results.getFirst().status());
                assertEquals(null, internalNoHash.results.getFirst().reason());
            } else {
                assertEquals(UpdatePass.Status.FAILED, internalNoHash.results.getFirst().status());
                assertEquals(
                        UpdatePass.Reason.CHECKSUM_MISSING,
                        internalNoHash.results.getFirst().reason());
            }
            assertEquals(0, internalNoHash.prepares);
            assertEquals(0, internalNoHash.commits);
        }
    }

    @Test
    void prepareAndCommitOutcomes() {
        Fake f = new Fake();
        f.prepareFails = true;
        var logger = java.util.logging.Logger.getLogger("GuizhanLibPlugin");
        var messages = new ArrayList<String>();
        var handler =
                new java.util.logging.Handler() {
                    @Override
                    public void publish(java.util.logging.LogRecord record) {
                        messages.add(record.getMessage());
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        var oldLevel = logger.getLevel();
        logger.addHandler(handler);
        logger.setLevel(java.util.logging.Level.FINE);
        try {
            f.run(UpdatePass.Mode.DOWNLOAD, true, false, slug("a"));
        } finally {
            logger.removeHandler(handler);
            logger.setLevel(oldLevel);
        }
        assertEquals(UpdatePass.Reason.PREPARE_FAILED, f.results.getFirst().reason());
        assertEquals(0, f.commits);
        assertTrue(messages.stream().anyMatch(message -> message.contains("IOException")));
        assertTrue(messages.stream().noneMatch(message -> message.contains("signed-secret")));
        Fake denied = new Fake();
        denied.commit = false;
        denied.run(UpdatePass.Mode.DOWNLOAD, true, false, slug("b"));
        assertEquals(UpdatePass.Reason.COMMIT_FAILED, denied.results.getFirst().reason());
        assertEquals(1, denied.closes);
        Fake stale = new Fake();
        stale.stale = true;
        stale.run(UpdatePass.Mode.DOWNLOAD, true, false, slug("stale"));
        assertEquals(UpdatePass.Reason.COMMIT_STALE, stale.results.getFirst().reason());
        assertEquals(1, stale.closes);
        Fake success = new Fake();
        success.run(UpdatePass.Mode.DOWNLOAD, true, false, slug("c"));
        assertEquals(UpdatePass.Status.UPDATED, success.results.getFirst().status());
        assertEquals(1, success.closes);
    }

    @Test
    void interruptionStopsPassAndKeepsCompletedResults() {
        Fake f = new Fake();
        f.cancelAt = 2;
        try {
            f.run(UpdatePass.Mode.CHECK, true, true, slug("a"), slug("b"), slug("c"));
            assertEquals(2, f.latestCalls);
            assertEquals(1, f.summary.size());
            assertEquals(1, f.singles.size());
            assertEquals(1, f.summaries);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
