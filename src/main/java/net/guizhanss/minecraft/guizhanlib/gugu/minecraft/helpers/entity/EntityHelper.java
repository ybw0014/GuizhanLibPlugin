package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.entity;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import org.bukkit.entity.Entity;

/**
 * {@link Entity} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused", "deprecation"})
public final class EntityHelper {

    /**
     * Uses the entity's custom name when present, otherwise its localized type name.
     *
     * @param instance entity to display
     * @return the custom or localized name
     */
    @Nonnull
    public static String getDisplayName(@Nonnull Entity instance) {
        Preconditions.checkNotNull(instance);
        return instance.getCustomName() == null ? getName(instance) : instance.getCustomName();
    }

    /**
     * Looks up the localized name of the entity's type.
     *
     * @param instance entity whose type is looked up
     * @return the localized type name, or its translation key if unavailable
     */
    @Nonnull
    public static String getName(@Nonnull Entity instance) {
        Preconditions.checkNotNull(instance);
        return EntityTypeHelper.getName(instance.getType());
    }
}
