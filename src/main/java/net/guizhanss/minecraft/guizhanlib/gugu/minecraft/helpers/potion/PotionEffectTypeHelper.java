package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.potion;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import net.guizhanss.minecraft.guizhanlib.utils.NamespacedKeyUtils;
import org.bukkit.Registry;
import org.bukkit.potion.PotionEffectType;

/**
 * {@link PotionEffectType} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class PotionEffectTypeHelper {

    /**
     * Returns the potion effect type's translation key.
     *
     * @param instance potion effect type to look up
     * @return the translation key
     */
    @Nonnull
    public static String getKey(@Nonnull PotionEffectType instance) {
        Preconditions.checkNotNull(instance);
        return instance.translationKey();
    }

    /**
     * Looks up the localized potion effect type name.
     *
     * @param instance potion effect type to look up
     * @return the localized name, or its translation key if unavailable
     */
    @Nonnull
    public static String getName(@Nonnull PotionEffectType instance) {
        Preconditions.checkNotNull(instance);
        return MinecraftLocalization.getOrKey(getKey(instance));
    }

    /**
     * Looks up a potion effect type by name, formatting unrecognized input for display.
     *
     * @param instance potion effect type name
     * @return the localized name or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance) {
        Preconditions.checkNotNull(instance);
        return getName(instance, false);
    }

    /**
     * Looks up a potion effect type by name with a configurable fallback.
     *
     * @param instance potion effect type name
     * @param emptyString whether to return an empty string for unrecognized input
     * @return the localized name, empty string, or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance, boolean emptyString) {
        Preconditions.checkNotNull(instance);
        PotionEffectType type = Registry.EFFECT.get(NamespacedKeyUtils.getMinecraft(instance));
        if (type == null) {
            return emptyString ? "" : StringUtil.humanize(instance);
        } else {
            return getName(type);
        }
    }
}
