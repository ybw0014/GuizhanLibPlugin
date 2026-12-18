package net.guizhanss.minecraft.guizhanlib.updater;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import net.guizhanss.guizhanlib.updater.UpdaterConfig;
import org.junit.jupiter.api.Test;

class GuizhanUpdaterConfigTest {

    @Test
    void defaultKeepsLibraryDefaultsAndBuiltinDetection() {
        assertSame(UpdaterConfig.DEFAULT, GuizhanUpdaterConfig.DEFAULT.delegate());
        assertNull(GuizhanUpdaterConfig.DEFAULT.versionOrder());
    }

    @Test
    void carriesLibrarySettingsAndComparison() {
        UpdaterConfig library = new UpdaterConfig(false, "https://example.com/api/");
        VersionComparison order = (local, remoteVersion, remoteName) -> 0;
        GuizhanUpdaterConfig config = new GuizhanUpdaterConfig(library, order);
        assertNotNull(config.delegate().baseUrl());
        assertSame(order, config.versionOrder());
    }

    @Test
    void rejectsNullLibrarySettings() {
        assertThrows(NullPointerException.class, () -> new GuizhanUpdaterConfig(null));
    }
}
