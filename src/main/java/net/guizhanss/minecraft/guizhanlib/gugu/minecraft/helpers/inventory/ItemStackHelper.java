package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.inventory;

import com.google.common.base.Preconditions;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import org.bukkit.inventory.ItemStack;

/**
 * {@link ItemStack} 中文名称获取
 *
 * @author ybw0014
 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused", "deprecation"})
public final class ItemStackHelper {

    /**
     * Obtains an item's Minecraft translation key.
     *
     * @param instance item to look up
     * @return the translation key
     */
    @Nonnull
    public static String getKey(@Nonnull ItemStack instance) {
        Preconditions.checkNotNull(instance);
        return instance.translationKey();
    }

    /**
     * Resolves an item's localized name, falling back to its translation key.
     *
     * @param instance item to look up
     * @return the localized name or translation key
     */
    @Nonnull
    public static String getName(@Nonnull ItemStack instance) {
        Preconditions.checkNotNull(instance);
        return MinecraftLocalization.getOrKey(getKey(instance));
    }

    /**
     * Uses an item's custom display name when present, otherwise its localized name.
     *
     * @param item item to look up
     * @return the display name
     */
    @Nonnull
    public static String getDisplayName(@Nonnull ItemStack item) {
        Preconditions.checkNotNull(item);
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return item.getItemMeta().getDisplayName();
        } else {
            return getName(item);
        }
    }
}
