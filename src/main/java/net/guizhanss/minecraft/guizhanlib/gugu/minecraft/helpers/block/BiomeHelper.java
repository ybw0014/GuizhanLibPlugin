package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.block;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import org.bukkit.block.Biome;

/**
 * {@link Biome} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class BiomeHelper {

    /**
     * Returns the biome's translation key.
     *
     * @param instance biome to look up
     * @return the translation key
     */
    @Nonnull
    public static String getKey(@Nonnull Biome instance) {
        Preconditions.checkNotNull(instance);
        return instance.translationKey();
    }

    /**
     * Looks up the localized biome name.
     *
     * @param instance biome to look up
     * @return the localized name, or its translation key if unavailable
     */
    @Nonnull
    public static String getName(@Nonnull Biome instance) {
        Preconditions.checkNotNull(instance);
        return MinecraftLocalization.getOrKey(getKey(instance));
    }

    /**
     * Looks up a biome by name, formatting unrecognized input for display.
     *
     * @param instance biome name
     * @return the localized name or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance) {
        Preconditions.checkNotNull(instance);
        return getName(instance, false);
    }

    /**
     * Looks up a biome by name with a configurable fallback.
     *
     * @param instance biome name
     * @param emptyString whether to return an empty string for unrecognized input
     * @return the localized name, empty string, or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance, boolean emptyString) {
        Preconditions.checkNotNull(instance);
        try {
            Biome biome = Biome.valueOf(StringUtil.dehumanize(instance));
            return getName(biome);
        } catch (Exception ex) {
            return emptyString ? "" : StringUtil.humanize(instance);
        }
    }
}
