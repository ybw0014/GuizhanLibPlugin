package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.config.UpdaterConfigStore;

/** One pass's implementation of {@link UpdatePass.Services} against live stores and the API. */
@ParametersAreNonnullByDefault
final class LiveServices implements UpdatePass.Services {

    private final UniversalUpdater updater;
    private final UpdaterConfigStore.Snapshot policy;
    private final List<UpdaterRecord> registered;
    private final UpdatePass.Mode mode;
    private final UpdaterOutput output;
    private final Map<String, ResourcesTransport.Context> contexts = new HashMap<>();

    LiveServices(
            UniversalUpdater updater,
            UpdaterConfigStore.Snapshot policy,
            UpdatePass.Mode mode,
            UpdaterOutput output) {
        this.updater = updater;
        this.policy = policy;
        this.registered = updater.registry.snapshot();
        this.mode = mode;
        this.output = output;
    }

    @Override
    public boolean enabled(UpdaterRecord record) {
        return UpdaterPolicies.policy(record, policy, registered).enabled();
    }

    @Override
    public boolean downloadEnabled(UpdaterRecord record) {
        return UpdaterPolicies.policy(record, policy, registered).download();
    }

    @Override
    public boolean pluginEnabled(UpdaterRecord record) {
        return record.plugin().isEnabled() && record.isUsable();
    }

    @Override
    @Nonnull
    public UpdatePass.ContextKey context(UpdaterRecord record) {
        var ctx = contexts.computeIfAbsent(record.configKey(), ignored -> updater.bind(record));
        return new UpdatePass.ContextKey(ctx.base(), updater.effectiveToken(record));
    }

    private ResourcesTransport.Context bound(UpdatePass.ContextKey key) {
        // the group key was built from an already validated bind, so this cannot fail
        return contexts.computeIfAbsent(
                key.base().toString() + "|" + key.token(),
                ignored ->
                        ResourcesTransport.bind(
                                key.base(),
                                key.token(),
                                UpdaterConfig.DEFAULT,
                                GuizhanLib.getInstance()));
    }

    @Override
    @Nonnull
    public Map<String, ResourcesApi.BatchOutcome> resolveBatch(
            UpdatePass.ContextKey contextKey, List<String> keys, UpdateRunGate.Run run) {
        return ResourcesApi.resolveBatch(bound(contextKey), keys, run);
    }

    @Override
    public void storeMapping(UpdaterRecord record, @Nullable ResourcesApi.Mapping mapping) {
        if (mapping == null) {
            record.markResolution(UpdaterRecord.Resolution.UNRESOLVED);
        }
        // mappings resolve once when a record is pending and never move policy entries:
        // a legacy record's policy stays bound to its own registration key
    }

    @Override
    @Nonnull
    public ResourcesApi.Latest latest(
            UpdaterRecord record,
            @Nullable String slug,
            @Nullable String channel,
            UpdateRunGate.Run run) {
        var ctx = contexts.computeIfAbsent(record.configKey(), ignored -> updater.bind(record));
        return ResourcesApi.latest(ctx, slug, channel, updater.serverMcVersion(), run);
    }

    @Override
    @Nonnull
    public String descriptionVersion(UpdaterRecord record) {
        try {
            return record.plugin().getPluginMeta().getVersion();
        } catch (LinkageError ex) {
            // Paper <1.19.3 has no getPluginMeta
            return record.plugin().getDescription().getVersion();
        }
    }

    @Override
    @Nonnull
    @SuppressWarnings("NullAway") // download is non-null whenever prepare() is reachable
    public AutoCloseable prepare(
            UpdaterRecord record, ResourcesApi.Latest latest, UpdateRunGate.Run run)
            throws Exception {
        var ctx = contexts.computeIfAbsent(record.configKey(), ignored -> updater.bind(record));
        URI download = ResourcesApi.downloadUrl(ctx, slugOrResolved(record), latest);
        Path updateDir = updateDir(record);
        return StagedJar.prepare(
                updateDir,
                record.file().toPath(),
                download,
                latest.sha256(),
                (url, destination) -> ctx.downloadTo(url, destination, run));
    }

    @Override
    @Nullable public URI downloadUrl(UpdaterRecord record, ResourcesApi.Latest latest) {
        if (latest.fileId() == null) return null;
        var ctx = contexts.computeIfAbsent(record.configKey(), ignored -> updater.bind(record));
        return ResourcesApi.downloadUrl(ctx, slugOrResolved(record), latest);
    }

    private static void warnPolicyUnavailable(@Nonnull UpdaterRecord record) {
        record.plugin()
                .getLogger()
                .warning(
                        "Updater policy is unavailable; update for "
                                + record.displayName()
                                + " was not published.");
    }

    private boolean publish(@Nonnull UpdaterRecord record, @Nonnull AutoCloseable prepared) {
        Path target = updateDir(record).resolve(record.localJarName());
        if (Files.exists(target)) {
            record.plugin()
                    .getLogger()
                    .warning(
                            "Update for "
                                    + record.displayName()
                                    + " was not published: target already exists in the update folder.");
            return false;
        }
        try {
            ((StagedJar) prepared).publish();
            return true;
        } catch (IOException ex) {
            record.plugin()
                    .getLogger()
                    .warning(
                            "Could not publish update for "
                                    + record.displayName()
                                    + " ("
                                    + ex.getClass().getSimpleName()
                                    + ")");
            return false;
        }
    }

    @Override
    public UpdatePass.CommitResult commitIfCurrent(UpdaterRecord record, AutoCloseable prepared) {
        var outcome =
                updater.registry.publishIfCurrent(
                        record,
                        () -> {
                            boolean published =
                                    updater.gate.callIfActive(() -> {
                                        if (!record.plugin().isEnabled()) {
                                            record.plugin()
                                                    .getLogger()
                                                    .warning(
                                                            "Update for "
                                                                    + record.displayName()
                                                                    + " was not published: plugin disabled.");
                                            return false;
                                        }
                                        if (mode == UpdatePass.Mode.AUTO) {
                                            var store = updater.store();
                                            if (store == null) {
                                                warnPolicyUnavailable(record);
                                                return false;
                                            }
                                            Boolean result =
                                                    store.withSnapshot(current -> {
                                                        var rec =
                                                                UpdaterPolicies.policy(
                                                                        record,
                                                                        current,
                                                                        updater.registry
                                                                                .snapshot());
                                                        if (!current.enabled()
                                                                || !current.download()
                                                                || !rec.enabled()
                                                                || !rec.download()) {
                                                            record.plugin()
                                                                    .getLogger()
                                                                    .warning(
                                                                            "Update for "
                                                                                    + record
                                                                                            .displayName()
                                                                                    + " was not published: automatic download policy disabled.");
                                                            return false;
                                                        }
                                                        return publish(record, prepared);
                                                    });
                                            if (result == null) {
                                                warnPolicyUnavailable(record);
                                                return false;
                                            }
                                            return result;
                                        }
                                        return publish(record, prepared);
                                    });
                            if (!published && updater.gate.stopped()) {
                                record.plugin()
                                        .getLogger()
                                        .warning(
                                                "Update for "
                                                        + record.displayName()
                                                        + " was not published: updater stopped.");
                            }
                            return published;
                        });
        return switch (outcome) {
            case PUBLISHED -> UpdatePass.CommitResult.PUBLISHED;
            case REJECTED -> UpdatePass.CommitResult.REJECTED;
            case STALE -> UpdatePass.CommitResult.STALE;
        };
    }

    @SuppressWarnings("NullAway") // FAILED results always carry a reason
    @Override
    public void result(UpdatePass.Result result) {
        if (result.status() == UpdatePass.Status.FAILED) {
            output.errorLine(result.reason(), result.record().displayName());
        } else if (result.status() == UpdatePass.Status.HAS_UPDATE
                && result.reason() == UpdatePass.Reason.EXTERNAL) {
            output.externalLine(result.record().displayName());
        }
    }

    @Override
    public void single(UpdatePass.Result result) {
        output.singleLine(result);
    }

    @Override
    public void summary(List<UpdatePass.Result> results) {
        output.summary(results);
    }

    @Nonnull
    private Path updateDir(@Nonnull UpdaterRecord record) {
        var folder = record.plugin().getServer().getUpdateFolderFile();
        if (folder == null) {
            throw new IllegalStateException("The server update folder is not set");
        }
        return folder.toPath();
    }

    @Nullable private static String slugOrResolved(@Nonnull UpdaterRecord record) {
        return record.isSlugAddressed() ? record.slug() : record.resolvedSlug();
    }
}
