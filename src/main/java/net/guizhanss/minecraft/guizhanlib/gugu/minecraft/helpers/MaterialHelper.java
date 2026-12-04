package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import org.bukkit.Material;

/**
 * {@link Material} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class MaterialHelper {

    /**
     * Returns the material's translation key.
     *
     * @param instance material to look up
     * @return the translation key
     */
    @Nonnull
    public static String getKey(@Nonnull Material instance) {
        Preconditions.checkNotNull(instance);
        return instance.translationKey();
    }

    /**
     * Looks up the localized material name.
     *
     * @param instance material to look up
     * @return the localized name, or its translation key if unavailable
     */
    @Nonnull
    public static String getName(@Nonnull Material instance) {
        Preconditions.checkNotNull(instance);
        return MinecraftLocalization.getOrKey(getKey(instance));
    }

    /**
     * Looks up a material by name, formatting unrecognized input for display.
     *
     * @param instance material name
     * @return the localized name or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance) {
        Preconditions.checkNotNull(instance);
        return getName(instance, false);
    }

    /**
     * Looks up a material by name with a configurable fallback.
     *
     * @param instance material name
     * @param emptyString whether to return an empty string for unrecognized input
     * @return the localized name, empty string, or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance, boolean emptyString) {
        Preconditions.checkNotNull(instance);
        Material mat = Material.getMaterial(instance);
        if (mat == null) {
            return emptyString ? "" : StringUtil.humanize(instance);
        } else {
            return getName(mat);
        }
    }
}
