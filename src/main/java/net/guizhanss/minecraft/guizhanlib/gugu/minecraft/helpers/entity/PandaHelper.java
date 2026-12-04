package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.entity;

import com.google.common.base.Preconditions;
import java.util.Map;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import org.bukkit.entity.Panda;
import org.bukkit.entity.Panda.Gene;

/** {@link Panda} 相关 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class PandaHelper {

    private static final Map<Gene, String> VARIANT_MAP =
            Map.of(
                    Gene.AGGRESSIVE, "好斗",
                    Gene.BROWN, "棕色",
                    Gene.LAZY, "懒惰",
                    Gene.NORMAL, "普通",
                    Gene.PLAYFUL, "顽皮",
                    Gene.WEAK, "虚弱",
                    Gene.WORRIED, "发愁");

    /**
     * Looks up the Chinese name of a panda gene.
     *
     * @param variant gene to look up
     * @return its Chinese name, or "未知" if unmapped
     */
    @Nonnull
    public static String getGeneName(@Nonnull Gene variant) {
        Preconditions.checkNotNull(variant);
        return VARIANT_MAP.getOrDefault(variant, "未知");
    }

    /**
     * Looks up a panda gene by name.
     *
     * @param variant gene name
     * @return its Chinese name, or formatted input if unrecognized
     */
    @Nonnull
    public static String getGeneName(@Nonnull String variant) {
        Preconditions.checkNotNull(variant);
        try {
            Gene inst = Gene.valueOf(StringUtil.dehumanize(variant));
            return getGeneName(inst);
        } catch (Exception ex) {
            return StringUtil.humanize(variant);
        }
    }
}
