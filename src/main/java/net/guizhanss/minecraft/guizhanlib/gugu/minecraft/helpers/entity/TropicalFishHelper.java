package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.entity;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import org.bukkit.entity.TropicalFish;
import org.bukkit.entity.TropicalFish.Pattern;

/** {@link TropicalFish} 相关 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class TropicalFishHelper {

    /**
     * Builds the Minecraft translation key for a tropical fish pattern.
     *
     * @param pattern fish pattern
     * @return the translation key
     */
    @Nonnull
    public static String getPatternKey(@Nonnull Pattern pattern) {
        Preconditions.checkNotNull(pattern);
        return "entity.minecraft.tropical_fish.type." + pattern.name().toLowerCase();
    }

    /**
     * Resolves a fish pattern's localized name, falling back to a humanized enum name.
     *
     * @param pattern fish pattern
     * @return the pattern name
     */
    @Nonnull
    public static String getPatternName(@Nonnull Pattern pattern) {
        Preconditions.checkNotNull(pattern);
        return MinecraftLocalization.getOrDefault(
                getPatternKey(pattern), StringUtil.humanize(pattern.name()));
    }
}
