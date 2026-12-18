package net.guizhanss.minecraft.guizhanlib.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

class GuizhanLibTranslatorTest {
    private static final PlainTextComponentSerializer PLAIN =
            PlainTextComponentSerializer.plainText();

    @Test
    void rendersBothShippedLanguages() {
        String total =
                PLAIN.serialize(
                        new GuizhanLibTranslator("en")
                                .component(
                                        null,
                                        "updater.summary.total",
                                        GuizhanLibArgument.of("count", 3)));
        assertTrue(total.contains("Finished checking 3"));
        assertFalse(total.contains("%count%"));

        String single =
                PLAIN.serialize(
                        new GuizhanLibTranslator("zh_cn")
                                .component(
                                        null,
                                        "updater.manual.up-to-date",
                                        GuizhanLibArgument.of("plugin", "A")));
        assertTrue(single.contains("已是最新版本"));
        assertTrue(single.contains("A"));
    }

    @Test
    void rendersEveryArgumentOfMultiArgumentTemplates() {
        String line =
                PLAIN.serialize(
                        new GuizhanLibTranslator("en")
                                .component(
                                        null,
                                        "command.list.record",
                                        GuizhanLibArgument.of("plugin", "A"),
                                        GuizhanLibArgument.of("key", "b"),
                                        GuizhanLibArgument.of("enabled", true),
                                        GuizhanLibArgument.of("download", false)));
        assertTrue(line.contains("A [b]"));
        assertTrue(line.contains("enabled: true, download: false"), line);
        assertFalse(line.contains("%"));

        // a value containing a placeholder literal must not be rewritten by a later argument
        String literal =
                PLAIN.serialize(
                        new GuizhanLibTranslator("en")
                                .component(
                                        null,
                                        "updater.manual.updated",
                                        GuizhanLibArgument.of("plugin", "%download%")));
        assertTrue(literal.contains("%download%"), literal);
    }

    @Test
    void fallbackChainResolvesVariantsThenEnglish() {
        // zh_tw has no file and no zh.yml exists yet, so it falls back to the en base
        String zhTw =
                PLAIN.serialize(
                        new GuizhanLibTranslator("zh_tw")
                                .component(
                                        null,
                                        "updater.manual.up-to-date",
                                        GuizhanLibArgument.of("plugin", "A")));
        assertTrue(zhTw.contains("up to date"));
        String missing =
                PLAIN.serialize(
                        new GuizhanLibTranslator("missing")
                                .component(
                                        null,
                                        "updater.manual.up-to-date",
                                        GuizhanLibArgument.of("plugin", "A")));
        assertTrue(missing.contains("up to date"));
    }

    @Test
    void blankDefaultLanguageFallsBackToEnglish() {
        String blank =
                PLAIN.serialize(
                        new GuizhanLibTranslator("")
                                .component(
                                        null,
                                        "updater.manual.up-to-date",
                                        GuizhanLibArgument.of("plugin", "A")));
        assertTrue(blank.contains("up to date"));
        String absent =
                PLAIN.serialize(
                        new GuizhanLibTranslator(null)
                                .component(
                                        null,
                                        "updater.manual.up-to-date",
                                        GuizhanLibArgument.of("plugin", "A")));
        assertTrue(absent.contains("up to date"));
    }

    @Test
    void plainMirrorsComponent() {
        var manager = new GuizhanLibTranslator("en");
        String rendered =
                PLAIN.serialize(
                        manager.component(
                                null, "updater.summary.total", GuizhanLibArgument.of("count", 2)));
        assertEquals(
                rendered, manager.text("updater.summary.total", GuizhanLibArgument.of("count", 2)));
        assertEquals(
                rendered,
                manager.textFor(null, "updater.summary.total", GuizhanLibArgument.of("count", 2)));
    }

    @Test
    void missingKeyFallsBackToTheKeyItself() {
        assertEquals("no.such.key", new GuizhanLibTranslator("en").text("no.such.key"));
    }

    @Test
    void rendersPlayersInTheirOwnLocale() {
        Player player =
                (Player)
                        Proxy.newProxyInstance(
                                Player.class.getClassLoader(),
                                new Class<?>[] {Player.class},
                                (proxy, method, args) ->
                                        method.getName().equals("locale")
                                                ? Locale.forLanguageTag("zh-cn")
                                                : null);
        Component line =
                new GuizhanLibTranslator("en")
                        .component(
                                player,
                                "updater.manual.up-to-date",
                                GuizhanLibArgument.of("plugin", "A"));
        String text = PLAIN.serialize(line);
        assertTrue(text.contains("已是最新版本"));
        assertTrue(text.contains("A"));
        // rendered immediately: no translatable node left for the packet encoder
        assertFalse(line instanceof TranslatableComponent);
    }
}
