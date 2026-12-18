package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Storage for registered update targets, separated from run orchestration.
 *
 * <p>Registration can happen on any thread while the updater task is reading, so all mutations take
 * a short lock and readers get an immutable snapshot. Per-record resolution state is written by the
 * task only.
 */
final class UpdaterRegistry {

    /** Result of a guarded publication. */
    enum PublishResult {
        /** The record was still current and the action succeeded. */
        PUBLISHED,
        /** The record was still current but publication was rejected. */
        REJECTED,
        /** The record was replaced before publication. */
        STALE
    }

    /** Result of registering a project under its policy key. */
    enum Outcome {
        /** A new key was registered. */
        ADDED,
        /**
         * The existing record was kept: the new registration is identical, or it carries no version
         * comparison while the existing one has one — a default re-registration must not silently
         * drop custom version handling.
         */
        SAME,
        /** The same project was registered again with changed registration; the new record won. */
        REPLACED,
        /** Another project already claims this config key; the existing record was kept. */
        REJECTED
    }

    private final Map<String, UpdaterRecord> records = new LinkedHashMap<>();

    /**
     * Registers or replaces the same project; a conflicting project is rejected.
     *
     * @param record registration to add
     * @return registration outcome
     */
    @Nonnull
    synchronized Outcome add(@Nonnull UpdaterRecord record) {
        return put(record);
    }

    @Nonnull
    private Outcome put(@Nonnull UpdaterRecord record) {
        UpdaterRecord existing = records.get(record.configKey());
        if (existing == null) {
            records.put(record.configKey(), record);
            return Outcome.ADDED;
        }
        if (!existing.identity().equals(record.identity())) {
            return Outcome.REJECTED;
        }
        if (existing.sameRegistration(record)
                || (record.versionOrder() == null && existing.versionOrder() != null)) {
            // keeping the existing object also keeps any in-flight pass's view of it current
            return Outcome.SAME;
        }
        records.put(record.configKey(), record);
        return Outcome.REPLACED;
    }

    /**
     * @return immutable snapshot of current records in registration order
     */
    @Nonnull
    synchronized List<UpdaterRecord> snapshot() {
        return List.copyOf(new ArrayList<>(records.values()));
    }

    /**
     * Looks up a registration by its policy key.
     *
     * @param configKey escaped policy key
     * @return current record, or null if absent
     */
    @Nullable synchronized UpdaterRecord find(@Nonnull String configKey) {
        return records.get(configKey);
    }

    /**
     * Runs an action under the registry monitor so a replacement cannot interleave between the
     * current-record check and a publication.
     *
     * @param record registration the action targets
     * @param action action to run; false aborts the publication
     * @return publication outcome, distinguishing a stale record from a rejected action
     */
    @Nonnull
    PublishResult publishIfCurrent(@Nonnull UpdaterRecord record, @Nonnull BooleanSupplier action) {
        synchronized (this) {
            if (find(record.configKey()) != record) return PublishResult.STALE;
            return action.getAsBoolean() ? PublishResult.PUBLISHED : PublishResult.REJECTED;
        }
    }

    /**
     * Warns about replacements and conflicting registrations.
     *
     * @param logger destination logger
     * @param record attempted registration
     * @param outcome registration outcome
     */
    void logOutcome(
            @Nonnull Logger logger, @Nonnull UpdaterRecord record, @Nonnull Outcome outcome) {
        switch (outcome) {
            case REJECTED ->
                    logger.log(
                            Level.WARNING,
                            String.format(
                                    "Update key %s is already registered to a different project; keeping the existing record.",
                                    record.configKey()));
            case REPLACED ->
                    logger.log(
                            Level.WARNING,
                            String.format(
                                    "Update key %s was registered again; the newer registration replaced the previous one.",
                                    record.configKey()));
            case ADDED, SAME -> {}
        }
    }
}
