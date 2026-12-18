package net.guizhanss.minecraft.guizhanlib.commands;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import net.guizhanss.minecraft.guizhanlib.updater.universal.UniversalUpdater;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class UpdaterCommandTest {

    private static GuizhanLib plugin;
    private static UpdaterCommand command;

    @BeforeAll
    public static void beforeAll() {
        MockBukkit.mock();
        plugin = MockBukkit.load(GuizhanLib.class);
        command = new UpdaterCommand(plugin.getCommand("guizhanlibplugin"), new UniversalUpdater());
    }

    @AfterAll
    public static void afterAll() {
        MockBukkit.unmock();
    }

    private final List<String> messages = new ArrayList<>();

    private CommandSender sender() {
        return (CommandSender)
                Proxy.newProxyInstance(
                        CommandSender.class.getClassLoader(),
                        new Class<?>[] {CommandSender.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("hasPermission")) return true;
                            if (method.getName().equals("sendMessage")) {
                                messages.add(
                                        args[0] instanceof Component c
                                                ? PlainTextComponentSerializer.plainText()
                                                        .serialize(c)
                                                : String.valueOf(args[0]));
                            }
                            return null;
                        });
    }

    private void run(String... args) {
        assertTrue(
                command.onCommand(
                        sender(), plugin.getCommand("guizhanlibplugin"), "guizhanlibplugin", args));
    }

    @Test
    void helpListsSubCommands() {
        run();
        assertTrue(
                messages.stream()
                        .anyMatch(line -> line.contains("check") && line.contains("[target]")));
        assertTrue(
                messages.stream()
                        .anyMatch(line ->
                                line.contains("set") && line.contains("<enabled|download>")));
    }

    @Test
    void checkAndDownloadRoutes() {
        for (String[] args :
                List.of(
                        new String[] {"check"},
                        new String[] {"check", "Foo"},
                        new String[] {"download", "Foo"})) {
            messages.clear();
            run(args);
            assertEquals(List.of("The updater is not initialized."), messages);
        }
    }

    @Test
    void setAndList() {
        messages.clear();
        run("set", "enabled", "all", "true");
        assertEquals(List.of("The updater policy is not available."), messages);
        messages.clear();
        run("list");
        assertEquals(List.of("The updater policy is not available."), messages);
    }

    @Test
    void completions() {
        CommandSender sender = sender();
        assertEquals(
                List.of("all"),
                command.onTabComplete(sender, null, "gzl", new String[] {"check", ""}));
        assertEquals(
                List.of("all"),
                command.onTabComplete(sender, null, "gzl", new String[] {"set", "enabled", ""}));
        assertEquals(
                List.of("true", "false"),
                command.onTabComplete(
                        sender, null, "gzl", new String[] {"set", "enabled", "all", ""}));
    }
}
