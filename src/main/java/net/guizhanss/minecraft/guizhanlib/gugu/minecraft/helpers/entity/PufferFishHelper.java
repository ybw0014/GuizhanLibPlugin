package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.entity;

import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import org.bukkit.entity.PufferFish;

/** {@link PufferFish} 相关 */
@UtilityClass
@SuppressWarnings({"unused"})
public final class PufferFishHelper {

    /**
     * Describes a pufferfish's inflation level in Chinese.
     *
     * @param level inflation level
     * @return the state name, or the Chinese word for unknown
     */
    @Nonnull
    public static String getPuffState(int level) {
        return switch (level) {
            case 0 -> "未膨胀";
            case 1 -> "半膨胀";
            case 2 -> "完全膨胀";
            default -> "未知";
        };
    }
}
