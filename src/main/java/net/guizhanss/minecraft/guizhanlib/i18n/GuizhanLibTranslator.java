package net.guizhanss.minecraft.guizhanlib.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.Translator;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

/**
 * The plugin's message engine: a {@link Translator} source in GlobalTranslator for keys namespaced
 * with {@code guizhanlib.}, plus the explicit facade the plugin itself uses, which renders
 * parameterized messages for a sender before sending so it works on every supported Minecraft
 * version (named translation arguments are not available before 1.20.3).
 */
@ParametersAreNonnullByDefault
public final class GuizhanLibTranslator implements Translator {

    private static final Key NAME = Key.key("guizhanlib", "i18n");
    // every key this plugin loads is namespaced with this prefix; anything else falls through to
    // the next source
    private static final String PREFIX = "guizhanlib.";
    private static final String DIRECTORY = "/lang/";
    private static final Locale FALLBACK_LANGUAGE = Locale.ENGLISH;
    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN =
            PlainTextComponentSerializer.plainText();
    private static final Logger LOGGER = Logger.getLogger(GuizhanLibTranslator.class.getName());

    private final Locale defaultLocale;
    private final Map<Locale, Map<String, String>> localeMessages = new ConcurrentHashMap<>();
    // deserialized templates; the %name% substitution happens per render
    private final Map<String, Component> templates = new ConcurrentHashMap<>();

    /**
     * Initializes the translator over the English base.
     *
     * @param defaultLanguage default language from the config, parsed with {@link
     *     Locale#forLanguageTag} (underscores tolerated), blank falls back to English
     */
    public GuizhanLibTranslator(@Nullable String defaultLanguage) {
        this.defaultLocale = parse(defaultLanguage);
    }

    @Override
    @Nonnull
    public Key name() {
        return NAME;
    }

    // the MessageFormat path cannot carry named %name% arguments, so parameterized
    // messages are always rendered through the component overload by the facade
    @Override
    @Nullable public MessageFormat translate(@Nonnull String key, @Nonnull Locale locale) {
        return null;
    }

    /**
     * Renders keys namespaced with {@code guizhanlib.} ({@code guizhanlib.single.*}, ...);
     * arguments are not readable off the component, so only parameterless templates are rendered
     * here — the facade renders parameterized messages explicitly. Foreign keys (vanilla
     * translations) return {@code null} so the next source handles them.
     */
    @Override
    @Nullable public Component translate(@Nonnull TranslatableComponent component, @Nonnull Locale locale) {
        String key = component.key();
        if (!key.startsWith(PREFIX)) return null;
        Component rendered = rendered(key.substring(PREFIX.length()), null, locale);
        // the caller's children and style survive the translation (Translator contract)
        return rendered.append(component.children()).applyFallbackStyle(component.style());
    }

    /**
     * Formats a message as plain text in the default language, for console output.
     *
     * @param key message key, shown as plain text when untranslated
     * @param args named arguments substituted for %name%
     * @return plain text without formatting codes
     */
    @Nonnull
    public String text(String key, GuizhanLibArgument... args) {
        return textFor(null, key, args);
    }

    /**
     * Formats a message as plain text for the sender: players in their own locale.
     *
     * @param sender message recipient, null uses the default language
     * @param key message key, shown as plain text when untranslated
     * @param args named arguments substituted for %name%
     * @return plain text without formatting codes
     */
    @Nonnull
    public String textFor(@Nullable CommandSender sender, String key, GuizhanLibArgument... args) {
        return PLAIN.serialize(rendered(key, args, localeFor(sender)));
    }

    /**
     * Formats a message for the sender, rendered immediately in the sender's locale (players) or
     * the default language (every other sender).
     *
     * @param sender message recipient, null uses the default language
     * @param key message key, shown as plain text when untranslated
     * @param args named arguments substituted for %name%
     * @return rendered component for the sender
     */
    @Nonnull
    public Component component(
            @Nullable CommandSender sender, String key, GuizhanLibArgument... args) {
        return rendered(key, args, localeFor(sender));
    }

    private Locale localeFor(@Nullable CommandSender sender) {
        return sender instanceof Player player ? player.locale() : defaultLocale;
    }

    @Nonnull
    private Component rendered(
            @Nonnull String key, @Nullable GuizhanLibArgument[] args, @Nonnull Locale locale) {
        // the facade passes short keys; the messages map carries namespaced full keys
        String fullKey = PREFIX + key;
        String template = getMessages(locale).get(fullKey);
        if (template == null) {
            // untranslated key: show the short key as plain text
            return Component.text(key);
        }
        Component rendered =
                templates.computeIfAbsent(
                        locale.toLanguageTag() + '|' + fullKey,
                        unused -> MINI_MESSAGE.deserialize(template));
        if (args != null) {
            for (GuizhanLibArgument arg : args) {
                rendered =
                        rendered.replaceText(
                                TextReplacementConfig.builder()
                                        .matchLiteral("%" + arg.name() + "%")
                                        .replacement(arg.value())
                                        .build());
            }
        }
        return rendered;
    }

    @Nonnull
    private Map<String, String> getMessages(@Nonnull Locale locale) {
        return localeMessages.computeIfAbsent(locale, GuizhanLibTranslator::load);
    }

    @Nonnull
    private static Map<String, String> load(@Nonnull Locale language) {
        // layered merge, lowest priority first: the chain's last entry (English) is read first,
        // so every later file only fills the gaps its predecessors left
        Map<String, String> combined = new HashMap<>();
        List<Locale> chain = variants(language);
        for (int i = chain.size() - 1; i >= 0; i--) {
            Map<String, String> loaded = read(chain.get(i));
            if (loaded != null) {
                // namespaced here, so the maps carry full keys and foreign keys never collide
                loaded.forEach((path, text) -> combined.put(PREFIX + path, text));
            }
        }
        return Map.copyOf(combined);
    }

    @Nonnull
    private static List<Locale> variants(@Nonnull Locale language) {
        // exact match first, then the language part of e.g. zh_CN, then English
        Locale languageOnly = new Locale(language.getLanguage());
        List<Locale> variants =
                languageOnly.equals(language) ? List.of(language) : List.of(language, languageOnly);
        if (!variants.contains(FALLBACK_LANGUAGE)) {
            List<Locale> all = new ArrayList<>(variants);
            all.add(FALLBACK_LANGUAGE);
            return all;
        }
        return variants;
    }

    // underscores are tolerated because the config uses file-style names like zh_cn
    @Nonnull
    private static Locale parse(@Nullable String language) {
        if (language == null || language.isBlank()) return FALLBACK_LANGUAGE;
        return Locale.forLanguageTag(language.strip().replace('_', '-'));
    }

    @Nullable private static Map<String, String> read(@Nonnull Locale language) {
        String name = language.toLanguageTag().toLowerCase(Locale.ROOT).replace('-', '_');
        try (InputStream stream =
                GuizhanLibTranslator.class.getResourceAsStream(DIRECTORY + name + ".yml")) {
            if (stream == null) return null;
            YamlConfiguration config = new YamlConfiguration();
            config.loadFromString(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            Map<String, String> entries = new HashMap<>();
            for (String path : config.getKeys(true)) {
                if (config.isConfigurationSection(path)) continue;
                Object value = config.get(path);
                if (value instanceof String text) entries.put(path, text);
            }
            return entries;
        } catch (IOException | InvalidConfigurationException ex) {
            LOGGER.warning("Failed to read language file " + name + ".yml: " + ex);
            return null;
        }
    }
}
