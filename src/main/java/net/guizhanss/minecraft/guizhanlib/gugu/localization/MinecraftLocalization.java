package net.guizhanss.minecraft.guizhanlib.gugu.localization;

import com.google.common.base.Preconditions;
import java.io.File;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;

/**
 * Minecraft 本地化资源管理
 *
 * <p>仅存放加载结果，加载在 {@link LocalizationLoader} 内进行。
 *
 * @see LocalizationLoader
 */
@ParametersAreNonnullByDefault
public final class MinecraftLocalization {

    /** Utility class holding the current-version vanilla language mappings; not instantiable. */
    private MinecraftLocalization() {}

    @SuppressWarnings("NullAway.Init") // populated once by load()
    private static Map<String, String> lang;

    /**
     * 加载 Minecraft 本地化资源。应仅在 GuizhanLibPlugin 启用时调用。
     *
     * @param logger 插件 logger
     * @param minecraftVersion 服务器 Minecraft 版本，如 "1.21.11"
     * @param dataFolder 插件数据目录
     */
    @SuppressWarnings("NullAway.Init") // populated once by load()
    public static void load(Logger logger, String minecraftVersion, File dataFolder) {
        if (lang != null) {
            throw new IllegalStateException("MinecraftLocalization has already been initialized");
        }

        try {
            lang = new LocalizationLoader(logger, minecraftVersion, dataFolder).getResult();
        } catch (RuntimeException ex) {
            logger.log(Level.SEVERE, "加载 Minecraft 本地化资源失败，使用空映射", ex);
            lang = Map.of();
        }
    }

    /**
     * 获取本地化文件中指定键名的内容
     *
     * @param key {@link String} 键名
     * @return 内容，如果不存在则返回 null
     */
    @Nullable public static String getOrNull(String key) {
        Preconditions.checkNotNull(lang, "MinecraftLocalization has not been initialized");

        return lang.get(key);
    }

    /**
     * 获取本地化文件中指定键名的内容
     *
     * @param key {@link String} 键名
     * @param defaultVal 默认值
     * @return 内容，如果不存在则返回默认值
     */
    @Nonnull
    public static String getOrDefault(String key, String defaultVal) {
        Preconditions.checkNotNull(defaultVal);

        String lang = getOrNull(key);
        return lang != null ? lang : defaultVal;
    }

    /**
     * 获取本地化文件中指定键名的内容
     *
     * @param key {@link String} 键名
     * @return 内容，如果不存在则返回键名
     */
    @Nonnull
    public static String getOrKey(String key) {
        return getOrDefault(key, key);
    }
}
