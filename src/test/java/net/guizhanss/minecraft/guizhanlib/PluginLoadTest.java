package net.guizhanss.minecraft.guizhanlib;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import net.guizhanss.guizhanlib.minecraft.plugin.Environment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class PluginLoadTest {

    @BeforeAll
    public static void beforeAll() {
        MockBukkit.mock();
        // Slimefun is not loaded: RC-37 bytecode expects org.bukkit.Sound as an enum and cannot
        // instantiate on 1.21.11 API; MockBukkit ignores plugin.yml depends, so none is needed
        MockBukkit.load(GuizhanLib.class);
    }

    @AfterAll
    public static void afterAll() {
        MockBukkit.unmock();
    }

    @Test
    void pluginLoad() {
        assertNotNull(GuizhanLib.getInstance());
        // lifecycle branches (metrics, updater init) key off the lib's Environment enum
        assertEquals(Environment.TEST, GuizhanLib.getInstance().getEnvironment());
    }
}
