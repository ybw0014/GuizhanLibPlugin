package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.entity;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import org.bukkit.entity.EntityType;

/**
 * {@link EntityType} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class EntityTypeHelper {

    /**
     * Returns the entity type's translation key.
     *
     * @param instance entity type to look up
     * @return the translation key
     */
    @Nonnull
    public static String getKey(@Nonnull EntityType instance) {
        Preconditions.checkNotNull(instance);
        return instance.translationKey();
    }

    /**
     * Looks up the localized entity type name.
     *
     * @param instance entity type to look up
     * @return the localized name, or its translation key if unavailable
     */
    @Nonnull
    public static String getName(@Nonnull EntityType instance) {
        Preconditions.checkNotNull(instance);
        return MinecraftLocalization.getOrKey(getKey(instance));
    }

    /**
     * Looks up an entity type by name, formatting unrecognized input for display.
     *
     * @param instance entity type name
     * @return the localized name or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance) {
        Preconditions.checkNotNull(instance);
        return getName(instance, false);
    }

    /**
     * Looks up an entity type by name with a configurable fallback.
     *
     * @param instance entity type name
     * @param emptyString whether to return an empty string for unrecognized input
     * @return the localized name, empty string, or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance, boolean emptyString) {
        Preconditions.checkNotNull(instance);
        try {
            EntityType type = EntityType.valueOf(StringUtil.dehumanize(instance));
            return getName(type);
        } catch (Exception ex) {
            return emptyString ? "" : StringUtil.humanize(instance);
        }
    }
}
