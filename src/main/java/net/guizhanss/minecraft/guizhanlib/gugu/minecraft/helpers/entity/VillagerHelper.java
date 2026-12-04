package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.entity;

import com.google.common.base.Preconditions;
import java.util.Map;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import net.guizhanss.minecraft.guizhanlib.gugu.localization.MinecraftLocalization;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Villager.Profession;
import org.bukkit.entity.Villager.Type;

/** {@link Villager} 相关 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class VillagerHelper {

    private static final Map<Type, String> TYPE_MAP =
            Map.of(
                    Type.PLAINS, "平原",
                    Type.DESERT, "沙漠",
                    Type.JUNGLE, "丛林",
                    Type.SAVANNA, "热带草原",
                    Type.SNOW, "雪地",
                    Type.SWAMP, "沼泽",
                    Type.TAIGA, "针叶林");

    /**
     * Obtains the Minecraft translation key for a villager profession.
     *
     * @param profession villager profession
     * @return the translation key
     */
    @Nonnull
    public static String getProfessionKey(@Nonnull Profession profession) {
        Preconditions.checkNotNull(profession);
        return profession.translationKey();
    }

    /**
     * Resolves a profession's localized name, falling back to its humanized enum name.
     *
     * @param profession villager profession
     * @return the profession name
     */
    @Nonnull
    public static String getProfessionName(@Nonnull Profession profession) {
        Preconditions.checkNotNull(profession);
        return MinecraftLocalization.getOrDefault(
                getProfessionKey(profession), StringUtil.humanize(profession.name()));
    }

    /**
     * Looks up the Chinese name for a villager biome type.
     *
     * @param type villager type
     * @return the Chinese name, or the Chinese word for unknown
     */
    @Nonnull
    public static String getTypeName(@Nonnull Type type) {
        Preconditions.checkNotNull(type);
        return TYPE_MAP.getOrDefault(type, "未知");
    }
}
