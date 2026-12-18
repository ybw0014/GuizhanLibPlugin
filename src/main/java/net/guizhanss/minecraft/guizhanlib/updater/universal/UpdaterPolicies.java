package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import net.guizhanss.minecraft.guizhanlib.config.UpdaterConfigStore;

/** Policy-key and policy lookup rules shared by the pass services and the commands. */
final class UpdaterPolicies {

    private UpdaterPolicies() {}

    /**
     * Policy key used for compatibility lookups. Writes always use {@link
     * UpdaterRecord#configKey()} so authorization cannot move between registrations that share a
     * legacy literal key. A legacy record never adopts a slug entry: resolution changed the
     * address, not this record's policy. Migrated v2 entries (escaped dots, raw literal) are
     * honored only when no other registered record could claim the same literal.
     *
     * @param record registration
     * @param records policy entries by key
     * @return stable policy key
     */
    @Nonnull
    static String effectiveKey(
            @Nonnull UpdaterRecord record,
            @Nonnull Map<String, UpdaterConfigStore.Policy> records) {
        return effectiveKey(record, records, List.of(record));
    }

    /**
     * Policy key with ambiguity detection against the registered records.
     *
     * @param record registration
     * @param records policy entries by key
     * @param registered all registered records
     * @return stable policy key
     */
    @Nonnull
    static String effectiveKey(
            @Nonnull UpdaterRecord record,
            @Nonnull Map<String, UpdaterConfigStore.Policy> records,
            @Nonnull List<UpdaterRecord> registered) {
        return effectiveKey(
                record, new UpdaterConfigStore.Snapshot(true, true, records, Map.of()), registered);
    }

    /**
     * Policy key separating identity-bound entries from legacy read-only entries.
     *
     * @param record registration
     * @param policy policy snapshot
     * @return stable policy key
     */
    @Nonnull
    static String effectiveKey(
            @Nonnull UpdaterRecord record, @Nonnull UpdaterConfigStore.Snapshot policy) {
        return effectiveKey(record, policy, List.of(record));
    }

    /**
     * Policy key with ambiguity detection against the registered records.
     *
     * @param record registration
     * @param policy policy snapshot
     * @param registered all registered records
     * @return stable policy key
     */
    @Nonnull
    static String effectiveKey(
            @Nonnull UpdaterRecord record,
            @Nonnull UpdaterConfigStore.Snapshot policy,
            @Nonnull List<UpdaterRecord> registered) {
        String own = record.configKey();
        if (policy.identities().containsKey(own)) return own;
        if (record.isSlugAddressed()) return own;
        for (String legacy : legacyKeys(record)) {
            if (policy.records().containsKey(legacy) && !ambiguous(legacy, record, registered)) {
                return legacy;
            }
        }
        return own;
    }

    /**
     * Policy for a record: the stored entry if present, otherwise the record's registration
     * default. A checkOnly registration does not download until the policy file lists it.
     *
     * @param record registration
     * @param records policy entries by key
     * @return effective policy
     */
    @Nonnull
    static UpdaterConfigStore.Policy policy(
            @Nonnull UpdaterRecord record,
            @Nonnull Map<String, UpdaterConfigStore.Policy> records) {
        return policy(record, records, List.of(record));
    }

    /**
     * Policy for a record with ambiguity detection against the registered records.
     *
     * @param record registration
     * @param records policy entries by key
     * @param registered all registered records
     * @return effective policy
     */
    @Nonnull
    static UpdaterConfigStore.Policy policy(
            @Nonnull UpdaterRecord record,
            @Nonnull Map<String, UpdaterConfigStore.Policy> records,
            @Nonnull List<UpdaterRecord> registered) {
        return policy(
                record, new UpdaterConfigStore.Snapshot(true, true, records, Map.of()), registered);
    }

    /**
     * Policy for a record separating identity-bound entries from legacy entries.
     *
     * @param record registration
     * @param policy policy snapshot
     * @return effective policy
     */
    @Nonnull
    static UpdaterConfigStore.Policy policy(
            @Nonnull UpdaterRecord record, @Nonnull UpdaterConfigStore.Snapshot policy) {
        return policy(record, policy, List.of(record));
    }

    /**
     * Policy for a record with ambiguity detection against the registered records.
     *
     * @param record registration
     * @param policy policy snapshot
     * @param registered all registered records
     * @return effective policy
     */
    @Nonnull
    static UpdaterConfigStore.Policy policy(
            @Nonnull UpdaterRecord record,
            @Nonnull UpdaterConfigStore.Snapshot policy,
            @Nonnull List<UpdaterRecord> registered) {
        String own = record.configKey();
        var identity = policy.identities().get(own);
        if (identity != null) return identity;
        if (!record.isSlugAddressed()) {
            for (String legacy : legacyKeys(record)) {
                if (!policy.records().containsKey(legacy)) continue;
                if (!ambiguous(legacy, record, registered)) {
                    // legacy projects entries cannot prove ownership; carry only their enabled
                    // state
                    return new UpdaterConfigStore.Policy(
                            policy.records().get(legacy).enabled(), false);
                }
                // an ambiguous legacy entry cannot authorize checks or downloads for either record
                return new UpdaterConfigStore.Policy(false, false);
            }
        }
        return new UpdaterConfigStore.Policy(true, !record.config().checkOnly());
    }

    static List<String> legacyKeys(@Nonnull UpdaterRecord record) {
        String raw = record.owner() + "-" + record.repo() + "-" + record.branch();
        return List.of(raw.contains(".") ? raw.replace("%", "%25").replace(".", "%2E") : raw);
    }

    private static boolean ambiguous(
            @Nonnull String legacy,
            @Nonnull UpdaterRecord record,
            @Nonnull List<UpdaterRecord> registered) {
        for (UpdaterRecord other : registered) {
            if (other.identity().equals(record.identity())) continue;
            if (other.configKey().equals(legacy) || legacyKeys(other).contains(legacy)) return true;
        }
        return false;
    }
}
