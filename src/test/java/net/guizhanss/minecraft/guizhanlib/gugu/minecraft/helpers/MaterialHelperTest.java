package net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers;

import net.guizhanss.minecraft.guizhanlib.GuizhanLib;
import org.bukkit.Material;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class MaterialHelperTest {

    @BeforeAll
    public static void beforeAll() {
        MockBukkit.mock();
        MockBukkit.load(GuizhanLib.class);
    }

    @AfterAll
    public static void afterAll() {
        MockBukkit.unmock();
    }

    @Test
    void testGetKey() {
        var key = MaterialHelper.getKey(Material.DIRT);
        System.out.println("Translation key of Material dirt: " + key);
        Assertions.assertTrue(key.contains("dirt"));
    }

    @Test
    void testGetName() {
        var name = MaterialHelper.getName(Material.DIRT);
        System.out.println("Name of Material dirt: " + name);
        Assertions.assertEquals("泥土", name);
    }
}
