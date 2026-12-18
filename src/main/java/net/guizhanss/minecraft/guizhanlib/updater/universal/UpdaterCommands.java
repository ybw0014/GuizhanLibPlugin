package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.guizhanss.guizhanlib.minecraft.plugin.Environment;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.config.UpdaterConfigStore;
import net.guizhanss.minecraft.guizhanlib.i18n.GuizhanLibArgument;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;

/** Implements the command operations: pass scheduling, listing and policy writes. */
final class UpdaterCommands {

    private static final Logger LOGGER = Logger.getLogger("GuizhanLibPlugin");

    private final UniversalUpdater updater;

    UpdaterCommands(UniversalUpdater updater) {
        this.updater = updater;
    }

    boolean start() {
        var plugin = GuizhanLib.getInstance();
        if (plugin.getEnvironment() == Environment.TEST) return false;
        if (!updater.isInitialized() && !updater.initialize(plugin.getUpdaterConfigStore())) {
            plugin.getLogger()
                    .warning("Universal updater is disabled; plugin updates will not be checked.");
            return false;
        }
        return true;
    }

    /**
     * The automatic pass, run from the deferred sync task: registration (e.g. Slimefun's proxy
     * registration) runs in that same task first, so the snapshot taken here includes it.
     */
    void runAutoPass() {
        var plugin = GuizhanLib.getInstance();
        var store = updater.store();
        var policy = store == null ? null : store.snapshot();
        if (policy == null) {
            plugin.getLogger()
                    .warning("Updater policy is unavailable; automatic update pass skipped.");
            return;
        }
        var translator = GuizhanLib.getTranslator();
        if (!policy.enabled()) {
            plugin.getLogger().info(translator.text("updater.task.disabled-global"));
            return;
        }
        plugin.getServer()
                .getScheduler()
                .runTaskAsynchronously(
                        plugin,
                        () -> {
                            // lease, registry snapshot and policy snapshot are taken at execution
                            // time so records registered after start(), together with their
                            // seeded policies, are included
                            var lease = updater.gate.tryBegin();
                            if (lease == null) {
                                plugin.getLogger().info(translator.text("updater.task.busy"));
                                return;
                            }
                            executePass(
                                    UpdatePass.Mode.AUTO,
                                    updater.registry.snapshot(),
                                    false,
                                    null,
                                    lease);
                        });
    }

    /** One pass execution; the lease is always released, whatever the pass throws. */
    void executePass(
            @Nonnull UpdatePass.Mode mode,
            @Nonnull List<UpdaterRecord> selection,
            boolean single,
            @Nullable CommandSender sender,
            @Nonnull UpdateRunGate.Run lease) {
        var out = new UpdaterOutput(sender, mode);
        try {
            // the policy snapshot is taken at execution time, with the registry snapshot
            var store = updater.store();
            var policy = store == null ? null : store.snapshot();
            if (!single) out.startLine();
            if (policy == null) {
                // runPass screens store availability before scheduling; a store broken in the
                // window between that check and execution skips this pass with feedback
                LOGGER.warning("Updater policy is unavailable; update pass skipped.");
                if (sender != null) out.commandError("command.error.not-available");
                return;
            }
            // a pass queued before the global switch was turned off must not run
            if (mode == UpdatePass.Mode.AUTO && !policy.enabled()) {
                var translator = GuizhanLib.getTranslator();
                GuizhanLib.getInstance()
                        .getLogger()
                        .info(translator.text("updater.task.disabled-global"));
                return;
            }
            UpdatePass.run(
                    new UpdatePass.Params(
                            mode,
                            selection,
                            policy.download(),
                            single,
                            new LiveServices(updater, policy, mode, out),
                            lease));
        } finally {
            lease.close();
        }
    }

    UniversalUpdater.CommandResult check(@Nullable String target, @Nullable CommandSender sender) {
        return runPass(UpdatePass.Mode.CHECK, target, sender);
    }

    UniversalUpdater.CommandResult download(
            @Nullable String target, @Nullable CommandSender sender) {
        return runPass(UpdatePass.Mode.DOWNLOAD, target, sender);
    }

    @Nonnull
    private UniversalUpdater.CommandResult runPass(
            @Nonnull UpdatePass.Mode mode,
            @Nullable String target,
            @Nullable CommandSender sender) {
        var translator = GuizhanLib.getTranslator();
        var store = updater.store();
        if (!updater.isInitialized() || store == null || !store.available()) {
            return new UniversalUpdater.CommandResult(
                    false,
                    translator.component(
                            sender,
                            store == null || store.available()
                                    ? "command.error.not-initialized"
                                    : "command.error.not-available"));
        }
        List<UpdaterRecord> selection;
        if (target == null || target.isBlank() || target.equalsIgnoreCase("all")) {
            selection = updater.registry.snapshot();
            if (selection.isEmpty()) {
                return new UniversalUpdater.CommandResult(
                        false, translator.component(sender, "command.list.empty"));
            }
        } else {
            var snapshot = store.snapshot();
            UpdaterRecord record =
                    resolveTarget(
                            target,
                            snapshot == null
                                    ? new UpdaterConfigStore.Snapshot(true, true, Map.of())
                                    : snapshot);
            if (record == null) {
                return new UniversalUpdater.CommandResult(
                        false,
                        translator.component(
                                sender,
                                "command.error.no-match",
                                GuizhanLibArgument.of("target", target)));
            }
            selection = List.of(record);
        }
        if (updater.gate.stopped()) {
            return new UniversalUpdater.CommandResult(
                    false, translator.component(sender, "updater.task.busy"));
        }
        var plugin = GuizhanLib.getInstance();
        boolean single = selection.size() == 1;
        try {
            plugin.getServer()
                    .getScheduler()
                    .runTaskAsynchronously(
                            plugin,
                            () -> {
                                // acquire the lease inside the task so cancellation before it runs
                                // cannot strand a reserved lease
                                var lease = updater.gate.tryBegin();
                                if (lease == null) {
                                    if (sender != null) {
                                        new UpdaterOutput(sender, mode)
                                                .commandError("updater.task.busy");
                                    } else {
                                        LOGGER.info(translator.text("updater.task.busy"));
                                    }
                                    return;
                                }
                                executePass(mode, selection, single, sender, lease);
                            });
        } catch (RuntimeException ex) {
            plugin.getLogger()
                    .log(
                            java.util.logging.Level.WARNING,
                            "Unable to schedule update pass ("
                                    + ex.getClass().getSimpleName()
                                    + ")");
            return new UniversalUpdater.CommandResult(
                    false, translator.component(sender, "command.error.schedule-failed"));
        }
        // synchronous receipt for command senders such as RCON; results follow asynchronously
        return new UniversalUpdater.CommandResult(
                true, translator.component(sender, "command.scheduled"));
    }

    @SuppressWarnings("NullAway") // available() above guarantees a readable snapshot
    List<Component> list(@Nullable CommandSender sender) {
        var store = updater.store();
        var translator = GuizhanLib.getTranslator();
        if (!updater.isInitialized() || store == null || !store.available()) {
            return List.of(translator.component(sender, "command.error.not-available"));
        }
        var policy = store.snapshot();
        if (policy == null) {
            return List.of(translator.component(sender, "command.error.not-available"));
        }
        List<Component> lines = new ArrayList<>();
        lines.add(
                translator.component(
                        sender,
                        "command.list.global",
                        GuizhanLibArgument.of("enabled", policy.enabled()),
                        GuizhanLibArgument.of("download", policy.download())));
        var registered = updater.registry.snapshot();
        for (var record : registered) {
            var rec = UpdaterPolicies.policy(record, policy, registered);
            lines.add(
                    translator.component(
                            sender,
                            "command.list.record",
                            GuizhanLibArgument.of("plugin", record.displayName()),
                            GuizhanLibArgument.of(
                                    "key",
                                    UpdaterPolicies.effectiveKey(record, policy, registered)),
                            GuizhanLibArgument.of("enabled", rec.enabled()),
                            GuizhanLibArgument.of("download", rec.download())));
        }
        if (lines.size() == 1) {
            lines.add(translator.component(sender, "command.list.empty"));
        }
        return lines;
    }

    @SuppressWarnings("NullAway") // available() above; target null-ness produced 'global'
    UniversalUpdater.CommandResult set(
            @Nullable String target,
            @Nullable String switchName,
            @Nullable String value,
            @Nullable CommandSender sender) {
        var translator = GuizhanLib.getTranslator();
        var store = updater.store();
        if (!updater.isInitialized() || store == null || !store.available()) {
            return new UniversalUpdater.CommandResult(
                    false, translator.component(sender, "command.error.not-available"));
        }
        var records = store.snapshot();
        if (records == null) {
            return new UniversalUpdater.CommandResult(
                    false, translator.component(sender, "command.error.not-available"));
        }
        UpdaterConfigStore.Switch sw =
                switch (switchName == null ? "" : switchName.toLowerCase(Locale.ROOT)) {
                    case "enabled" -> UpdaterConfigStore.Switch.ENABLED;
                    case "download" -> UpdaterConfigStore.Switch.DOWNLOAD;
                    default -> null;
                };
        if (sw == null) {
            return new UniversalUpdater.CommandResult(
                    false, translator.component(sender, "command.set.usage"));
        }
        Boolean val =
                switch (value == null ? "" : value) {
                    case "true" -> true;
                    case "false" -> false;
                    default -> null;
                };
        if (val == null) {
            return new UniversalUpdater.CommandResult(
                    false, translator.component(sender, "command.set.invalid-value"));
        }
        boolean global = target == null || target.isBlank() || target.equalsIgnoreCase("all");
        String key = null;
        UpdaterConfigStore.Policy baseline = null;
        if (!global) {
            UpdaterRecord record = resolveTarget(target, records);
            if (record == null) {
                return new UniversalUpdater.CommandResult(
                        false,
                        translator.component(
                                sender,
                                "command.error.no-match",
                                GuizhanLibArgument.of("target", target)));
            }
            // writes always use the identity-bound key; legacy keys are read-only fallback
            key = record.configKey();
            baseline = UpdaterPolicies.policy(record, records, updater.registry.snapshot());
        }
        return store.set(global, key, sw, val, baseline)
                ? new UniversalUpdater.CommandResult(
                        true,
                        translator.component(
                                sender,
                                "command.set.done",
                                GuizhanLibArgument.of("target", global ? "all" : target)))
                : new UniversalUpdater.CommandResult(
                        false, translator.component(sender, "command.set.save-failed"));
    }

    @Nullable private UpdaterRecord resolveTarget(
            @Nonnull String target, @Nonnull UpdaterConfigStore.Snapshot policies) {
        UpdaterRecord byKey = updater.registry.find(target);
        if (byKey != null) return byKey;
        var registered = updater.registry.snapshot();
        List<UpdaterRecord> matches =
                registered.stream()
                        .filter(record ->
                                record.displayName().equalsIgnoreCase(target)
                                        || record.configKey().equalsIgnoreCase(target)
                                        || UpdaterPolicies.effectiveKey(
                                                        record, policies, registered)
                                                .equalsIgnoreCase(target))
                        .toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }
}
