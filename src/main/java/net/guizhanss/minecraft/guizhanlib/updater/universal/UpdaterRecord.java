package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.io.File;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import net.guizhanss.minecraft.guizhanlib.updater.VersionComparison;
import org.bukkit.plugin.Plugin;

/**
 * A single registered update target.
 *
 * <p>The address (a Guizhan Resources slug, or a legacy Guizhan Builds 3-coordinate) is immutable.
 * The resolved project and channel are filled in by the mapping stage and reset whenever the record
 * is replaced by a new registration. The encoded key spaces are disjoint; registry rejection is
 * defensive because legacy migration keys may collide.
 */
final class UpdaterRecord {

    /** Address forms supported by registration. */
    enum Address {
        SLUG,
        BUILDS
    }

    /**
     * Immutable project identity, with fields unused by its address form null.
     *
     * @param kind address form
     * @param slug Resources project slug or ID
     * @param owner legacy repository owner
     * @param repo legacy repository name
     * @param branch legacy repository branch
     */
    record Identity(
            Address kind,
            @Nullable String slug,
            @Nullable String owner,
            @Nullable String repo,
            @Nullable String branch) {}

    /** State of legacy project mapping. */
    enum Resolution {
        /** Not looked up yet. */
        PENDING,
        /** Mapped to a Resources project and channel. */
        RESOLVED,
        /** The mapping service answered, but this key has no mapping. */
        UNRESOLVED
    }

    private final Plugin plugin;
    private final File file;
    @Nullable private final String slug;
    @Nullable private final String owner;
    @Nullable private final String repo;
    @Nullable private final String branch;
    private final UpdaterConfig config;
    @Nullable private final VersionComparison versionOrder;

    @Nullable private volatile String resolvedSlug;
    @Nullable private volatile String resolvedChannel;
    private volatile Resolution resolution = Resolution.PENDING;

    /** Set when base validation failed; a replaced record starts usable again. */
    private volatile boolean usable = true;

    private UpdaterRecord(
            Plugin plugin,
            File file,
            @Nullable String slug,
            @Nullable String owner,
            @Nullable String repo,
            @Nullable String branch,
            UpdaterConfig config,
            @Nullable VersionComparison versionOrder) {
        this.plugin = plugin;
        this.file = file;
        this.slug = slug;
        this.owner = owner;
        this.repo = repo;
        this.branch = branch;
        this.config = config;
        this.versionOrder = versionOrder;
    }

    /**
     * Creates a Resources-addressed registration.
     *
     * @param plugin owning plugin
     * @param file installed JAR
     * @param slug project slug or ID
     * @param config updater settings
     * @return new registration
     */
    static UpdaterRecord ofSlug(Plugin plugin, File file, String slug, UpdaterConfig config) {
        return new UpdaterRecord(plugin, file, slug, null, null, null, config, null);
    }

    /**
     * Creates a Resources-addressed registration with a custom version comparator.
     *
     * @param plugin owning plugin
     * @param file installed JAR
     * @param slug project slug or ID
     * @param config updater settings
     * @param versionOrder comparison for local vs remote version strings, used instead of the
     *     built-in format detection; must be thread-safe and must not throw
     * @return new registration
     */
    static UpdaterRecord ofSlug(
            Plugin plugin,
            File file,
            String slug,
            UpdaterConfig config,
            @Nullable VersionComparison versionOrder) {
        return new UpdaterRecord(plugin, file, slug, null, null, null, config, versionOrder);
    }

    /**
     * Creates a legacy Builds-addressed registration.
     *
     * @param plugin owning plugin
     * @param file installed JAR
     * @param owner repository owner
     * @param repo repository name
     * @param branch repository branch
     * @param config updater settings
     * @param versionOrder comparison for local vs remote version strings, used instead of the
     *     built-in format detection; must be thread-safe and must not throw
     * @return new registration
     */
    static UpdaterRecord ofBuilds(
            Plugin plugin,
            File file,
            String owner,
            String repo,
            String branch,
            UpdaterConfig config,
            @Nullable VersionComparison versionOrder) {
        return new UpdaterRecord(plugin, file, null, owner, repo, branch, config, versionOrder);
    }

    /**
     * @return owning plugin
     */
    Plugin plugin() {
        return plugin;
    }

    /**
     * @return installed plugin JAR
     */
    File file() {
        return file;
    }

    /**
     * @return record-specific updater settings
     */
    UpdaterConfig config() {
        return config;
    }

    /**
     * @return custom version comparison, or null to use the built-in format detection
     */
    @Nullable VersionComparison versionOrder() {
        return versionOrder;
    }

    /**
     * @return Resources address, or null for a legacy registration
     */
    @Nullable String slug() {
        return slug;
    }

    /**
     * @return legacy repository owner, or null for a Resources registration
     */
    @Nullable String owner() {
        return owner;
    }

    /**
     * @return legacy repository name, or null for a Resources registration
     */
    @Nullable String repo() {
        return repo;
    }

    /**
     * @return legacy branch, or null for a Resources registration
     */
    @Nullable String branch() {
        return branch;
    }

    /**
     * @return whether this registration uses a Resources address
     */
    boolean isSlugAddressed() {
        return slug != null && owner == null;
    }

    /**
     * @return installed JAR name used as the update-folder target
     */
    @Nonnull
    String localJarName() {
        return file.getName();
    }

    /**
     * New registrations escape each field; legacy v2 booleans migrate by their literal key, without
     * guessing coordinate boundaries from hyphens.
     *
     * @return escaped policy key
     */
    @Nonnull
    @SuppressWarnings("NullAway") // builds records always carry full coordinates
    String configKey() {
        return slug != null
                ? escapeKey(slug)
                : escapeKey(owner) + "-" + escapeKey(repo) + "-" + escapeKey(branch);
    }

    static String escapeKey(String field) {
        return field.replace("%", "%25").replace(".", "%2E").replace("-", "%2D");
    }

    /**
     * Identity used to tell a re-registration of the same project from a different project that
     * happens to produce the same config key.
     *
     * @return immutable address identity
     */
    @Nonnull
    Identity identity() {
        return new Identity(
                slug != null ? Address.SLUG : Address.BUILDS, slug, owner, repo, branch);
    }

    /**
     * Tells an identical re-registration from a changed one. A caller that re-registers the same
     * plugin, jar, address, settings and comparator (for example a duplicate registration arriving
     * from the plugin's own updater path) produces no observable difference, so the registry can
     * keep the existing record instead of replacing it.
     *
     * @param other newly arriving registration
     * @return whether both registrations describe the same target with the same settings
     */
    boolean sameRegistration(@Nonnull UpdaterRecord other) {
        return Objects.equals(plugin, other.plugin)
                && Objects.equals(file, other.file)
                && identity().equals(other.identity())
                && Objects.equals(config, other.config)
                && Objects.equals(versionOrder, other.versionOrder);
    }

    /**
     * @return batch mapping request key ({@code owner/repo:branch})
     */
    @Nonnull
    String mappingKey() {
        return owner + "/" + repo + ":" + branch;
    }

    /**
     * @return current legacy mapping state
     */
    @Nonnull
    Resolution resolution() {
        return resolution;
    }

    /**
     * @return mapped project slug, or null before resolution
     */
    @Nullable String resolvedSlug() {
        return resolvedSlug;
    }

    /**
     * @return mapped channel slug, or null before resolution
     */
    @Nullable String resolvedChannel() {
        return resolvedChannel;
    }

    /**
     * @return whether the owning plugin is loaded and the record's base-url validated
     */
    boolean isUsable() {
        return usable;
    }

    /** Marks the record unusable after a failed base validation. */
    void markUnusable() {
        usable = false;
    }

    /**
     * Records a successful legacy mapping.
     *
     * @param slug mapped project slug
     * @param channel mapped channel slug
     */
    void resolve(@Nonnull String slug, @Nonnull String channel) {
        this.resolvedSlug = slug;
        this.resolvedChannel = channel;
        this.resolution = Resolution.RESOLVED;
    }

    /**
     * Updates the mapping state without changing the stored address.
     *
     * @param resolution new mapping state
     */
    void markResolution(@Nonnull Resolution resolution) {
        this.resolution = resolution;
    }

    /**
     * @return owning plugin's display name
     */
    @Nonnull
    String displayName() {
        return plugin.getName();
    }
}
