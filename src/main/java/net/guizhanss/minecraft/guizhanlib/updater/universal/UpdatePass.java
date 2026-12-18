package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import net.guizhanss.minecraft.guizhanlib.updater.VersionComparison;

/** Processes one selection of registered targets and reports its outcomes. */
final class UpdatePass {
    /** Automatic policy-driven, manual check, or manual download operation. */
    enum Mode {
        AUTO,
        CHECK,
        DOWNLOAD
    }

    /** Per-target outcome categories. */
    enum Status {
        UP_TO_DATE,
        FAILED,
        UPDATED,
        HAS_UPDATE
    }

    /** Reasons for failure or for not downloading an available update. */
    enum Reason {
        NO_MAPPING,
        MAPPING_INCOMPLETE,
        RESOLVE_UNAVAILABLE,
        LATEST_FAILED,
        PROJECT_MISSING,
        CHANNEL_MISSING,
        VERSION_UNKNOWN,
        EXTERNAL,
        CHECKSUM_MISSING,
        DOWNLOAD_DISABLED,
        PREPARE_FAILED,
        COMMIT_FAILED,
        COMMIT_STALE
    }

    /** Outcome of the guarded publication step. */
    enum CommitResult {
        PUBLISHED,
        REJECTED,
        STALE
    }

    /**
     * Grouping key for requests sharing an API origin and credentials.
     *
     * @param base API base URI
     * @param token optional bearer token
     */
    record ContextKey(URI base, @Nullable String token) {}

    /**
     * Outcome for one selected registration.
     *
     * @param record target registration
     * @param status outcome category
     * @param reason optional failure or download-suppression reason
     * @param remoteVersion reported version of the available update, null unless known
     * @param localVersion version of the installed jar, null unless known
     * @param downloadUrl direct download URL for the update, null when unavailable
     */
    record Result(
            UpdaterRecord record,
            Status status,
            @Nullable Reason reason,
            @Nullable String remoteVersion,
            @Nullable String localVersion,
            @Nullable URI downloadUrl) {

        Result(UpdaterRecord record, Status status, @Nullable Reason reason) {
            this(record, status, reason, null, null, null);
        }
    }

    /** Policy, transport, publication, and reporting operations needed by a pass. */
    interface Services {
        /**
         * Reports whether automatic checking is enabled.
         *
         * @param record target registration
         * @return whether automatic checking is enabled for the target
         */
        boolean enabled(UpdaterRecord record);

        /**
         * Reports whether automatic downloads are enabled.
         *
         * @param record target registration
         * @return whether automatic downloads are enabled for the target
         */
        boolean downloadEnabled(UpdaterRecord record);

        /**
         * Reports whether the plugin can currently be checked.
         *
         * @param record target registration
         * @return whether the plugin can currently be checked
         */
        boolean pluginEnabled(UpdaterRecord record);

        /**
         * Returns the grouping key for mapping requests.
         *
         * @param record target registration
         * @return grouping key for its mapping requests
         */
        ContextKey context(UpdaterRecord record);

        /**
         * Resolves legacy mapping keys for a shared context.
         *
         * @param context request grouping key
         * @param keys distinct mapping keys
         * @param run active run lease
         * @return per-key mapping outcomes
         * @throws Exception if resolution fails
         */
        Map<String, ResourcesApi.BatchOutcome> resolveBatch(
                ContextKey context, List<String> keys, UpdateRunGate.Run run) throws Exception;

        /**
         * Persists or marks the result of an explicit mapping lookup.
         *
         * @param record target registration
         * @param mapping resolved address, or null for an explicit absence
         */
        void storeMapping(UpdaterRecord record, @Nullable ResourcesApi.Mapping mapping);

        /**
         * Looks up the latest candidate for a target.
         *
         * @param record target registration
         * @param slug resolved project slug
         * @param channel optional resolved channel
         * @param run active run lease
         * @return candidate metadata or failure status
         * @throws Exception if lookup fails
         */
        ResourcesApi.Latest latest(
                UpdaterRecord record,
                @Nullable String slug,
                @Nullable String channel,
                UpdateRunGate.Run run)
                throws Exception;

        /**
         * Builds the direct download URL for a candidate.
         *
         * @param record target registration
         * @param latest candidate metadata
         * @return direct download URL, or null when it cannot be constructed
         */
        @Nullable URI downloadUrl(UpdaterRecord record, ResourcesApi.Latest latest);

        /**
         * Returns the installed plugin description version.
         *
         * @param record target registration
         * @return installed plugin description version
         */
        String descriptionVersion(UpdaterRecord record);

        /**
         * Stages a candidate for possible publication.
         *
         * @param record target registration
         * @param latest candidate metadata
         * @param run active run lease
         * @return staged candidate to close after use
         * @throws Exception if staging fails
         */
        AutoCloseable prepare(
                UpdaterRecord record, ResourcesApi.Latest latest, UpdateRunGate.Run run)
                throws Exception;

        /**
         * Publishes only if the registration and applicable conditions remain current.
         *
         * @param record target registration
         * @param prepared staged candidate
         * @return publication outcome distinguishing stale registration from rejection
         * @throws Exception if publication fails
         */
        CommitResult commitIfCurrent(UpdaterRecord record, AutoCloseable prepared) throws Exception;

        /**
         * Reports a per-target outcome.
         *
         * @param result target outcome
         */
        void result(Result result);

        /**
         * Reports the detailed outcome for a single-target pass.
         *
         * @param result target outcome
         */
        void single(Result result);

        /**
         * Reports completed outcomes, including after interruption.
         *
         * @param results completed outcomes
         */
        void summary(List<Result> results);
    }

    /**
     * Inputs for one pass.
     *
     * @param mode requested operation
     * @param selectedRecords registration snapshot
     * @param globalDownload whether automatic downloads are globally enabled
     * @param single whether to report a single-target detail
     * @param services policy, transport, and reporting operations
     * @param run active run lease
     */
    record Params(
            Mode mode,
            List<UpdaterRecord> selectedRecords,
            boolean globalDownload,
            boolean single,
            Services services,
            UpdateRunGate.Run run) {}

    /**
     * Checks selected targets and summarizes completed results even when interrupted.
     *
     * @param params pass inputs
     */
    static void run(Params params) {
        Services services = params.services();
        List<Result> results = new ArrayList<>();
        try {
            List<UpdaterRecord> selected = new ArrayList<>();
            Map<ContextKey, List<UpdaterRecord>> groups = new LinkedHashMap<>();
            for (UpdaterRecord record : params.selectedRecords()) {
                checkInterrupted();
                if ((params.mode() == Mode.AUTO && !services.enabled(record))
                        || !services.pluginEnabled(record)) continue;
                selected.add(record);
                if (!record.isSlugAddressed()
                        && record.resolution() == UpdaterRecord.Resolution.PENDING) {
                    groups.computeIfAbsent(services.context(record), ignored -> new ArrayList<>())
                            .add(record);
                }
            }
            Map<UpdaterRecord, Reason> mappingFailures = new LinkedHashMap<>();
            for (var group : groups.entrySet()) {
                checkInterrupted();
                Map<String, ResourcesApi.BatchOutcome> outcomes;
                try {
                    outcomes =
                            services.resolveBatch(
                                    group.getKey(),
                                    group.getValue().stream()
                                            .map(UpdaterRecord::mappingKey)
                                            .distinct()
                                            .toList(),
                                    params.run());
                    checkInterrupted();
                } catch (InterruptedException | CancellationException ex) {
                    throw ex;
                } catch (Exception ex) {
                    logFailure(group.getValue().getFirst(), "mapping lookup", ex);
                    checkInterrupted();
                    outcomes = Map.of();
                }
                for (UpdaterRecord record : group.getValue()) {
                    var outcome = outcomes.get(record.mappingKey());
                    if (outcome == null) {
                        mappingFailures.put(record, Reason.RESOLVE_UNAVAILABLE);
                        continue;
                    }
                    switch (outcome.status()) {
                        case FOUND -> {
                            if (outcome.mapping() == null)
                                mappingFailures.put(record, Reason.MAPPING_INCOMPLETE);
                            else {
                                services.storeMapping(record, outcome.mapping());
                                record.resolve(
                                        outcome.mapping().slug(), outcome.mapping().channel());
                            }
                        }
                        case NO_MAPPING -> {
                            services.storeMapping(record, null);
                            mappingFailures.put(record, Reason.NO_MAPPING);
                        }
                        case INCOMPLETE -> mappingFailures.put(record, Reason.MAPPING_INCOMPLETE);
                        case UNAVAILABLE -> mappingFailures.put(record, Reason.RESOLVE_UNAVAILABLE);
                    }
                }
            }
            for (UpdaterRecord record : selected) {
                checkInterrupted();
                if ((params.mode() == Mode.AUTO && !services.enabled(record))
                        || !services.pluginEnabled(record)) continue;
                Reason failure = mappingFailures.get(record);
                if (failure == null
                        && !record.isSlugAddressed()
                        && record.resolution() != UpdaterRecord.Resolution.RESOLVED) {
                    failure =
                            record.resolution() == UpdaterRecord.Resolution.UNRESOLVED
                                    ? Reason.NO_MAPPING
                                    : Reason.RESOLVE_UNAVAILABLE;
                }
                Result result =
                        failure != null
                                ? new Result(record, Status.FAILED, failure)
                                : check(params, record);
                results.add(result);
                services.result(result);
                if (params.single()) services.single(result);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (CancellationException ignored) {
            // stop() cancelled the pass; completed results are summarized below
        } finally {
            services.summary(List.copyOf(results));
        }
    }

    private static Result check(Params params, UpdaterRecord record) throws InterruptedException {
        Services services = params.services();
        ResourcesApi.Latest latest;
        try {
            latest =
                    services.latest(
                            record,
                            record.isSlugAddressed() ? record.slug() : record.resolvedSlug(),
                            record.isSlugAddressed() ? null : record.resolvedChannel(),
                            params.run());
            checkInterrupted();
        } catch (InterruptedException | CancellationException ex) {
            throw ex;
        } catch (Exception ex) {
            logFailure(record, "version lookup", ex);
            checkInterrupted();
            return new Result(record, Status.FAILED, Reason.LATEST_FAILED);
        }
        if (latest == null || latest.status() != ResourcesApi.LatestStatus.FOUND)
            return new Result(
                    record,
                    Status.FAILED,
                    latest == null
                            ? Reason.LATEST_FAILED
                            : switch (latest.status()) {
                                case PROJECT_MISSING -> Reason.PROJECT_MISSING;
                                case CHANNEL_MISSING -> Reason.CHANNEL_MISSING;
                                default -> Reason.LATEST_FAILED;
                            });
        VersionOrder.Order order = compareVersions(record, latest, services);
        if (order == VersionOrder.Order.NOT_NEWER)
            return new Result(record, Status.UP_TO_DATE, null);
        if (order == VersionOrder.Order.UNKNOWN)
            return new Result(record, Status.FAILED, Reason.VERSION_UNKNOWN);
        Reason reason =
                latest.external()
                        ? Reason.EXTERNAL
                        : params.mode() == Mode.AUTO
                                        && (!params.globalDownload()
                                                || !services.downloadEnabled(record))
                                ? Reason.DOWNLOAD_DISABLED
                                : null;
        if (params.mode() == Mode.CHECK || reason != null) {
            String remote = blank(latest.version()) ? latest.name() : latest.version();
            return new Result(
                    record,
                    Status.HAS_UPDATE,
                    reason,
                    remote,
                    services.descriptionVersion(record),
                    reason == null ? services.downloadUrl(record, latest) : null);
        }
        boolean checksumMissing = latest.sha256() == null || latest.sha256().isBlank();
        if (checksumMissing) {
            // a checksum-less candidate can never be installed automatically; report it as a
            // failure so the automatic pass does not stay silent about it
            String remote = blank(latest.version()) ? latest.name() : latest.version();
            return new Result(
                    record,
                    Status.FAILED,
                    Reason.CHECKSUM_MISSING,
                    remote,
                    services.descriptionVersion(record),
                    null);
        }
        AutoCloseable prepared;
        try {
            prepared = services.prepare(record, latest, params.run());
        } catch (InterruptedException | CancellationException ex) {
            throw ex;
        } catch (Exception ex) {
            logFailure(record, "update staging", ex);
            checkInterrupted();
            return new Result(record, Status.FAILED, Reason.PREPARE_FAILED);
        }
        CommitResult commit = CommitResult.REJECTED;
        try {
            checkInterrupted();
            commit = services.commitIfCurrent(record, prepared);
        } catch (InterruptedException | CancellationException ex) {
            throw ex;
        } catch (Exception ex) {
            logFailure(record, "update publication", ex);
            checkInterrupted();
        } finally {
            try {
                prepared.close();
            } catch (Exception ex) {
                LOGGER.log(
                        Level.WARNING,
                        "Could not clean up staged update (" + ex.getClass().getSimpleName() + ")");
            }
        }
        if (commit == CommitResult.STALE) {
            var plugin = record.plugin();
            Logger logger = plugin == null ? LOGGER : plugin.getLogger();
            logger.warning(
                    "Update for "
                            + (plugin == null ? record.configKey() : record.displayName())
                            + " was not published: registration was replaced during the pass.");
        }
        boolean published = commit == CommitResult.PUBLISHED;
        return new Result(
                record,
                published ? Status.UPDATED : Status.FAILED,
                published
                        ? null
                        : commit == CommitResult.STALE
                                ? Reason.COMMIT_STALE
                                : Reason.COMMIT_FAILED);
    }

    // the user-facing reason text is generic; the console log carries the real cause
    private static final Logger LOGGER = Logger.getLogger("GuizhanLibPlugin");

    private static void logFailure(UpdaterRecord record, String what, Exception ex) {
        var plugin = record.plugin();
        String name = plugin == null ? record.configKey() : record.displayName();
        String message =
                "Update "
                        + what
                        + " failed for "
                        + name
                        + " ("
                        + ex.getClass().getSimpleName()
                        + ")";
        if (plugin != null) {
            plugin.getLogger().log(Level.WARNING, message);
            return;
        }
        // unit-test records carry no plugin
        LOGGER.log(Level.FINE, message);
    }

    /**
     * Determines the version order between the remote release and the local installation: a
     * record-specific comparator fully replaces the built-in format detection when present.
     *
     * @param record checked registration
     * @param latest remote release info
     * @param services pass services
     * @return comparison outcome
     */
    private static VersionOrder.Order compareVersions(
            UpdaterRecord record, ResourcesApi.Latest latest, Services services) {
        VersionComparison custom = record.versionOrder();
        if (custom != null) {
            String local = services.descriptionVersion(record);
            if (blank(local) || (blank(latest.version()) && blank(latest.name())))
                return VersionOrder.Order.UNKNOWN;
            try {
                Integer result = custom.compare(local, latest.version(), latest.name());
                if (result == null) return VersionOrder.Order.UNKNOWN;
                return result < 0 ? VersionOrder.Order.NEWER : VersionOrder.Order.NOT_NEWER;
            } catch (RuntimeException ex) {
                // a throwing comparison is a consumer bug; treat it as undecidable
                logFailure(record, "version comparison", ex);
                return VersionOrder.Order.UNKNOWN;
            }
        }
        return VersionOrder.compare(
                latest.fileName(),
                latest.version(),
                latest.name(),
                record.localJarName(),
                services.descriptionVersion(record));
    }

    private static boolean blank(@Nullable String value) {
        return value == null || value.isBlank();
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }
}
