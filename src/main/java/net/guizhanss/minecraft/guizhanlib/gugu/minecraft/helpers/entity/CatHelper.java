package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.entity;

import com.google.common.base.Preconditions;
import java.util.Map;
import javax.annotation.Nonnull;
import lombok.experimental.UtilityClass;
import net.guizhanss.guizhanlib.common.utils.StringUtil;
import org.bukkit.entity.Cat;
import org.bukkit.entity.Cat.Type;

/** {@link Cat} 相关 */
@UtilityClass
@SuppressWarnings({"ConstantConditions", "unused"})
public final class CatHelper {

    private static final Map<Type, String> TYPE_MAP =
            Map.ofEntries(
                    Map.entry(Type.ALL_BLACK, "黑猫"),
                    Map.entry(Type.BLACK, "西服猫"),
                    Map.entry(Type.BRITISH_SHORTHAIR, "英国短毛猫"),
                    Map.entry(Type.CALICO, "花猫"),
                    Map.entry(Type.JELLIE, "Jellie"),
                    Map.entry(Type.PERSIAN, "波斯猫"),
                    Map.entry(Type.RAGDOLL, "布偶猫"),
                    Map.entry(Type.RED, "红虎斑猫"),
                    Map.entry(Type.SIAMESE, "暹罗猫"),
                    Map.entry(Type.TABBY, "虎斑猫"),
                    Map.entry(Type.WHITE, "白猫"));

    /**
     * Looks up the display name of a cat type.
     *
     * @param type type to look up
     * @return its display name, or "未知" if unmapped
     */
    @Nonnull
    public static String getTypeName(@Nonnull Type type) {
        Preconditions.checkNotNull(type);
        return TYPE_MAP.getOrDefault(type, "未知");
    }

    /**
     * Looks up a cat type by name.
     *
     * @param type type name
     * @return its display name, or formatted input if unrecognized
     */
    @Nonnull
    public static String getTypeName(@Nonnull String type) {
        Preconditions.checkNotNull(type);
        try {
            Type inst = Type.valueOf(StringUtil.dehumanize(type));
            return getTypeName(inst);
        } catch (Exception ex) {
            return StringUtil.humanize(type);
        }
    }
}
