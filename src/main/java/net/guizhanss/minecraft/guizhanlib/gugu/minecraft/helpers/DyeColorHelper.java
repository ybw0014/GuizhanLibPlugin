package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers;

import com.google.common.base.Preconditions;
import java.util.Locale;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import org.bukkit.DyeColor;

/**
 * {@link DyeColor} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class DyeColorHelper {

    /**
     * Constructs the dye color's translation key.
     *
     * @param instance dye color to look up
     * @return the translation key
     */
    @Nonnull
    public static String getKey(@Nonnull DyeColor instance) {
        Preconditions.checkNotNull(instance);
        return "color.minecraft." + instance.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Looks up the localized dye color name.
     *
     * @param instance dye color to look up
     * @return the localized name, or its translation key if unavailable
     */
    @Nonnull
    public static String getName(@Nonnull DyeColor instance) {
        Preconditions.checkNotNull(instance);
        return MinecraftLocalization.getOrKey(getKey(instance));
    }

    /**
     * Looks up a dye color by name, formatting unrecognized input for display.
     *
     * @param instance dye color name
     * @return the localized name or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance) {
        Preconditions.checkNotNull(instance);
        return getName(instance, false);
    }

    /**
     * Looks up a dye color by name with a configurable fallback.
     *
     * @param instance dye color name
     * @param emptyString whether to return an empty string for unrecognized input
     * @return the localized name, empty string, or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance, boolean emptyString) {
        Preconditions.checkNotNull(instance);
        try {
            DyeColor color = DyeColor.valueOf(StringUtil.dehumanize(instance));
            return getName(color);
        } catch (Exception ex) {
            return emptyString ? "" : StringUtil.humanize(instance);
        }
    }
}
