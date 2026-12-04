package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.enchantments;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import net.guizhanss.minecraft.guizhanlib.utils.NamespacedKeyUtils;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;

/**
 * {@link Enchantment} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class EnchantmentHelper {

    /**
     * Returns the enchantment's translation key.
     *
     * @param instance enchantment to look up
     * @return the translation key
     */
    @Nonnull
    public static String getKey(@Nonnull Enchantment instance) {
        Preconditions.checkNotNull(instance);
        return instance.translationKey();
    }

    /**
     * Looks up the localized enchantment name.
     *
     * @param instance enchantment to look up
     * @return the localized name, or its translation key if unavailable
     */
    @Nonnull
    public static String getName(@Nonnull Enchantment instance) {
        Preconditions.checkNotNull(instance);
        return MinecraftLocalization.getOrKey(getKey(instance));
    }

    /**
     * Looks up an enchantment by name, formatting unrecognized input for display.
     *
     * @param instance enchantment name
     * @return the localized name or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance) {
        Preconditions.checkNotNull(instance);
        return getName(instance, false);
    }

    /**
     * Looks up an enchantment by name with a configurable fallback.
     *
     * @param instance enchantment name
     * @param emptyString whether to return an empty string for unrecognized input
     * @return the localized name, empty string, or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance, boolean emptyString) {
        Preconditions.checkNotNull(instance);
        Enchantment enchantment =
                Registry.ENCHANTMENT.get(NamespacedKeyUtils.getMinecraft(instance));
        if (enchantment == null) {
            return emptyString ? "" : StringUtil.humanize(instance);
        } else {
            return getName(enchantment);
        }
    }
}
