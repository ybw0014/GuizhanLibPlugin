package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.io.File;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.config.UpdaterConfigStore;
import net.guizhanss.minecraft.guizhanlib.updater.VersionComparison;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

/**
 * Run orchestration for the universal updater: registration, policy seeding, the run gate, and the
 * wiring between the registry snapshot and a single {@link UpdatePass}.
 *
 * <p>All network work runs on one async pass at a time; the run gate rejects overlapping passes
 * instead of queueing them. Commands go through {@link #check}, {@link #download}, {@link #list}
 * and {@link #set}; the automatic pass is scheduled by the main class via {@link #runAutoPass}
 * after the {@link #start} wiring.
 */
@ParametersAreNonnullByDefault
public final class UniversalUpdater {

    /** One shared updater pipeline owned by the main class; create once via {@link GuizhanLib}. */
    public UniversalUpdater() {}

    /**
     * Command-level outcome; {@code message} is already formatted for display.
     *
     * @param ok whether the command was accepted
     * @param message optional display message
     */
    public record CommandResult(boolean ok, @Nullable Component message) {}

    private static final String DEFAULT_BASE = "https://resources.guizhanss.com/api/v1";
    // legacy UpdaterConfig default: records carrying it did not choose an explicit base
    private static final String LEGACY_BASE = "https://builds.guizhanss.com/";

    final UpdaterRegistry registry = new UpdaterRegistry();
    final UpdateRunGate gate = new UpdateRunGate();

    @Nullable private volatile UpdaterRuntime runtime;

    boolean isInitialized() {
        return runtime != null;
    }

    /**
     * Returns the adopted policy store.
     *
     * @return the adopted policy store, or null when the updater is not initialized
     */
    @Nullable UpdaterConfigStore store() {
        var r = runtime;
        return r == null ? null : r.store;
    }

    private final UpdaterCommands commands = new UpdaterCommands(this);

    /**
     * Adds a record addressed by the legacy Guizhan Builds 3-coordinate (owner/repo/branch).
     *
     * @param plugin owning plugin
     * @param file installed plugin JAR
     * @param githubUser repository owner
     * @param githubRepo repository name
     * @param githubBranch repository branch
     * @param updaterConfig record-specific settings
     */
    public void add(
            Plugin plugin,
            File file,
            String githubUser,
            String githubRepo,
            String githubBranch,
            UpdaterConfig updaterConfig) {
        addBuilds(plugin, file, githubUser, githubRepo, githubBranch, updaterConfig, null);
    }

    /**
     * Adds a Builds-addressed record with a custom version comparison. Internal support method:
     * used by this plugin's own integrations, not part of the supported consumer API; the public
     * facade keeps the built-in detection.
     *
     * @param versionOrder comparison for local vs remote version strings, or null for the built-in
     *     format detection; must be thread-safe and must not throw
     */
    public void addBuilds(
            Plugin plugin,
            File file,
            String githubUser,
            String githubRepo,
            String githubBranch,
            UpdaterConfig updaterConfig,
            @Nullable VersionComparison versionOrder) {
        register(
                plugin,
                UpdaterRecord.ofBuilds(
                        plugin,
                        file,
                        githubUser,
                        githubRepo,
                        githubBranch,
                        updaterConfig,
                        versionOrder));
    }

    /**
     * Adds a record addressed by its Guizhan Resources project slug or id.
     *
     * @param plugin owning plugin
     * @param file installed plugin JAR
     * @param slug Resources project slug or ID
     * @param updaterConfig record-specific settings
     */
    public void add(Plugin plugin, File file, String slug, UpdaterConfig updaterConfig) {
        register(plugin, UpdaterRecord.ofSlug(plugin, file, slug, updaterConfig));
    }

    /**
     * Adds a record addressed by its Guizhan Resources project slug or id, with a custom version
     * comparator that replaces the built-in version format detection for this record.
     *
     * @param plugin owning plugin
     * @param file installed JAR
     * @param slug Resources project slug or ID
     * @param updaterConfig record-specific settings
     * @param versionOrder comparison for local vs remote version strings, used instead of the
     *     built-in format detection; must be thread-safe and must not throw
     */
    public void add(
            Plugin plugin,
            File file,
            String slug,
            UpdaterConfig updaterConfig,
            @Nullable VersionComparison versionOrder) {
        register(plugin, UpdaterRecord.ofSlug(plugin, file, slug, updaterConfig, versionOrder));
    }

    private void register(@Nonnull Plugin plugin, @Nonnull UpdaterRecord record) {
        // registration and validation share the registry monitor so an initialize() snapshot can
        // never miss a record, and a registering record can never miss a published runtime
        UpdaterRegistry.Outcome outcome;
        synchronized (registry) {
            outcome = registry.add(record);
            if (outcome != UpdaterRegistry.Outcome.REJECTED) {
                bindOrDisable(record);
            }
        }
        registry.logOutcome(plugin.getLogger(), record, outcome);
        if (outcome != UpdaterRegistry.Outcome.REJECTED) {
            seed(record);
        }
    }

    /**
     * Validates the record's context against the published runtime, marking it unusable on failure.
     * Pre-initialization records are validated by initialize instead.
     */
    private void bindOrDisable(@Nonnull UpdaterRecord record) {
        var r = runtime;
        if (r == null) return;
        try {
            ResourcesTransport.bind(
                    resolveBase(record, r),
                    effectiveToken(record, r),
                    record.config(),
                    record.plugin());
        } catch (IllegalArgumentException ex) {
            record.markUnusable();
            record.plugin()
                    .getLogger()
                    .warning(
                            "Updater base-url for "
                                    + record.displayName()
                                    + " is not a usable HTTPS origin; the record will not be checked.");
        }
    }

    /**
     * One-time wiring: adopts the already-opened policy store and locks the API base, global token
     * and Minecraft-version filter read from it. Registrations are accepted before this call; their
     * checkOnly seeds are applied here.
     *
     * @param store the opened updater store
     * @return true if initialization succeeded or was already complete
     */
    boolean initialize(@Nonnull UpdaterConfigStore store) {
        var plugin = GuizhanLib.getInstance();
        if (isInitialized()) return true;
        if (plugin.getMainConfigStore().isDebugEnabled()) {
            String url = store.getUpdaterBaseUrl();
            plugin.getLogger()
                    .info(
                            "Updater base url is "
                                    + (url == null || url.isBlank() ? "default (prod)" : url)
                                    + ".");
        }
        // deny/read-only reasons were logged by the migrator when the store opened
        if (!store.available()) return false;
        String rawBase = store.getUpdaterBaseUrl();
        String token = store.getUpdaterToken();
        String globalToken = token == null || token.isBlank() ? null : token;
        URI base = null;
        try {
            base = toDir(rawBase == null || rawBase.isBlank() ? DEFAULT_BASE : rawBase);
            ResourcesTransport.bind(
                    base, globalToken, UpdaterConfig.DEFAULT, GuizhanLib.getInstance());
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().severe("Universal updater disabled: " + ex.getMessage());
            return false;
        }
        String mcVersion = null;
        if (store.isUpdaterMcVersionFilter()) {
            try {
                mcVersion = plugin.getServer().getMinecraftVersion();
            } catch (RuntimeException | LinkageError ex) {
                plugin.getLogger()
                        .log(
                                java.util.logging.Level.WARNING,
                                "Minecraft version filter disabled: server version is unavailable",
                                ex);
            }
        }
        var runtime = new UpdaterRuntime(store, base, globalToken, mcVersion);
        List<UpdaterRecord> seeded = new ArrayList<>();
        synchronized (registry) {
            this.runtime = runtime;
            for (var record : registry.snapshot()) {
                bindOrDisable(record);
                seeded.add(record);
            }
        }
        // policy writes stay outside the registry monitor
        seeded.forEach(this::seed);
        return true;
    }

    /**
     * Returns the server Minecraft version used for filtering.
     *
     * @return the server Minecraft version when the filter is on, null to omit the query
     */
    @Nullable String serverMcVersion() {
        var r = runtime;
        return r == null ? null : r.serverMcVersion;
    }

    /** Stops future runs and cancels pending operations. */
    public void stop() {
        gate.stop();
    }

    private void seed(@Nonnull UpdaterRecord record) {
        var r = runtime;
        if (r == null || !record.config().checkOnly()) return;
        var records = r.store.snapshot();
        if (records == null) {
            record.plugin()
                    .getLogger()
                    .warning(
                            "Updater policy is unavailable; checkOnly entry for "
                                    + record.displayName()
                                    + " was not written.");
            return;
        }
        if (!r.store.seedCheckOnly(
                record.configKey(),
                record.isSlugAddressed() ? java.util.List.of() : UpdaterPolicies.legacyKeys(record),
                record.isSlugAddressed() ? null : record.mappingKey())) {
            record.plugin()
                    .getLogger()
                    .warning(
                            "Could not persist the checkOnly policy for "
                                    + record.displayName()
                                    + "; downloads stay disabled until the policy file lists it.");
        }
    }

    /**
     * Returns an immutable registration snapshot.
     *
     * @return immutable registration snapshot in registration order
     */
    List<UpdaterRecord> getRecords() {
        return registry.snapshot();
    }

    /**
     * Lists the display names of registered plugins.
     *
     * @return plugin display names in registration order
     */
    @Nonnull
    public List<String> registeredNames() {
        return registry.snapshot().stream().map(UpdaterRecord::displayName).toList();
    }

    /**
     * Wires the updater from the plugin's open stores (skipped in a test environment) and then
     * waits for the deferred sync task: registration (e.g. Slimefun's) runs there first, and the
     * automatic pass only starts after it.
     *
     * @return true when the updater is available, even if the policy disables it
     */
    public boolean start() {
        return commands.start();
    }

    /** The automatic pass for the deferred sync task; a no-op when the updater is not available. */
    public void runAutoPass() {
        commands.runAutoPass();
    }

    /**
     * Manual check pass; {@code target} may be null (all), a config key or a plugin name.
     *
     * @param target optional selection
     * @param sender optional recipient for progress
     * @return acceptance or a displayable failure
     */
    @Nonnull
    public CommandResult check(@Nullable String target, @Nullable CommandSender sender) {
        return commands.check(target, sender);
    }

    /**
     * Manual download pass; bypasses the policy switches by design. Publication rechecks the
     * registration and plugin state before installing a staged candidate.
     *
     * @param target null, blank, or all for every record; otherwise a key or plugin name
     * @param sender optional recipient for progress
     * @return acceptance or a displayable failure
     */
    @Nonnull
    public CommandResult download(@Nullable String target, @Nullable CommandSender sender) {
        return commands.download(target, sender);
    }

    /**
     * Local registry and policy listing; no network access.
     *
     * @param sender recipient, players get lines in their own locale
     * @return display lines describing current policies
     */
    @Nonnull
    public List<Component> list(@Nullable CommandSender sender) {
        return commands.list(sender);
    }

    /**
     * Writes one policy switch through the single policy writer.
     *
     * @param target null/blank/"all" for the global switch, otherwise a config key or plugin name
     * @param switchName "enabled" or "download"
     * @param value "true" or "false" (exact)
     * @param sender the command sender used for localized messages, or null
     * @return success or a displayable failure
     */
    @Nonnull
    public CommandResult set(
            @Nullable String target,
            @Nullable String switchName,
            @Nullable String value,
            @Nullable CommandSender sender) {
        return commands.set(target, switchName, value, sender);
    }

    @Nonnull
    ResourcesTransport.Context bind(@Nonnull UpdaterRecord record) {
        var r = requireRuntime();
        return ResourcesTransport.bind(
                resolveBase(record, r),
                effectiveToken(record, r),
                record.config(),
                record.plugin());
    }

    @Nonnull
    private UpdaterRuntime requireRuntime() {
        var r = runtime;
        if (r == null) {
            throw new IllegalStateException("The updater is not initialized");
        }
        return r;
    }

    @Nonnull
    private URI resolveBase(@Nonnull UpdaterRecord record, @Nonnull UpdaterRuntime r) {
        String configured = record.config().baseUrl();
        if (configured != null && !configured.isBlank() && !configured.equals(LEGACY_BASE)) {
            return toDir(configured);
        }
        return r.globalBase;
    }

    // the global token is admin-configured; it may only reach the admin-configured origin
    @Nullable String effectiveToken(@Nonnull UpdaterRecord record) {
        return effectiveToken(record, requireRuntime());
    }

    @Nullable private String effectiveToken(@Nonnull UpdaterRecord record, @Nonnull UpdaterRuntime r) {
        String own = record.config().apiKey();
        if (own != null && !own.isBlank()) return own;
        String token = r.globalToken;
        if (token == null || token.isBlank()) return null;
        return sameOrigin(resolveBase(record, r), r.globalBase) ? token : null;
    }

    private static boolean sameOrigin(@Nonnull URI a, @Nonnull URI b) {
        // compare from the validated side: an unvalidated relative URI has no scheme, and
        // equalsIgnoreCase(null) is false rather than a NullPointerException
        return b.getScheme().equalsIgnoreCase(a.getScheme())
                && a.getHost() != null
                && a.getHost().equalsIgnoreCase(b.getHost())
                && port(a) == port(b);
    }

    private static int port(@Nonnull URI uri) {
        return uri.getPort() >= 0
                ? uri.getPort()
                : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    @Nonnull
    private static URI toDir(@Nonnull String url) {
        return URI.create(url.endsWith("/") ? url : url + "/");
    }
}
