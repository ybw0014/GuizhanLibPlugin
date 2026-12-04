package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.attribute;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import org.bukkit.attribute.Attribute;

/**
 * {@link Attribute} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class AttributeHelper {

    /**
     * Returns the attribute's translation key.
     *
     * @param instance attribute to look up
     * @return the translation key
     */
    @Nonnull
    public static String getKey(@Nonnull Attribute instance) {
        Preconditions.checkNotNull(instance);
        return instance.translationKey();
    }

    /**
     * Looks up the localized attribute name.
     *
     * @param instance attribute to look up
     * @return the localized name, or its translation key if unavailable
     */
    @Nonnull
    public static String getName(@Nonnull Attribute instance) {
        Preconditions.checkNotNull(instance);
        return MinecraftLocalization.getOrKey(getKey(instance));
    }

    /**
     * Looks up an attribute by name, formatting unrecognized input for display.
     *
     * @param instance attribute name
     * @return the localized name or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance) {
        Preconditions.checkNotNull(instance);
        return getName(instance, false);
    }

    /**
     * Looks up an attribute by name with a configurable fallback.
     *
     * @param instance attribute name
     * @param emptyString whether to return an empty string for unrecognized input
     * @return the localized name, empty string, or formatted input
     */
    @Nonnull
    public static String getName(@Nonnull String instance, boolean emptyString) {
        Preconditions.checkNotNull(instance);
        try {
            Attribute attribute = Attribute.valueOf(StringUtil.dehumanize(instance));
            return getName(attribute);
        } catch (Exception ex) {
            return emptyString ? "" : StringUtil.humanize(instance);
        }
    }
}
